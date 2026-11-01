package app.aks.journal

import android.app.Application
import android.net.Uri
import android.os.StatFs
import android.speech.tts.TextToSpeech
import app.aks.journal.ui.Nav
import app.aks.journal.ui.PREF_THEME
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.Locale

enum class CaptureMode { Voice, SpeakToText }

data class Capture(
    val mode: CaptureMode,
    val startedAt: Long = System.currentTimeMillis(),
    val text: String = "",
    val partial: String = "",
    val engine: String = "",
    val saving: Boolean = false,
)

data class Storage(val audioBytes: Long, val voiceOnly: Int, val freeBytes: Long)

class AksModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    private val db by lazy { JournalDb(ctx) }
    private val audio = AudioStore(ctx)
    val prefs = ReminderScheduler.prefs(ctx)
    val engine = ShrutiEngine(ctx)
    private val dictation = PhoneDictation(ctx)
    private var recorder: Recorder? = null
    private var chunks = Channel<ShortArray>(Channel.UNLIMITED)
    private var chunkJob: Job? = null
    private var tts: TextToSpeech? = null
    private val player = Player()

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()
    private val _capture = MutableStateFlow<Capture?>(null)
    val capture: StateFlow<Capture?> = _capture.asStateFlow()
    /** Entry id -> transcription progress 0..1 while converting voice to text. */
    private val _converting = MutableStateFlow<Map<String, Float>>(emptyMap())
    val converting: StateFlow<Map<String, Float>> = _converting.asStateFlow()
    private val _engineProgress = MutableStateFlow<Float?>(null)
    val engineProgress: StateFlow<Float?> = _engineProgress.asStateFlow()
    private val _playing = MutableStateFlow<String?>(null)
    val playing: StateFlow<String?> = _playing.asStateFlow()
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()
    private val messages = Channel<String>(Channel.BUFFERED)
    val message = messages.receiveAsFlow()
    private val _engineInstalled = MutableStateFlow(false)
    val engineInstalledFlow: StateFlow<Boolean> = _engineInstalled.asStateFlow()
    var engineInstalled: Boolean
        get() = _engineInstalled.value
        private set(v) { _engineInstalled.value = v }
    var dictationAvailable = false; private set
    /** "system" | "light" | "dark" */
    private val _theme = MutableStateFlow(prefs.getString(PREF_THEME, "system") ?: "system")
    val themeMode: StateFlow<String> = _theme.asStateFlow()
    fun setTheme(mode: String) { prefs.edit().putString(PREF_THEME, mode).apply(); _theme.value = mode }

    /** The first-run tour; also reachable from Settings › Help. */
    private val _tour = MutableStateFlow(!prefs.getBoolean("tour_done", false))
    val tour: StateFlow<Boolean> = _tour.asStateFlow()
    fun showTour(show: Boolean) { if (!show) prefs.edit().putBoolean("tour_done", true).apply(); _tour.value = show }

    /** A file picker's pending work, held here so it survives the activity being recreated. */
    var pendingWrite: ((OutputStream) -> Unit)? = null
    var pendingPick: ((Uri) -> Unit)? = null

    /** Every database write goes through this lock, so saves never interleave. */
    private val writeLock = Mutex()
    /** Entries deleted in this session; a late autosave must never bring one back. */
    private val deleted = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    init {
        player.onDone = { _playing.value = null }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (Legacy.hasLocalVault(ctx)) runCatching { Legacy.migrate(ctx, db, audio) }
                    .onSuccess { if (it > 0) say("Moved $it entries from the earlier version of Aks.") }
                    .onFailure { say("Some entries from the earlier version could not be moved yet. They are safe; Aks will try again next time.") }
                engineInstalled = engine.installed
                recoverOrphans()
                reload()
            } catch (e: Exception) {
                say("Aks could not open your journal on this phone (${e.javaClass.simpleName}). Restore from a backup in Settings if this keeps happening.")
            } finally { _ready.value = true }
        }
        dictationAvailable = runCatching { dictation.available }.getOrDefault(false)
        tts = TextToSpeech(ctx) {}
    }

    private fun say(text: String) { messages.trySend(text) }
    fun notify(text: String) = say(text)
    /** Navigation lives here so a rotation never drops you out of a recording. */
    val nav = Nav()
    private suspend fun reload() { _entries.value = withContext(Dispatchers.IO) { db.all() } }
    private fun io(block: suspend () -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        try { block() } catch (e: Exception) { say(e.message ?: "Something went wrong.") }
    }
    private suspend fun <T> write(block: suspend () -> T): T = writeLock.withLock { block() }

    /**
     * A recording interrupted by a crash or a dead battery is still on disk as raw audio.
     * Save each one as a voice note, then wipe every other clear-audio leftover from the cache.
     */
    private suspend fun recoverOrphans() {
        val files = ctx.cacheDir.listFiles().orEmpty()
        var saved = 0
        files.filter { it.name.startsWith("rec-") && it.name.endsWith(".pcm") }.forEach { pcm ->
            runCatching {
                if (pcm.length() > SAMPLE_RATE) {
                    val started = pcm.name.removePrefix("rec-").removeSuffix(".pcm").toLongOrNull() ?: pcm.lastModified()
                    write { db.save(voiceEntry(Entry(createdAt = started), pcm)) }; saved++
                }
            }
            pcm.delete()
        }
        files.filter { it.name.endsWith(".m4a") || it.name.startsWith("decode-") }.forEach { it.delete() }
        if (saved > 0) say("Recovered $saved recording${if (saved > 1) "s" else ""} that was interrupted.")
    }

    /** Encodes a finished PCM recording and stores it, encrypted, on [e]. */
    private fun voiceEntry(e: Entry, pcm: File): Entry {
        val m4a = File(ctx.cacheDir, "${e.id}.m4a")
        // If the AAC encoder fails on some phone, keep the raw audio as WAV rather than lose it.
        val (bytes, mime) = try { AudioCodec.encodeM4a(pcm, m4a); m4a.readBytes() to "audio/mp4" }
            catch (_: Exception) { AudioCodec.wav(pcm) to "audio/wav" } finally { m4a.delete() }
        return try { e.copy(audioBytes = audio.save(e.id, bytes), audioMs = pcm.length() * 1000 / (SAMPLE_RATE * 2), audioMime = mime) }
        finally { bytes.fill(0) }
    }

    fun entry(id: String) = _entries.value.firstOrNull { it.id == id }

    /** Ask and search: date phrases narrow the range, words must all appear (spelling-tolerant). Call off the main thread. */
    fun find(query: String): List<Search.Hit> {
        val range = Search.dateRange(query); val terms = Search.terms(query)
        if (range == null && terms.isEmpty()) return emptyList()
        var list = _entries.value
        if (range != null) list = list.filter { it.createdAt in range }
        if (terms.isNotEmpty()) { val ids = db.match(terms); list = list.filter { it.id in ids } }
        return Search.rank(list, terms)
    }

    /** Saves typed changes. Stamped now, so if two saves race the later one always wins. */
    fun save(e: Entry) {
        val stamped = e.copy(updatedAt = System.currentTimeMillis())
        io {
            write {
                if (stamped.id in deleted) return@write
                val cur = db.get(stamped.id)
                if (cur != null && cur.updatedAt > stamped.updatedAt) return@write
                // Audio fields belong to the database, never to a screen's stale copy.
                val merged = if (cur != null) stamped.copy(audioBytes = cur.audioBytes, audioMs = cur.audioMs, audioMime = cur.audioMime, fromVoice = cur.fromVoice || stamped.fromVoice) else stamped
                if (merged.isEmpty) { if (cur != null) db.delete(merged.id) } else db.save(merged)
            }
            reload()
        }
    }

    /** Used only by the debug build's demo data (for screenshots); unused code is stripped from release. */
    internal fun insertDemo(entries: List<Pair<Entry, ByteArray?>>) = io {
        write { entries.forEach { (e, clip) -> db.save(if (clip != null) e.copy(audioBytes = audio.save(e.id, clip)) else e) } }
        reload()
    }

    fun delete(id: String) {
        deleted += id
        io { stopPlayback(); write { db.delete(id); audio.delete(id) }; reload() }
    }

    private suspend fun stopPlayback() = withContext(Dispatchers.Main) { player.stop(); _playing.value = null }

    fun deleteEverything() = io {
        stopPlayback(); write { _entries.value.forEach { deleted += it.id }; db.deleteAll(); audio.deleteAll() }
        reload(); say("Everything has been deleted from this phone.")
    }

    // ---- Capture: voice note, or speak-to-text -------------------------------------------

    fun startVoiceNote() {
        if (_capture.value != null) return
        runCatching { recorder = Recorder(ctx.cacheDir).also { it.start() } }
            .onSuccess { _capture.value = Capture(CaptureMode.Voice, engine = "Recording on this phone"); RecordingService.start(ctx) }
            .onFailure { say(it.message ?: "Could not start the microphone.") }
    }

    fun startSpeakToText() {
        if (_capture.value != null) return
        if (dictationAvailable) {
            _capture.value = Capture(CaptureMode.SpeakToText, engine = "Phone's offline recogniser")
            dictation.onPartial = { p -> _capture.update { it?.copy(partial = p) } }
            dictation.onFinal = { t -> _capture.update { it?.copy(text = join(it.text, t), partial = "") } }
            // If the phone's recogniser fails, never leave you talking to nothing: switch to the
            // offline speech pack if it's installed, otherwise keep recording your voice.
            dictation.onError = { msg ->
                if (engineInstalled) { say("$msg Switching to the offline speech pack."); switchToShrutiCapture() }
                else { say("$msg Your voice is being recorded instead; turn it into text later."); switchToRecordingOnly() }
            }
            dictation.start()
            RecordingService.start(ctx)
        } else if (engineInstalled) {
            switchToShrutiCapture()
        } else say("Speak-to-text needs the offline speech pack on this phone. Install it in Settings, or save a voice note now and convert it later.")
    }

    private fun switchToRecordingOnly() {
        dictation.stop()
        runCatching { recorder = Recorder(ctx.cacheDir).also { it.start() } }
            .onFailure { say(it.message ?: "Could not start the microphone."); _capture.value = null; RecordingService.stop(ctx); return }
        _capture.update { (it ?: Capture(CaptureMode.SpeakToText)).copy(engine = "Recording your voice. Turn it into text later.") }
    }

    private fun switchToShrutiCapture() {
        dictation.stop()
        val queue = Channel<ShortArray>(Channel.UNLIMITED).also { chunks = it }
        runCatching { recorder = Recorder(ctx.cacheDir).also { r -> r.start { queue.trySend(it) } } }
            .onFailure { say(it.message ?: "Could not start the microphone."); _capture.value = null; return }
        _capture.update { (it ?: Capture(CaptureMode.SpeakToText)).copy(engine = "Offline speech pack") }
        RecordingService.start(ctx)
        chunkJob = viewModelScope.launch(Dispatchers.IO) {
            for (chunk in queue) {
                val text = runCatching { engine.transcribe(AudioCodec.pcmToFloats(chunk)) }.getOrElse { "" }
                if (text.isNotBlank()) _capture.update { it?.copy(text = join(it.text, text)) }
            }
        }
    }

    val level get() = recorder?.level ?: 0f

    /** Stops capture and saves. A recording is never lost: if no words came out, it is kept as a voice note. */
    fun stopCapture(onSaved: (String) -> Unit) {
        val cap = _capture.value ?: return
        if (cap.saving) return
        _capture.value = cap.copy(saving = true)
        dictation.stop()
        val rec = recorder; recorder = null
        io { try {
            val pcm = rec?.stop()
            if (cap.mode == CaptureMode.SpeakToText && pcm != null) {
                // Let the last chunk finish transcribing before saving.
                chunks.close(); chunkJob?.join(); chunkJob = null
            }
            val text = join(_capture.value?.text.orEmpty(), _capture.value?.partial.orEmpty()).trim()
            val keepAudio = cap.mode == CaptureMode.Voice || (text.isBlank() && pcm != null)
            var e = Entry(createdAt = cap.startedAt, body = text, fromVoice = text.isNotBlank())
            if (keepAudio && pcm != null && pcm.length() > SAMPLE_RATE) e = voiceEntry(e, pcm)
            else if (cap.mode == CaptureMode.Voice) say("That was too short to keep. Hold on a little longer next time.")
            pcm?.delete()
            if (cap.mode == CaptureMode.SpeakToText && keepAudio && e.hasAudio) say("No words were recognised, so your recording was kept as a voice note.")
            if (!e.isEmpty) write { db.save(e) }
            reload()
            // Navigate first, then end the capture, so the capture screen never pops itself.
            withContext(Dispatchers.Main) { if (!e.isEmpty) onSaved(e.id); _capture.value = null }
        } finally { _capture.value = null; RecordingService.stop(ctx) } }
    }

    fun discardCapture() {
        dictation.stop()
        val rec = recorder; recorder = null
        viewModelScope.launch(Dispatchers.IO) { rec?.stop()?.delete() }
        RecordingService.stop(ctx)
        chunks.close(); chunkJob?.cancel(); chunkJob = null
        _capture.value = null
    }

    private fun join(a: String, b: String) = listOf(a.trim(), b.trim()).filter(String::isNotEmpty).joinToString(" ")

    // ---- Voice to text, and freeing space ------------------------------------------------

    /** Transcribes a saved voice note offline. With [removeAudio], deletes the recording afterwards. */
    fun transcribe(id: String, removeAudio: Boolean) = io { transcribeNow(id, removeAudio) }

    /** Converts every voice note that has no text yet, then removes its audio. */
    fun convertAllVoiceNotes() = io {
        val targets = _entries.value.filter { it.hasAudio && it.body.isBlank() }
        if (targets.isEmpty()) { say("Every voice note already has text."); return@io }
        var freed = 0L; var done = 0
        for (e in targets) runCatching { transcribeNow(e.id, removeAudio = true) }.onSuccess { if (it) { done++; freed += e.audioBytes } }
        val left = targets.size - done
        say("Converted $done of ${targets.size} voice notes and freed ${formatBytes(freed)}." + if (left > 0) " $left kept their audio because no words were found or they could not be read." else "")
    }

    private suspend fun transcribeNow(id: String, removeAudio: Boolean): Boolean {
        check(engineInstalled) { "Converting needs the offline speech pack. Install it in Settings (29.5 MB, once)." }
        if (db.get(id) == null) return false
        val clip = audio.read(id) ?: error("This recording could not be read.")
        val tmp = File(ctx.cacheDir, "decode-$id")
        _converting.update { it + (id to 0f) }
        try {
            tmp.writeBytes(clip); clip.fill(0)
            val pcm = AudioCodec.decodeToPcm(tmp); tmp.delete()
            val text = engine.transcribe(pcm) { p -> _converting.update { it + (id to p) } }.trim()
            if (text.isBlank()) { say("No words were found in that recording, so the audio was kept."); return false }
            // Re-read now: the text may have been edited during the minutes this took.
            val ok = write {
                val now = db.get(id) ?: return@write false
                var updated = now.copy(body = join(now.body, text), fromVoice = true, updatedAt = System.currentTimeMillis())
                if (removeAudio) { if (_playing.value == id) stopPlayback(); audio.delete(id); updated = updated.copy(audioBytes = 0, audioMs = 0, audioMime = "") }
                db.save(updated); true
            }
            reload()
            return ok
        } finally { tmp.delete(); _converting.update { it - id } }
    }

    fun removeAudio(id: String) = io {
        if (_playing.value == id) stopPlayback()
        write { val e = db.get(id) ?: return@write; audio.delete(id); db.save(e.copy(audioBytes = 0, audioMs = 0, audioMime = "", updatedAt = System.currentTimeMillis())) }
        reload()
    }

    fun storage(): Storage {
        val list = _entries.value
        return Storage(list.sumOf { it.audioBytes }, list.count { it.hasAudio && it.body.isBlank() }, StatFs(ctx.filesDir.path).availableBytes)
    }

    // ---- Playback and reading aloud ------------------------------------------------------

    fun togglePlay(id: String) = io {
        if (_playing.value == id) { stopPlayback(); return@io }
        val bytes = audio.read(id) ?: error("This recording could not be read.")
        withContext(Dispatchers.Main) { player.play(bytes); _playing.value = id }
    }

    fun readAloud(text: String) {
        val engine = tts ?: return
        val hindi = text.any { it in 'ऀ'..'ॿ' } || Search.normalize(text).split(' ').let { w ->
            w.count { it in HINGLISH } * 5 > w.size.coerceAtLeast(1)
        }
        val voice = engine.voices.orEmpty().filter { !it.isNetworkConnectionRequired && it.locale.language == if (hindi) "hi" else "en" }.maxByOrNull { it.quality }
        if (voice == null) { say("No offline ${if (hindi) "Hindi" else "English"} voice is installed. Add one in Android's text-to-speech settings."); return }
        engine.voice = voice
        engine.speak(text.take(TextToSpeech.getMaxSpeechInputLength() - 1), TextToSpeech.QUEUE_FLUSH, null, "aks")
    }

    fun stopSpeaking() { tts?.stop() }

    // ---- Speech pack ---------------------------------------------------------------------

    fun installEngine() = io {
        if (_engineProgress.value != null) return@io
        _engineProgress.value = 0f
        try { engine.download { _engineProgress.value = it }; engineInstalled = engine.installed; say("Offline speech pack installed.") }
        finally { _engineProgress.value = null }
    }

    fun removeEngine() { engine.remove(); engineInstalled = false }

    // ---- Export, backup, restore ---------------------------------------------------------

    /** [only] exports those exact entries (as on screen right now); null exports the whole journal. */
    fun exportWriter(only: List<Entry>?, format: String): (OutputStream) -> Unit {
        val list = only ?: _entries.value.sortedBy { it.createdAt }
        val json = JSONArray().apply { list.forEach { e -> put(BackupCodec.toJson(e).put("audio_file", if (e.hasAudio) "yes" else "")) } }
        return { out ->
            when (format) {
                "pdf" -> DocumentExports.writePdf(json, out)
                "docx" -> DocumentExports.writeDocx(json, out)
                else -> DocumentExports.writeTxt(json, out)
            }
        }
    }

    fun audioWriter(id: String): (OutputStream) -> Unit = { out -> out.write(audio.read(id) ?: error("Recording not found.")) }

    fun backupWriter(password: CharArray): (OutputStream) -> Unit = { out ->
        try {
            BackupCodec.Writer(out, password).use { w ->
                w.settings(JSONObject().put("reminder", ReminderScheduler.reminderJson(ctx)))
                for (e in db.all()) {
                    w.entry(BackupCodec.toJson(e))
                    if (e.hasAudio) {
                        val clip = audio.read(e.id) ?: error("The recording for \"${e.heading.take(40)}\" could not be read, so the backup was stopped. Nothing was left half-written.")
                        w.audio(e.id, clip); clip.fill(0)
                    }
                }
                w.finish()
            }
        } finally { password.fill('\u0000') }
    }

    fun restore(uri: Uri, password: CharArray) = io {
        try {
            val head = ctx.contentResolver.openInputStream(uri)?.use { input ->
                ByteArray(8).let { b -> var n = 0; while (n < b.size) { val r = input.read(b, n, b.size - n); if (r < 0) break; n += r }; b.copyOf(n) }
            } ?: error("Could not open that file.")
            val count = ctx.contentResolver.openInputStream(uri)!!.use { input ->
                if (BackupCodec.isV2(head)) restoreV2(input, password) else Legacy.restoreOldBackup(ctx, input, password, db, audio)
            }
            reload(); say("Restored $count entries.")
            deleted.clear()
        } finally { password.fill('\u0000') }
    }

    private fun restoreV2(input: java.io.InputStream, password: CharArray): Int {
        val staged = mutableListOf<Entry>(); val withAudio = mutableSetOf<String>(); var settings: JSONObject? = null
        // Audio goes to staging names first. Nothing on the phone changes until the end record
        // proves the whole file is authentic and complete.
        try {
            BackupCodec.read(input, password, object : BackupCodec.Sink {
                override fun settings(json: JSONObject) { settings = json }
                override fun entry(json: JSONObject) { staged += BackupCodec.fromJson(json) }
                override fun audio(id: String, bytes: ByteArray) { audio.save(STAGE + id, bytes); withAudio += id; bytes.fill(0) }
            })
        } catch (e: Exception) { withAudio.forEach { audio.delete(STAGE + it) }; throw e }
        settings?.let { runCatching { ReminderScheduler.restore(ctx, it) } }
        withAudio.forEach { audio.rename(STAGE + it, it) }
        staged.forEach { e -> db.save(if (e.hasAudio && e.id !in withAudio) e.copy(audioBytes = 0, audioMs = 0, audioMime = "") else e) }
        return staged.size
    }

    override fun onCleared() { player.stop(); tts?.shutdown(); dictation.stop(); recorder?.stop(); RecordingService.stop(ctx) }

    companion object {
        private const val STAGE = "stage-"
        private val HINGLISH = setOf("hai", "nahi", "kya", "main", "mai", "mera", "meri", "tha", "thi", "aur", "ki", "ka", "ke", "mein", "ko",
            "se", "hum", "kar", "raha", "rahi", "bhi", "toh", "to", "ye", "yeh", "vo", "voh", "aaj", "kal", "bahut", "accha", "acha", "lekin", "par").map(Search::fold).toSet()

        fun formatBytes(b: Long): String = when {
            b >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", b / (1L shl 30).toDouble())
            b >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", b / (1L shl 20).toDouble())
            else -> "${(b / 1024).coerceAtLeast(if (b > 0) 1 else 0)} KB"
        }
    }
}
