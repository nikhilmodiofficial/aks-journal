package app.aks.journal

import android.app.Application
import android.net.Uri
import android.os.StatFs
import android.speech.tts.TextToSpeech
import app.aks.journal.ui.Nav
import app.aks.journal.ui.PREF_HINGLISH_ROMAN
import app.aks.journal.ui.PREF_THEME
import app.aks.journal.ui.PREF_SPEECH_LANG
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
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
import java.util.concurrent.ConcurrentHashMap

enum class CaptureMode { Voice, SpeakToText }

data class Capture(
    val mode: CaptureMode,
    val startedAt: Long = System.currentTimeMillis(),
    val text: String = "",
    val partial: String = "",
    val engine: String = "",
    val saving: Boolean = false,
    /** Some speech may be missing from the text (an engine stopped mid-way). The audio is then kept. */
    val gap: Boolean = false,
    val warming: Boolean = false,
    val paused: Boolean = false,
    val pausedAtMs: Long = 0L,
    val totalPausedMs: Long = 0L,
    val appendToEntryId: String? = null,
)

data class Storage(val audioBytes: Long, val voiceOnly: Int, val freeBytes: Long)

class AksModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    private val db by lazy { JournalDb(ctx) }
    private val audio = AudioStore(ctx)
    val prefs = ReminderScheduler.prefs(ctx)
    val engine = TinyAsrEngine(ctx)
    private var recorder: Recorder? = null
    private val transcribeJobs = ConcurrentHashMap<String, Job>()
    private var tts: TextToSpeech? = null
    private val player = Player()

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()
    private val _capture = MutableStateFlow<Capture?>(null)
    val capture: StateFlow<Capture?> = _capture.asStateFlow()
    /** Entry id -> transcription progress 0..1 while converting voice to text. */
    private val _converting = MutableStateFlow<Map<String, Float>>(emptyMap())
    val converting: StateFlow<Map<String, Float>> = _converting.asStateFlow()
    private val _playing = MutableStateFlow<String?>(null)
    val playing: StateFlow<String?> = _playing.asStateFlow()
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()
    private val messages = Channel<String>(Channel.BUFFERED)
    val message = messages.receiveAsFlow()
    /** The offline TinyASR engine is built into the app; this is false only for a broken build. */
    private val _engineInstalled = MutableStateFlow(false)
    val engineInstalledFlow: StateFlow<Boolean> = _engineInstalled.asStateFlow()
    var engineInstalled: Boolean
        get() = _engineInstalled.value
        private set(v) { _engineInstalled.value = v }

    /** Meaning search, loaded from the APK in the background. Null until ready (or if it failed). */
    @Volatile private var embedder: Embedder? = null
    @Volatile private var vectorIndex: VectorIndex? = null
    private val _meaningReady = MutableStateFlow(false)
    val meaningReady: StateFlow<Boolean> = _meaningReady.asStateFlow()

    /** Languages TinyASR has bundled offline inside the APK. */
    private val _speechLanguages = MutableStateFlow<List<String>?>(SpeechLanguages.BUNDLED)
    val speechLanguages: StateFlow<List<String>?> = _speechLanguages.asStateFlow()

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
                    .onSuccess { if (it > 0) say("Moved $it entries from the earlier version of AKS.") }
                    .onFailure { say("Some entries from the earlier version could not be moved yet. They are safe; AKS will try again next time.") }
                engine.removeOldDownload()
                engineInstalled = engine.installed
                if (engineInstalled) {
                    viewModelScope.launch(Dispatchers.IO) { engine.prewarm(chosenSpeechLang()) }
                }
                recoverOrphans()
                reload()
                loadMeaning()
            } catch (e: Exception) {
                say("AKS could not open your journal on this phone (${e.javaClass.simpleName}). Restore from a backup in Settings if this keeps happening.")
            } finally { _ready.value = true }
        }
        tts = TextToSpeech(ctx) {}
    }

    private fun say(text: String) { messages.trySend(text) }
    fun notify(text: String) = say(text)
    /** Navigation lives here so a rotation never drops you out of a recording. */
    val nav = Nav()
    private suspend fun reload() { vectorIndex = null; _entries.value = withContext(Dispatchers.IO) { db.all() }; Daily.markWritten(ctx, _entries.value) }

    // ---- Meaning search ------------------------------------------------------------------

    private suspend fun loadMeaning() {
        val e = runCatching {
            val table = StaticTable.parse(org.tukaani.xz.XZInputStream(ctx.assets.open(EMBED_TABLE)).use { it.readBytes() })
            val vocab = ctx.assets.open(EMBED_VOCAB).use { it.readBytes() }.toString(Charsets.UTF_8).split('\n')
            Embedder(WordPiece(vocab), table, EMBED_VERSION)
        }.getOrNull() ?: return
        embedder = e
        db.vectorOf = e::embed
        db.indexer = { entry -> e.version to Passages.of(entry.title, entry.body) }
        // Vectors for entries saved before this version, or while the model was loading.
        write { db.dropOtherModels(e.version) }
        for (id in db.unindexed(e.version)) write { db.reindex(id) }
        vectorIndex = null
        _meaningReady.value = true
    }

    /** All passage vectors, read from the encrypted database once and kept until the next change. */
    private fun index(): VectorIndex? {
        val e = embedder ?: return null
        vectorIndex?.let { return it }
        val stored = db.passages(e.version)
        return VectorIndex(stored.map { it.entryId }, stored.map { it.start until it.end }, stored.map { Vectors.unpack(it.vector) }).also { vectorIndex = it }
    }

    /** The span of [e] a passage covers, as text: the title for start = -1. */
    private fun passageText(e: Entry, span: IntRange): String =
        if (span.first < 0) e.title else e.body.substring(span.first.coerceIn(0, e.body.length), (span.last + 1).coerceIn(0, e.body.length))

    /** Evidence card for a meaning match: the passage, with its closest sentence marked. */
    private fun meaningHit(e: Entry, span: IntRange, query: FloatArray, why: String): Search.Hit {
        val emb = embedder
        if (span.first < 0 || emb == null) {
            val (snip, _) = Search.evidence(e.body, 0..0); return Search.Hit(e, snip, null, why)
        }
        val text = passageText(e, span)
        val best = Passages.sentences(text).maxByOrNull { r -> emb.embed(text.substring(r.first, r.last + 1))?.let { Vectors.dot(it, query) } ?: -1f }
        val focus = best?.let { (span.first + it.first)..(span.first + it.last) } ?: span
        val (snip, hl) = Search.evidence(e.body, focus)
        return Search.Hit(e, snip, hl, why)
    }

    /** Entries close in meaning to [id], for "Related" under an entry. Call off the main thread. */
    fun related(id: String): List<Entry> {
        val idx = index() ?: return emptyList()
        val byId = _entries.value.associateBy { it.id }
        return idx.related(id, RELATED_MIN).mapNotNull { byId[it.entryId] }
    }
    private fun io(block: suspend () -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        try { block() } catch (e: Exception) { say(e.message ?: "Something went wrong. Please try again.") }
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

    /**
     * Ask and search. Date phrases narrow the range. Two searches then run and their rankings are
     * fused: your words (spelling-tolerant, all must appear) and meaning (passages close to the
     * question, even with no word in common). Every answer is your own text. Call off the main thread.
     */
    fun find(query: String, useMeaning: Boolean = true): List<Search.Hit> {
        val range = Search.dateRange(query); val terms = Search.terms(query)
        if (range == null && terms.isEmpty()) return emptyList()
        var list = _entries.value
        if (range != null) list = list.filter { it.createdAt in range }
        if (terms.isEmpty()) return list.map { e -> Search.Hit(e, Search.evidence(e.body, 0..0).first, null, "date") }
        val byId = list.associateBy { it.id }
        val ids = db.match(terms)
        val words = Search.rank(list.filter { it.id in ids }, terms)
        val qText = Search.meaningText(query)
        val emb = embedder
        val q = if (useMeaning && emb != null && qText.isNotBlank()) emb.embed(qText) else null
        val meaning = if (q != null) index()?.search(q, SEARCH_MIN, 20) { it in byId }.orEmpty() else emptyList()
        if (meaning.isEmpty()) return words.map { h -> wordsHit(h.entry, terms) }
        // Weak meaning matches only count when nothing stronger was found.
        val top = meaning.first().score
        val kept = meaning.filter { it.score >= top * 0.7f }
        val bySpan = kept.associateBy { it.entryId }
        val wordIds = words.map { it.entry.id }.toSet()
        return Fusion.fuse(listOf(words.map { it.entry.id }, kept.map { it.entryId })).mapNotNull { id ->
            val e = byId[id] ?: return@mapNotNull null
            val m = bySpan[id]
            when {
                m != null && id in wordIds -> wordsHit(e, terms).copy(why = "both")
                m != null -> meaningHit(e, m.span, q!!, "meaning")
                else -> wordsHit(e, terms)
            }
        }
    }

    private fun wordsHit(e: Entry, terms: List<String>): Search.Hit {
        val focus = Search.sentenceWith(e.body, terms) ?: return Search.Hit(e, Search.snippet(e.body, terms), null, "words")
        val (snip, hl) = Search.evidence(e.body, focus)
        return Search.Hit(e, snip, hl, "words")
    }

    // ---- Search check: your own questions, scored on this phone --------------------------

    data class CheckResult(val cases: Int, val wordsTop3: Int, val hybridTop3: Int, val misses: List<String>)

    fun checks() = db.checks()
    fun addCheck(question: String, entryId: String, done: () -> Unit) = io { write { db.addCheck(question, entryId) }; withContext(Dispatchers.Main) { done() } }
    fun deleteCheck(id: Long, done: () -> Unit) = io { write { db.deleteCheck(id) }; withContext(Dispatchers.Main) { done() } }

    /** Recall@3: how often the entry you expect is in the top three, words-only versus words + meaning. */
    fun runChecks(): CheckResult {
        val cases = db.checks()
        var w = 0; var h = 0; val misses = ArrayList<String>()
        for ((_, q, id) in cases) {
            if (find(q, useMeaning = false).take(3).any { it.entry.id == id }) w++
            if (find(q, useMeaning = true).take(3).any { it.entry.id == id }) h++ else misses += q
        }
        return CheckResult(cases.size, w, h, misses)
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

    fun snapshot(): Snapshot = Insights.compute(_entries.value)

    fun tidy(text: String) = Cleanup.suggest(text)

    fun startVoiceNote() {
        if (_capture.value != null) return
        runCatching { recorder = Recorder(ctx.cacheDir).also { it.start() } }
            .onSuccess { _capture.value = Capture(CaptureMode.Voice, engine = "Recording on this phone"); RecordingService.start(ctx) }
            .onFailure { say(it.message ?: "Couldn't start the microphone. Another app may be using it.") }
    }

    /** True when TinyASR is bundled in this build. */
    val canSpeakToText get() = engineInstalled

    private fun chosenSpeechLang(): String =
        SpeechLanguages.pick(prefs.getString(PREF_SPEECH_LANG, SpeechLanguages.HINGLISH) ?: SpeechLanguages.HINGLISH, SpeechLanguages.BUNDLED)

    private fun romanizeHinglish(): Boolean = prefs.getBoolean(PREF_HINGLISH_ROMAN, false)

    /** Top frequent words from the user's own journal entries to bias TinyASR's vocabulary. */
    private fun journalContextWords(): String? {
        val counts = HashMap<String, Int>()
        for (e in _entries.value.take(60)) {
            for (raw in "${e.title} ${e.body}".split(Regex("[^\\p{L}\\p{N}]+"))) {
                if (raw.length in 4..24) counts[raw] = (counts[raw] ?: 0) + 1
            }
        }
        return counts.entries.sortedByDescending { it.value }.take(50).joinToString(", ") { it.key }.ifBlank { null }
    }

    /**
     * Speak to text using TinyASR natively on-device. AKS always records the audio itself, so
     * nothing said is ever lost, and streams PCM directly into TinyASR for live transcription.
     * When [appendToEntryId] is set, newly dictated words are appended to that existing entry.
     */
    fun startSpeakToText(appendToEntryId: String? = null): Boolean {
        if (_capture.value != null) return true
        if (!canSpeakToText) return false
        val rec = runCatching { Recorder(ctx.cacheDir).also { it.start() } }
            .getOrElse { say(it.message ?: "Couldn't start the microphone. Another app may be using it."); return true }
        recorder = rec
        RecordingService.start(ctx)
        val lang = chosenSpeechLang()
        val label = when {
            lang.equals(SpeechLanguages.HINGLISH, ignoreCase = true) -> "TinyASR · Hinglish (on-device)"
            lang.startsWith("hi", ignoreCase = true) -> "TinyASR · हिन्दी (on-device)"
            else -> "TinyASR · English (on-device)"
        }
        _capture.value = Capture(CaptureMode.SpeakToText, engine = label, appendToEntryId = appendToEntryId)
        engine.startLive(
            language = lang,
            contextWords = journalContextWords(),
            romanizeHinglish = romanizeHinglish(),
            onStatus = { status, warming ->
                _capture.update { c ->
                    c?.copy(
                        warming = warming,
                        engine = when {
                            warming -> status
                            c.paused -> "Paused · tap Resume to continue"
                            else -> label
                        },
                    )
                }
            },
            onCommit = { t -> _capture.update { it?.copy(text = appendSegment(it.text, t), partial = "") } },
            onReplace = { full -> _capture.update { it?.copy(text = full, partial = "") } },
            onPartial = { p -> _capture.update { it?.copy(partial = p) } },
            onFailed = { why ->
                rec.onPcm = null
                _capture.update { it?.copy(gap = true, warming = false, partial = "", engine = "TinyASR stopped: $why. Still recording; the rest is kept as audio.") }
            },
        )
        rec.onPcm = engine::feed
        return true
    }

    /** Pauses or resumes the active voice note or live dictation without ending the entry. */
    fun togglePauseCapture() {
        val cap = _capture.value ?: return
        if (cap.saving) return
        val rec = recorder ?: return
        val now = System.currentTimeMillis()
        if (!cap.paused) {
            rec.pause()
            _capture.update { it?.copy(paused = true, pausedAtMs = now, engine = "Paused · tap Resume to continue") }
        } else {
            val delta = if (cap.pausedAtMs > 0L) (now - cap.pausedAtMs).coerceAtLeast(0L) else 0L
            rec.resume()
            val resumedLabel = if (cap.mode == CaptureMode.Voice) "Recording on this phone"
            else when {
                chosenSpeechLang().equals(SpeechLanguages.HINGLISH, ignoreCase = true) -> "TinyASR · Hinglish (on-device)"
                chosenSpeechLang().startsWith("hi", ignoreCase = true) -> "TinyASR · हिन्दी (on-device)"
                else -> "TinyASR · English (on-device)"
            }
            _capture.update { it?.copy(paused = false, pausedAtMs = 0L, totalPausedMs = it.totalPausedMs + delta, engine = resumedLabel) }
        }
    }

    private fun appendSegment(existing: String, next: String): String {
        if (existing.isEmpty()) return next
        if (next.isEmpty()) return existing
        return if (existing.last().isWhitespace() || next.first().isWhitespace()) existing + next else "$existing $next"
    }

    val level get() = recorder?.level ?: 0f

    /** Stops capture and saves. A recording is never lost: if no words came out, it is kept as a voice note. */
    fun stopCapture(onSaved: (String) -> Unit) {
        val cap = _capture.value ?: return
        if (cap.saving) return
        _capture.value = cap.copy(saving = true)
        val rec = recorder; recorder = null
        io { try {
            val pcm = rec?.stop()
            if (cap.mode == CaptureMode.SpeakToText) {
                // Flush TinyASR so the final words and paragraph formatting land before saving.
                engine.finishLive()
            }
            val now = _capture.value ?: cap
            val text = Tidy.join(now.text, now.partial).trim()
            val appendId = cap.appendToEntryId
            if (appendId != null) {
                pcm?.delete()
                if (text.isNotBlank()) {
                    write {
                        val cur = db.get(appendId)
                        if (cur != null) {
                            db.save(cur.copy(body = join(cur.body, text), fromVoice = true, updatedAt = System.currentTimeMillis()))
                        } else {
                            db.save(Entry(id = appendId, createdAt = cap.startedAt, body = text, fromVoice = true))
                        }
                    }
                    reload()
                } else {
                    say("No new words were caught.")
                }
                withContext(Dispatchers.Main) { onSaved(appendId); _capture.value = null }
                return@io
            }
            // Speak to text keeps only the words, unless some may be missing: then the audio stays too.
            val keepAudio = cap.mode == CaptureMode.Voice || text.isBlank() || now.gap
            var e = Entry(createdAt = cap.startedAt, body = text, fromVoice = text.isNotBlank())
            if (keepAudio && pcm != null && pcm.length() > SAMPLE_RATE) e = voiceEntry(e, pcm)
            else if (cap.mode == CaptureMode.Voice) say("That was too short to save. Record for at least a second.")
            pcm?.delete()
            if (cap.mode == CaptureMode.SpeakToText && e.hasAudio) say(
                if (text.isBlank()) "No words were caught, so your recording was saved as a voice note."
                else "Saved. A few words may be missing, so the recording is kept with the text. Open the entry and tap Turn into text to redo it.")
            if (!e.isEmpty) write { db.save(e) }
            reload()
            // Navigate first, then end the capture, so the capture screen never pops itself.
            withContext(Dispatchers.Main) { if (!e.isEmpty) onSaved(e.id); _capture.value = null }
        } finally { _capture.value = null; RecordingService.stop(ctx) } }
    }

    fun discardCapture() {
        engine.cancelLive()
        val rec = recorder; recorder = null
        viewModelScope.launch(Dispatchers.IO) { rec?.stop()?.delete() }
        RecordingService.stop(ctx)
        _capture.value = null
    }

    private fun join(a: String, b: String) = listOf(a.trim(), b.trim()).filter(String::isNotEmpty).joinToString(" ")

    // ---- Voice to text, and freeing space ------------------------------------------------

    /** Transcribes a saved voice note offline. With [removeAudio], deletes the recording afterwards. */
    fun transcribe(id: String, removeAudio: Boolean, language: String? = null) {
        transcribeJobs[id]?.cancel()
        val job = viewModelScope.launch(Dispatchers.IO) {
            RecordingService.startTranscribing(ctx)
            try {
                transcribeNow(id, removeAudio, language)
            } catch (_: CancellationException) {
                say("Transcription cancelled.")
            } catch (e: Exception) {
                say(e.message ?: "Something went wrong. Please try again.")
            } finally {
                transcribeJobs.remove(id)
                RecordingService.stopTranscribing(ctx)
            }
        }
        transcribeJobs[id] = job
    }

    /** Cancels an in-progress voice-note transcription immediately. */
    fun cancelTranscribe(id: String) {
        transcribeJobs.remove(id)?.cancel()
    }

    /** Converts every voice note that has no text yet, then removes its audio. */
    fun convertAllVoiceNotes() = io {
        val targets = _entries.value.filter { it.hasAudio && it.body.isBlank() }
        if (targets.isEmpty()) { say("All your recordings already have text."); return@io }
        var freed = 0L; var done = 0
        RecordingService.startTranscribing(ctx)
        try {
            for (e in targets) runCatching { transcribeNow(e.id, removeAudio = true, language = null) }.onSuccess { if (it) { done++; freed += e.audioBytes } }
        } finally {
            RecordingService.stopTranscribing(ctx)
        }
        val left = targets.size - done
        say("Turned $done of ${targets.size} recordings into text and freed ${formatBytes(freed)}." + if (left > 0) " $left kept as audio: no clear words were found in them." else "")
    }

    private suspend fun transcribeNow(id: String, removeAudio: Boolean, language: String?): Boolean {
        check(engineInstalled) { "The offline TinyASR speech engine is missing from this build of AKS." }
        if (db.get(id) == null) return false
        val clip = audio.read(id) ?: error("This recording could not be read.")
        val tmp = File(ctx.cacheDir, "decode-$id")
        _converting.update { it + (id to 0f) }
        try {
            tmp.writeBytes(clip); clip.fill(0)
            val lang = language ?: chosenSpeechLang()
            val text = engine.transcribeFile(tmp, lang, journalContextWords(), romanizeHinglish()) { p ->
                _converting.update { it + (id to p) }
            }.trim()
            tmp.delete()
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
                w.settings(JSONObject().put("reminder", ReminderScheduler.reminderJson(ctx)).put("daily", Daily.json(ctx)))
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
        settings?.let { runCatching { ReminderScheduler.restore(ctx, it) }; runCatching { Daily.restore(ctx, it) } }
        withAudio.forEach { audio.rename(STAGE + it, it) }
        staged.forEach { e -> db.save(if (e.hasAudio && e.id !in withAudio) e.copy(audioBytes = 0, audioMs = 0, audioMime = "") else e) }
        return staged.size
    }

    override fun onCleared() { player.stop(); tts?.shutdown(); engine.close(); recorder?.stop(); RecordingService.stop(ctx) }

    companion object {
        private const val STAGE = "stage-"
        private const val EMBED_TABLE = "embed/potion-base-8m.aksv"
        private const val EMBED_VOCAB = "embed/potion-base-8m.vocab"
        /** Stored with every vector; a new model version re-indexes the journal by itself. */
        private const val EMBED_VERSION = "potion-base-8m@bf8b0566/int8"
        /** Cosine thresholds measured on potion-base-8M (see docs/meaning-search.md). */
        const val SEARCH_MIN = 0.22f
        const val RELATED_MIN = 0.33f
        private val HINGLISH = setOf("hai", "nahi", "kya", "main", "mai", "mera", "meri", "tha", "thi", "aur", "ki", "ka", "ke", "mein", "ko",
            "se", "hum", "kar", "raha", "rahi", "bhi", "toh", "to", "ye", "yeh", "vo", "voh", "aaj", "kal", "bahut", "accha", "acha", "lekin", "par").map(Search::fold).toSet()

        fun formatBytes(b: Long): String = when {
            b >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", b / (1L shl 30).toDouble())
            b >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", b / (1L shl 20).toDouble())
            else -> "${(b / 1024).coerceAtLeast(if (b > 0) 1 else 0)} KB"
        }
    }
}
