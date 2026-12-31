package app.aks.journal

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.zip.GZIPInputStream
import kotlin.math.abs

/** JNI bridge to native libtinyasr_jni.so (Rust TinyASR + TinyLID + Silero VAD + TinyPar). */
internal object TinyAsrNative {
    val loaded: Boolean = runCatching { System.loadLibrary("tinyasr_jni"); true }.getOrDefault(false)

    @JvmStatic external fun nativeLoadFile(asrPath: String, vadPath: String, paraPath: String?): Long
    @JvmStatic external fun nativeFree(handle: Long)

    @JvmStatic external fun nativeSessionNew(modelHandle: Long, lang: String, beam: Int, lowCpu: Boolean): Long
    @JvmStatic external fun nativeSessionSetContext(sessionHandle: Long, words: String?, score: Float)
    @JvmStatic external fun nativeSessionPush(sessionHandle: Long, pcm: FloatArray, len: Int): ByteArray?
    @JvmStatic external fun nativeSessionFinish(sessionHandle: Long): ByteArray?
    @JvmStatic external fun nativeSessionFree(sessionHandle: Long)

    @JvmStatic external fun nativeFileNew(modelHandle: Long, lang: String, beam: Int): Long
    @JvmStatic external fun nativeFileSetContext(fileHandle: Long, words: String?, score: Float)
    @JvmStatic external fun nativeFilePush(fileHandle: Long, pcm: FloatArray, offset: Int, len: Int)
    @JvmStatic external fun nativeFileFinish(fileHandle: Long)
    @JvmStatic external fun nativeFileNext(fileHandle: Long): ByteArray?
    @JvmStatic external fun nativeFileProgress(fileHandle: Long): Float
    @JvmStatic external fun nativeFileFree(fileHandle: Long)

    @JvmStatic external fun nativeLidLoadFile(lidPath: String, vadPath: String?): Long
    @JvmStatic external fun nativeLidDetect(lidHandle: Long, pcm: FloatArray, len: Int, candidates: String): ByteArray?
    @JvmStatic external fun nativeLidFree(lidHandle: Long)
}

/** Joins transcript pieces cleanly: drops words repeated across a chunk boundary, tidies spaces. */
object Tidy {
    fun join(a: String, b: String): String {
        val left = a.trim(); var right = b.trim()
        if (left.isEmpty()) return capital(right)
        if (right.isEmpty()) return left
        val lw = left.split(Regex("\\s+")); val rw = right.split(Regex("\\s+"))
        for (k in minOf(4, lw.size, rw.size) downTo 1) {
            if (lw.takeLast(k).map(::key) == rw.take(k).map(::key)) { right = rw.drop(k).joinToString(" "); break }
        }
        if (right.isEmpty()) return left
        val endsSentence = left.last() in ".?!।"
        return "$left ${if (endsSentence) capital(right) else right}"
    }
    private fun key(w: String) = w.lowercase().filter { it.isLetterOrDigit() || it.category == CharCategory.NON_SPACING_MARK || it.category == CharCategory.COMBINING_SPACING_MARK }
    private fun capital(s: String) = s.replaceFirstChar { if (it in 'a'..'z') it.uppercaseChar() else it }
}

/** A word with start/end timestamps (seconds) from TinyASR. */
data class TimedWord(val text: String, val start: Float, val end: Float, val join: Boolean = false)

/**
 * Merges timestamped Hindi and English TinyASR passes for code-mixed Hinglish recordings.
 * Each model quietly drops stretches spoken in the other language; merging by pause-delimited
 * time spans rescues dropped English stretches while preserving Devanagari + inline English
 * loanwords from the Hindi model. Pure logic, unit-tested.
 */
object HinglishMerger {
    private data class Span(val start: Float, val end: Float, val words: List<TimedWord>) {
        val spokenCount: Int get() = words.count { it.text.isNotBlank() }
    }

    private fun groupSpans(words: List<TimedWord>, gapSec: Float = 0.85f): List<Span> {
        val real = words.filter { it.text.isNotBlank() }
        if (real.isEmpty()) return emptyList()
        val out = ArrayList<Span>()
        var cur = ArrayList<TimedWord>().apply { add(real[0]) }
        var end = real[0].end
        for (i in 1 until real.size) {
            val w = real[i]
            if (w.start - end > gapSec) {
                out.add(Span(cur.first().start, end, cur))
                cur = ArrayList<TimedWord>().apply { add(w) }
            } else {
                cur.add(w)
            }
            if (w.end > end) end = w.end
        }
        out.add(Span(cur.first().start, end, cur))
        return out
    }

    private fun overlaps(a: Span, b: Span): Boolean = a.start < b.end + 0.25f && b.start < a.end + 0.25f

    fun merge(hiWords: List<TimedWord>, enWords: List<TimedWord>): String {
        val hiSpans = groupSpans(hiWords)
        val enSpans = groupSpans(enWords)
        if (hiSpans.isEmpty()) return format(enWords)
        if (enSpans.isEmpty()) return format(hiWords)

        val chosen = ArrayList<Span>()
        val usedEn = BooleanArray(enSpans.size)

        for (h in hiSpans) {
            val matchingEnIdx = enSpans.indices.filter { overlaps(h, enSpans[it]) }
            if (matchingEnIdx.isEmpty()) {
                chosen.add(h)
            } else {
                val enTotal = matchingEnIdx.sumOf { enSpans[it].spokenCount }
                // If Hindi quietly dropped most of this stretch while English captured it, rescue with English.
                if (enTotal >= 3 && h.spokenCount * 100 < enTotal * 40) {
                    matchingEnIdx.forEach { idx -> if (!usedEn[idx]) { chosen.add(enSpans[idx]); usedEn[idx] = true } }
                } else {
                    chosen.add(h)
                    matchingEnIdx.forEach { usedEn[it] = true }
                }
            }
        }
        // Any English stretch completely missed by the Hindi model (0 overlapping Hindi words).
        for (i in enSpans.indices) {
            if (!usedEn[i]) chosen.add(enSpans[i])
        }
        chosen.sortBy { it.start }
        return format(chosen.flatMap { it.words })
    }

    fun format(words: List<TimedWord>): String {
        val sb = StringBuilder()
        for (w in words) {
            if (w.text.isEmpty()) continue
            if (!w.join && sb.isNotEmpty() && !sb.last().isWhitespace()) sb.append(' ')
            sb.append(w.text)
        }
        return sb.toString().trim()
    }
}

/**
 * TinyASR (Apache-2.0, Telegram / dkaraush) running natively on-device via Rust + JNI.
 *
 * Supports:
 * - Live streaming Speak-to-Text (with Silero VAD + end-of-turn + Hinglish silent-drop watchdog
 *   + personal journal context biasing)
 * - Streaming multi-hour Voice-Note-to-Text (constant RAM via MediaCodec streaming + dual-model
 *   Hinglish segment merging + TinyLID auto-language detection)
 * - Reference-counted native handles so concurrent live and background sessions never race.
 */
class TinyAsrEngine(private val context: Context) {
    private class NativeLease(val lang: String, val handle: Long) {
        var refs = 0
        var retired = false
    }

    private val fileLock = Mutex()
    private val poolLock = Any()
    private val extractLock = Any()

    // Single dedicated thread so native pin_to_big_cores() applies consistently to TinyASR's pool.
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "aks-tinyasr").apply { isDaemon = true } }
    private val dispatcher = worker.asCoroutineDispatcher()

    // Keep up to two loaded ASR models (hi + en = ~85 MB total) so Hinglish rescue needs zero reload.
    private val models = HashMap<String, NativeLease>()
    private var lidModel: NativeLease? = null
    @Volatile private var closed = false

    @Volatile private var liveRunning = false
    private var liveQueue = LinkedBlockingQueue<FloatArray>()
    private var liveDone = CompletableDeferred<Unit>()
    private var liveThread: Thread? = null

    /** Built in. False only if the APK was built without the bundled TinyASR models or native lib. */
    val installed: Boolean by lazy {
        TinyAsrNative.loaded &&
            assetHasSize(EN_ASSET, EN_BYTES) &&
            assetHasSize(HI_ASSET, HI_BYTES) &&
            assetHasSize(VAD_ASSET, VAD_BYTES) &&
            assetHasSize(PARA_ASSET, PARA_BYTES) &&
            assetHasSize(LID_ASSET, LID_BYTES)
    }

    private fun assetHasSize(asset: String, expected: Long): Boolean =
        runCatching { context.assets.openFd(asset).use { it.length == expected } }.getOrDefault(false)

    /** Removes obsolete Shruti downloads from earlier versions of AKS. */
    fun removeOldDownload() {
        runCatching {
            File(File(context.filesDir, "models"), "shruti.cact").delete()
            File(context.filesDir, "models").delete()
        }
    }

    private fun isHinglish(mode: String): Boolean = mode.equals(SpeechLanguages.HINGLISH, ignoreCase = true)

    private fun codeFor(bcp47: String): String =
        if (bcp47.replace('_', '-').lowercase(java.util.Locale.ROOT).startsWith("hi") || isHinglish(bcp47)) "hi" else "en"

    private fun extractIfNeeded(assetPath: String, outName: String): File = synchronized(extractLock) {
        val dir = File(context.noBackupFilesDir, "tinyasr").apply { mkdirs() }
        val out = File(dir, outName)
        val stamp = File(dir, "$outName.ok")
        if (out.isFile && stamp.isFile && stamp.readText() == MODEL_TAG) return out
        val tmp = File(dir, "$outName.tmp")
        context.assets.open(assetPath).use { raw ->
            GZIPInputStream(raw).use { gz ->
                tmp.outputStream().buffered().use { dst -> gz.copyTo(dst) }
            }
        }
        if (out.exists()) out.delete()
        check(tmp.renameTo(out)) { "Could not prepare TinyASR model file." }
        stamp.writeText(MODEL_TAG)
        out
    }

    /** Acquires a ref-counted lease on the native ASR model for [lang] ("en" or "hi"). */
    private fun acquireModel(lang: String): NativeLease {
        check(installed) { "The offline TinyASR speech engine is missing from this build of AKS." }
        synchronized(poolLock) {
            check(!closed) { "TinyASR engine has been closed." }
            models[lang]?.let {
                it.refs++
                return it
            }
        }

        val asrAsset = if (lang == "hi") HI_ASSET else EN_ASSET
        val asrOut = if (lang == "hi") "hi-mr-ur.tzf" else "en-ru-uk.tzf"
        val asrFile = extractIfNeeded(asrAsset, asrOut)
        val vadFile = extractIfNeeded(VAD_ASSET, "silero_vad.onnx")
        val paraFile = extractIfNeeded(PARA_ASSET, "tinypar.tpar")
        val handle = TinyAsrNative.nativeLoadFile(asrFile.path, vadFile.path, paraFile.path)

        var displaced = 0L
        val lease = synchronized(poolLock) {
            if (closed) {
                displaced = handle
                null
            } else {
                val existing = models[lang]
                if (existing != null) {
                    displaced = handle
                    existing.refs++
                    existing
                } else {
                    NativeLease(lang, handle).also {
                        it.refs = 1
                        models[lang] = it
                    }
                }
            }
        }
        if (displaced != 0L) TinyAsrNative.nativeFree(displaced)
        return lease ?: error("TinyASR engine has been closed.")
    }

    private fun releaseModel(lease: NativeLease) {
        val toFree = synchronized(poolLock) {
            lease.refs--
            if (lease.refs <= 0 && (lease.retired || closed)) {
                if (models[lease.lang] === lease) models.remove(lease.lang)
                lease.handle
            } else 0L
        }
        if (toFree != 0L) TinyAsrNative.nativeFree(toFree)
    }

    private fun acquireLid(): NativeLease {
        check(installed) { "The offline TinyASR speech engine is missing from this build of AKS." }
        synchronized(poolLock) {
            check(!closed) { "TinyASR engine has been closed." }
            lidModel?.let {
                it.refs++
                return it
            }
        }
        val lidFile = extractIfNeeded(LID_ASSET, "tinylid.bin")
        val vadFile = extractIfNeeded(VAD_ASSET, "silero_vad.onnx")
        val handle = TinyAsrNative.nativeLidLoadFile(lidFile.path, vadFile.path)

        var displaced = 0L
        val lease = synchronized(poolLock) {
            if (closed) {
                displaced = handle
                null
            } else {
                val existing = lidModel
                if (existing != null) {
                    displaced = handle
                    existing.refs++
                    existing
                } else {
                    NativeLease("lid", handle).also {
                        it.refs = 1
                        lidModel = it
                    }
                }
            }
        }
        if (displaced != 0L) TinyAsrNative.nativeLidFree(displaced)
        return lease ?: error("TinyASR engine has been closed.")
    }

    private fun releaseLid(lease: NativeLease) {
        val toFree = synchronized(poolLock) {
            lease.refs--
            if (lease.refs <= 0 && (lease.retired || closed)) {
                if (lidModel === lease) lidModel = null
                lease.handle
            } else 0L
        }
        if (toFree != 0L) TinyAsrNative.nativeLidFree(toFree)
    }

    /**
     * Pre-extracts and warms the active speech model in the background so the first tap on
     * Speak-to-Text starts immediately without an unzip stall.
     */
    suspend fun prewarm(language: String) {
        if (!installed || closed) return
        val lang = codeFor(language)
        withContext(dispatcher) {
            runCatching {
                val lease = acquireModel(lang)
                releaseModel(lease)
            }
        }
    }

    /** Runs a quick single-slice English rescue pass on a dropped Hinglish audio segment. */
    private fun rescueEnglishSlice(pcm: FloatArray, contextWords: String?): String {
        if (pcm.size < SAMPLE_RATE / 2) return ""
        val lease = runCatching { acquireModel("en") }.getOrNull() ?: return ""
        var file = 0L
        return try {
            file = TinyAsrNative.nativeFileNew(lease.handle, "en", 2)
            if (!contextWords.isNullOrBlank()) TinyAsrNative.nativeFileSetContext(file, contextWords, 1.5f)
            TinyAsrNative.nativeFilePush(file, pcm, 0, pcm.size)
            TinyAsrNative.nativeFileFinish(file)
            val sb = StringBuilder()
            drainFileText(file, sb)
            sb.toString().trim()
        } catch (_: Exception) {
            ""
        } finally {
            if (file != 0L) TinyAsrNative.nativeFileFree(file)
            releaseModel(lease)
        }
    }

    /**
     * Starts a live streaming recognition session.
     * In Hinglish mode, runs the Hindi model live with personal context biasing AND a silent-drop
     * ring-buffer watchdog: if the user speaks ≥1.8 s of audio and the Hindi model emits zero words
     * (typical when switching to a pure English sentence), the watchdog rescues that slice via the
     * English model in ~60–100 ms and commits it live.
     */
    fun startLive(
        language: String,
        contextWords: String? = null,
        onCommit: (String) -> Unit,
        onReplace: (String) -> Unit,
        onPartial: (String) -> Unit,
        onFailed: (String) -> Unit,
    ) {
        cancelLive()
        val hinglish = isHinglish(language)
        val lang = codeFor(language)
        val queue = LinkedBlockingQueue<FloatArray>().also { liveQueue = it }
        val done = CompletableDeferred<Unit>().also { liveDone = it }
        val lowCpu = Runtime.getRuntime().availableProcessors() <= 6
        liveRunning = true
        liveThread = Thread {
            var lease: NativeLease? = null
            var session = 0L
            // 10-second rolling buffer for Hinglish silent-drop rescue (~640 KB).
            val ringCap = SAMPLE_RATE * 10
            val ring = if (hinglish) FloatArray(ringCap) else FloatArray(0)
            var ringLen = 0
            var speechSamplesSinceText = 0
            var silenceSamples = 0
            var rescuedAny = false

            fun flushRescue() {
                if (!hinglish || ringLen < SAMPLE_RATE) return
                val slice = ring.copyOf(ringLen)
                ringLen = 0; speechSamplesSinceText = 0; silenceSamples = 0
                val rescued = rescueEnglishSlice(slice, contextWords)
                if (rescued.isNotBlank()) {
                    rescuedAny = true
                    onCommit(rescued)
                }
            }

            try {
                lease = acquireModel(lang)
                session = TinyAsrNative.nativeSessionNew(lease.handle, lang, 4, lowCpu)
                if (!contextWords.isNullOrBlank()) {
                    TinyAsrNative.nativeSessionSetContext(session, contextWords, 1.5f)
                }
                while (true) {
                    val chunk = try { queue.take() } catch (_: InterruptedException) { break }
                    if (chunk.isEmpty()) break

                    if (hinglish) {
                        var peak = 0f
                        for (v in chunk) { val a = abs(v); if (a > peak) peak = a }
                        if (peak > 0.035f) {
                            speechSamplesSinceText += chunk.size
                            silenceSamples = 0
                        } else {
                            silenceSamples += chunk.size
                        }
                        if (ringLen + chunk.size <= ringCap) {
                            System.arraycopy(chunk, 0, ring, ringLen, chunk.size)
                            ringLen += chunk.size
                        } else if (chunk.size < ringCap) {
                            val keep = ringCap - chunk.size
                            System.arraycopy(ring, ringLen - keep, ring, 0, keep)
                            System.arraycopy(chunk, 0, ring, keep, chunk.size)
                            ringLen = ringCap
                        }
                    }

                    val raw = TinyAsrNative.nativeSessionPush(session, chunk, chunk.size)
                    var emittedText = false
                    if (raw != null) {
                        emittedText = dispatchEvents(
                            raw.toString(Charsets.UTF_8),
                            onCommit = onCommit,
                            // If Hinglish rescue injected English turns, don't let TinyPar's final replace wipe them.
                            onReplace = { full -> if (!rescuedAny) onReplace(full) },
                            onPartial = onPartial,
                        )
                    }
                    if (hinglish) {
                        if (emittedText) {
                            ringLen = 0; speechSamplesSinceText = 0; silenceSamples = 0
                        } else if (
                            (speechSamplesSinceText >= SAMPLE_RATE * 2 && silenceSamples >= SAMPLE_RATE / 2) ||
                            speechSamplesSinceText >= SAMPLE_RATE * 6
                        ) {
                            flushRescue()
                        }
                    }
                }
                if (liveRunning) {
                    val tail = TinyAsrNative.nativeSessionFinish(session)
                    var tailEmitted = false
                    if (tail != null) {
                        tailEmitted = dispatchEvents(
                            tail.toString(Charsets.UTF_8),
                            onCommit = onCommit,
                            onReplace = { full -> if (!rescuedAny) onReplace(full) },
                            onPartial = onPartial,
                        )
                    }
                    if (hinglish && !tailEmitted && speechSamplesSinceText >= SAMPLE_RATE) {
                        flushRescue()
                    }
                }
            } catch (e: Exception) {
                if (liveRunning) onFailed(e.message ?: "TinyASR stopped unexpectedly.")
            } finally {
                if (session != 0L) TinyAsrNative.nativeSessionFree(session)
                lease?.let(::releaseModel)
                liveRunning = false
                done.complete(Unit)
            }
        }.apply { name = "aks-tinyasr-live"; start() }
    }

    /** Called from the recording thread with every PCM buffer; never blocks it. */
    fun feed(pcm: ShortArray, n: Int) {
        if (!liveRunning || n <= 0) return
        val floats = FloatArray(n) { pcm[it] / 32768f }
        liveQueue.offer(floats)
    }

    /** Signals end-of-audio and waits for TinyASR to flush final words. */
    suspend fun finishLive() {
        if (!liveRunning && liveDone.isCompleted) return
        liveQueue.offer(FloatArray(0))
        liveDone.await()
        liveThread = null
    }

    /** Aborts a live session immediately without waiting for final decode. */
    fun cancelLive() {
        liveRunning = false
        liveQueue.clear()
        liveQueue.offer(FloatArray(0))
        liveThread?.interrupt()
        liveThread = null
    }

    /**
     * Streams a stored audio file directly from MediaCodec into TinyASR (constant RAM, even for
     * multi-hour recordings).
     * - In Hinglish mode: runs both Hindi and English passes and merges segments by timestamp so
     *   neither Hindi nor English stretches are ever silently dropped.
     * - In English/Hindi mode: runs a single streaming pass in the selected language.
     */
    suspend fun transcribeFile(
        audioFile: File,
        language: String = SpeechLanguages.HINGLISH,
        contextWords: String? = null,
        progress: (Float) -> Unit = {},
    ): String = fileLock.withLock {
        withContext(dispatcher) {
            if (isHinglish(language)) {
                val hiWords = runStreamingPass(audioFile, "hi", contextWords) { p -> progress(p * 0.5f) }
                val enWords = runStreamingPass(audioFile, "en", contextWords) { p -> progress(0.5f + p * 0.5f) }
                progress(1f)
                HinglishMerger.merge(hiWords, enWords)
            } else {
                val lang = codeFor(language)
                val words = runStreamingPass(audioFile, lang, contextWords, progress)
                progress(1f)
                HinglishMerger.format(words)
            }
        }
    }

    private fun runStreamingPass(
        audioFile: File,
        lang: String,
        contextWords: String?,
        progress: (Float) -> Unit,
    ): List<TimedWord> {
        val lease = acquireModel(lang)
        var file = 0L
        val out = ArrayList<TimedWord>()
        try {
            file = TinyAsrNative.nativeFileNew(lease.handle, lang, 4)
            if (!contextWords.isNullOrBlank()) TinyAsrNative.nativeFileSetContext(file, contextWords, 1.5f)
            var chunksSeen = 0
            AudioCodec.decodeToPcmStream(audioFile) { chunk, n, _ ->
                TinyAsrNative.nativeFilePush(file, chunk, 0, n)
                drainFileWords(file, out)
                chunksSeen++
                val p = TinyAsrNative.nativeFileProgress(file)
                if (p >= 0f) progress((p * 0.9f).coerceIn(0f, 0.9f))
                else progress((chunksSeen / (chunksSeen + 4f)).coerceIn(0f, 0.85f))
            }
            TinyAsrNative.nativeFileFinish(file)
            drainFileWords(file, out)
            return out
        } finally {
            if (file != 0L) TinyAsrNative.nativeFileFree(file)
            releaseModel(lease)
        }
    }

    private fun drainFileText(file: Long, out: StringBuilder) {
        while (true) {
            val raw = TinyAsrNative.nativeFileNext(file) ?: break
            val words = runCatching { JSONArray(raw.toString(Charsets.UTF_8)) }.getOrNull() ?: continue
            appendWords(out, words)
        }
    }

    private fun drainFileWords(file: Long, out: MutableList<TimedWord>) {
        while (true) {
            val raw = TinyAsrNative.nativeFileNext(file) ?: break
            val arr = runCatching { JSONArray(raw.toString(Charsets.UTF_8)) }.getOrNull() ?: continue
            for (i in 0 until arr.length()) {
                val w = arr.optJSONObject(i) ?: continue
                val text = w.optString("text")
                if (text.isEmpty()) continue
                out.add(TimedWord(text, w.optDouble("start", 0.0).toFloat(), w.optDouble("end", 0.0).toFloat(), w.optBoolean("join", false)))
            }
        }
    }

    private fun dispatchEvents(
        json: String,
        onCommit: (String) -> Unit,
        onReplace: (String) -> Unit,
        onPartial: (String) -> Unit,
    ): Boolean {
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return false
        var anyText = false
        for (i in 0 until arr.length()) {
            val ev = arr.optJSONObject(i) ?: continue
            when (ev.optString("type")) {
                "commit" -> {
                    val text = formatWords(ev.optJSONArray("words"))
                    if (text.isNotEmpty()) { anyText = true; onCommit(text) }
                }
                "replace" -> {
                    val text = formatWords(ev.optJSONArray("words"))
                    if (text.isNotEmpty()) { anyText = true; onReplace(text) }
                }
                "partial" -> {
                    val sb = StringBuilder()
                    ev.optJSONArray("open")?.let { appendWords(sb, it) }
                    ev.optJSONArray("tail")?.let { appendWords(sb, it) }
                    val p = sb.toString()
                    if (p.isNotBlank()) anyText = true
                    onPartial(p)
                }
            }
        }
        return anyText
    }

    fun close() {
        closed = true
        cancelLive()
        val toFreeAsr = ArrayList<Long>()
        var freeLid = 0L
        synchronized(poolLock) {
            val iter = models.values.iterator()
            while (iter.hasNext()) {
                val m = iter.next()
                m.retired = true
                if (m.refs <= 0) { toFreeAsr.add(m.handle); iter.remove() }
            }
            lidModel?.let {
                it.retired = true
                if (it.refs <= 0) { freeLid = it.handle; lidModel = null }
            }
        }
        worker.execute {
            toFreeAsr.forEach { TinyAsrNative.nativeFree(it) }
            if (freeLid != 0L) TinyAsrNative.nativeLidFree(freeLid)
        }
        worker.shutdown()
    }

    companion object {
        const val MODEL_TAG = "tinyasr-c2e03f26"
        const val EN_ASSET = "tinyasr/en-ru-uk.tzf.tpack"
        const val HI_ASSET = "tinyasr/hi-mr-ur.tzf.tpack"
        const val VAD_ASSET = "tinyasr/silero_vad.onnx.tpack"
        const val PARA_ASSET = "tinyasr/tinypar.tpar.tpack"
        const val LID_ASSET = "tinyasr/tinylid.bin.tpack"
        const val EN_BYTES = 33_400_935L
        const val HI_BYTES = 31_845_599L
        const val VAD_BYTES = 1_936_861L
        const val PARA_BYTES = 714_848L
        const val LID_BYTES = 3_878_012L

        internal fun formatWords(words: JSONArray?): String {
            if (words == null || words.length() == 0) return ""
            return StringBuilder().also { appendWords(it, words) }.toString()
        }

        internal fun appendWords(out: StringBuilder, words: JSONArray) {
            for (i in 0 until words.length()) {
                val w = words.optJSONObject(i) ?: continue
                val text = w.optString("text")
                if (text.isEmpty()) continue
                val join = w.optBoolean("join", false)
                if (!join && out.isNotEmpty() && !out.last().isWhitespace()) out.append(' ')
                out.append(text)
            }
        }
    }
}

/**
 * Which language mode to dictate in. Pure logic, unit-tested.
 */
object SpeechLanguages {
    const val ENGLISH = "en-IN"
    const val HINGLISH = "hinglish"
    val BUNDLED = listOf("hinglish", "en-IN", "hi-IN")

    private fun norm(tag: String) = tag.replace('_', '-').lowercase(java.util.Locale.ROOT)
    private fun lang(tag: String) = norm(tag).substringBefore('-')

    /** True when [installed] has any variant of [language] (for example "hi" matches "hi-IN"). */
    fun has(installed: List<String>?, language: String) = installed.orEmpty().any { lang(it) == lang(language) }

    fun pick(wanted: String, installed: List<String>?): String {
        if (installed.isNullOrEmpty()) return if (lang(wanted) == "en") wanted else ENGLISH
        installed.firstOrNull { norm(it) == norm(wanted) }?.let { return it }
        installed.firstOrNull { lang(it) == lang(wanted) }?.let { return it }
        installed.firstOrNull { norm(it) == norm(ENGLISH) }?.let { return it }
        installed.firstOrNull { lang(it) == "en" }?.let { return it }
        return wanted
    }
}
