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

/** JNI bridge to native libtinyasr_jni.so (Rust TinyASR + TinyLID + Silero VAD + TinyPar). */
internal object TinyAsrNative {
    val loaded: Boolean = runCatching { System.loadLibrary("tinyasr_jni"); true }.getOrDefault(false)

    @JvmStatic external fun nativeLoadFile(asrPath: String, vadPath: String, paraPath: String?): Long
    @JvmStatic external fun nativeFree(handle: Long)

    @JvmStatic external fun nativeSessionNew(modelHandle: Long, lang: String, beam: Int, lowCpu: Boolean): Long
    @JvmStatic external fun nativeSessionPush(sessionHandle: Long, pcm: FloatArray, len: Int): ByteArray?
    @JvmStatic external fun nativeSessionFinish(sessionHandle: Long): ByteArray?
    @JvmStatic external fun nativeSessionFree(sessionHandle: Long)

    @JvmStatic external fun nativeFileNew(modelHandle: Long, lang: String, beam: Int): Long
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

/**
 * TinyASR (Apache-2.0, Telegram / dkaraush) running natively on-device via Rust + JNI.
 *
 * Handles both live streaming speak-to-text (with Silero VAD + end-of-turn detection) and
 * full-context transcription of saved voice notes (with TinyLID auto-language detection).
 * Native model handles are reference-counted so concurrent live capture and background
 * voice-note transcription never free a model while another session is using it.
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

    private var currentModel: NativeLease? = null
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

    private fun codeFor(bcp47: String): String =
        if (bcp47.replace('_', '-').lowercase(java.util.Locale.ROOT).startsWith("hi")) "hi" else "en"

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
        var toFreeNow = 0L
        synchronized(poolLock) {
            check(!closed) { "TinyASR engine has been closed." }
            val cur = currentModel
            if (cur != null && cur.lang == lang) {
                cur.refs++
                return cur
            }
            if (cur != null) {
                cur.retired = true
                currentModel = null
                if (cur.refs == 0) toFreeNow = cur.handle
            }
        }
        if (toFreeNow != 0L) TinyAsrNative.nativeFree(toFreeNow)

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
                val existing = currentModel
                if (existing != null && existing.lang == lang) {
                    // Another thread finished loading the same language first: reuse it and drop ours.
                    displaced = handle
                    existing.refs++
                    existing
                } else {
                    if (existing != null) {
                        existing.retired = true
                        if (existing.refs == 0) displaced = existing.handle
                    }
                    NativeLease(lang, handle).also {
                        it.refs = 1
                        currentModel = it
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
                if (currentModel === lease) currentModel = null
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

    /** Auto-detects "en" vs "hi" for a recorded clip using TinyLID + Silero VAD. */
    private fun detectLanguage(pcm: FloatArray, fallback: String): String {
        if (pcm.isEmpty()) return codeFor(fallback)
        val lease = runCatching { acquireLid() }.getOrNull() ?: return codeFor(fallback)
        return try {
            val n = minOf(pcm.size, SAMPLE_RATE * 60)
            val raw = TinyAsrNative.nativeLidDetect(lease.handle, pcm, n, "en,hi")
            val detected = raw?.toString(Charsets.UTF_8)?.trim()
            if (detected == "en" || detected == "hi") detected else codeFor(fallback)
        } catch (_: Exception) {
            codeFor(fallback)
        } finally {
            releaseLid(lease)
        }
    }

    /**
     * Starts a live streaming recognition session. Call [feed] with 16 kHz mono PCM buffers as
     * they arrive from the microphone, then [finishLive] when done (or [cancelLive] to discard).
     */
    fun startLive(
        language: String,
        onCommit: (String) -> Unit,
        onReplace: (String) -> Unit,
        onPartial: (String) -> Unit,
        onFailed: (String) -> Unit,
    ) {
        cancelLive()
        val lang = codeFor(language)
        val queue = LinkedBlockingQueue<FloatArray>().also { liveQueue = it }
        val done = CompletableDeferred<Unit>().also { liveDone = it }
        val lowCpu = Runtime.getRuntime().availableProcessors() <= 6
        liveRunning = true
        liveThread = Thread {
            var lease: NativeLease? = null
            var session = 0L
            try {
                lease = acquireModel(lang)
                session = TinyAsrNative.nativeSessionNew(lease.handle, lang, 4, lowCpu)
                while (true) {
                    val chunk = try { queue.take() } catch (_: InterruptedException) { break }
                    if (chunk.isEmpty()) break
                    val raw = TinyAsrNative.nativeSessionPush(session, chunk, chunk.size)
                    if (raw != null) dispatchEvents(raw.toString(Charsets.UTF_8), onCommit, onReplace, onPartial)
                }
                if (liveRunning) {
                    val tail = TinyAsrNative.nativeSessionFinish(session)
                    if (tail != null) dispatchEvents(tail.toString(Charsets.UTF_8), onCommit, onReplace, onPartial)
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
     * Full-context offline transcription of a recorded 16 kHz mono float buffer.
     * Automatically detects English vs Hindi via TinyLID unless [autoDetect] is false.
     */
    suspend fun transcribe(
        pcm: FloatArray,
        language: String = SpeechLanguages.ENGLISH,
        autoDetect: Boolean = true,
        progress: (Float) -> Unit = {},
    ): String = fileLock.withLock {
        withContext(dispatcher) {
            val lang = if (autoDetect) detectLanguage(pcm, language) else codeFor(language)
            val lease = acquireModel(lang)
            var file = 0L
            try {
                file = TinyAsrNative.nativeFileNew(lease.handle, lang, 4)
                val sb = StringBuilder()
                val step = SAMPLE_RATE * 10
                var offset = 0
                while (offset < pcm.size) {
                    val n = minOf(step, pcm.size - offset)
                    TinyAsrNative.nativeFilePush(file, pcm, offset, n)
                    offset += n
                    drainFile(file, sb)
                    val p = TinyAsrNative.nativeFileProgress(file)
                    if (p >= 0f) progress((p * offset / pcm.size.coerceAtLeast(1)).coerceIn(0f, 0.99f))
                }
                TinyAsrNative.nativeFileFinish(file)
                drainFile(file, sb)
                progress(1f)
                sb.toString().trim()
            } finally {
                if (file != 0L) TinyAsrNative.nativeFileFree(file)
                releaseModel(lease)
            }
        }
    }

    private fun drainFile(file: Long, out: StringBuilder) {
        while (true) {
            val raw = TinyAsrNative.nativeFileNext(file) ?: break
            val words = runCatching { JSONArray(raw.toString(Charsets.UTF_8)) }.getOrNull() ?: continue
            appendWords(out, words)
        }
    }

    private fun dispatchEvents(
        json: String,
        onCommit: (String) -> Unit,
        onReplace: (String) -> Unit,
        onPartial: (String) -> Unit,
    ) {
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return
        for (i in 0 until arr.length()) {
            val ev = arr.optJSONObject(i) ?: continue
            when (ev.optString("type")) {
                "commit" -> {
                    val text = formatWords(ev.optJSONArray("words"))
                    if (text.isNotEmpty()) onCommit(text)
                }
                "replace" -> {
                    val text = formatWords(ev.optJSONArray("words"))
                    if (text.isNotEmpty()) onReplace(text)
                }
                "partial" -> {
                    val sb = StringBuilder()
                    ev.optJSONArray("open")?.let { appendWords(sb, it) }
                    ev.optJSONArray("tail")?.let { appendWords(sb, it) }
                    onPartial(sb.toString())
                }
            }
        }
    }

    fun close() {
        closed = true
        cancelLive()
        var freeAsr = 0L
        var freeLid = 0L
        synchronized(poolLock) {
            currentModel?.let {
                it.retired = true
                if (it.refs <= 0) { freeAsr = it.handle; currentModel = null }
            }
            lidModel?.let {
                it.retired = true
                if (it.refs <= 0) { freeLid = it.handle; lidModel = null }
            }
        }
        worker.execute {
            if (freeAsr != 0L) TinyAsrNative.nativeFree(freeAsr)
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
 * Which language to dictate in. Pure logic, unit-tested.
 */
object SpeechLanguages {
    const val ENGLISH = "en-IN"
    val BUNDLED = listOf("en-IN", "hi-IN")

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
