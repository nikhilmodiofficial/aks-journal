package app.aks.journal

import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.tukaani.xz.XZInputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue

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
 * Dual-Stream Acoustic-Gated Hinglish Fusion.
 *
 * Combines three independent signals with zero extra models:
 * 1. Acoustic TinyLID probability P(en|audio) vs P(hi|audio) per turn/span — catches Devanagari
 *    transliterations of pure English and prevents English phonetic hallucinations on Hindi.
 * 2. Coverage-based silent-drop rescue when LID is uncertain.
 * 3. Sub-turn millisecond timestamp gap splicing — whenever the winning model silently drops a
 *    >= 0.9 s clause mid-sentence, words from the sibling model falling cleanly inside that gap
 *    are spliced in chronologically.
 *
 * Pure logic, unit-tested.
 */
object HinglishMerger {
    private data class Span(val start: Float, val end: Float, val words: List<TimedWord>)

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

    /**
     * Splices non-overlapping clauses from [secondary] into any >= [minGapSec] silence/drop gap
     * inside [primary] (including leading and trailing margins).
     */
    fun spliceGaps(primary: List<TimedWord>, secondary: List<TimedWord>, minGapSec: Float = 0.9f): List<TimedWord> {
        val p = primary.filter { it.text.isNotBlank() }
        val s = secondary.filter { it.text.isNotBlank() }
        if (p.isEmpty()) return s
        if (s.isEmpty()) return p

        val tol = 0.15f
        val out = ArrayList<TimedWord>(p.size + s.size)

        // Leading margin: secondary words finishing before primary starts.
        val firstStart = p.first().start
        val leading = s.filter { it.end <= firstStart + tol }
        if (leading.size >= 2 && (firstStart - leading.first().start) >= minGapSec) {
            out.addAll(leading)
        }

        for (i in p.indices) {
            out.add(p[i])
            if (i + 1 < p.size) {
                val gapStart = p[i].end
                val gapEnd = p[i + 1].start
                if (gapEnd - gapStart >= minGapSec) {
                    val inside = s.filter { it.start >= gapStart - tol && it.end <= gapEnd + tol }
                    if (inside.size >= 2) out.addAll(inside)
                }
            }
        }

        // Trailing margin: secondary words starting after primary ends.
        val lastEnd = p.last().end
        val trailing = s.filter { it.start >= lastEnd - tol }
        if (trailing.size >= 2 && (trailing.last().end - lastEnd) >= minGapSec) {
            out.addAll(trailing)
        }
        return out
    }

    /**
     * Bayesian turn arbitrator choosing between [hiWords] and [enWords] using acoustic TinyLID
     * ([lidLang], [lidProb]) plus silent-drop coverage and sub-turn timestamp gap splicing.
     */
    fun arbitrateTurn(
        hiWords: List<TimedWord>,
        enWords: List<TimedWord>,
        lidLang: String?,
        lidProb: Float,
    ): List<TimedWord> {
        val hi = hiWords.filter { it.text.isNotBlank() }
        val en = enWords.filter { it.text.isNotBlank() }
        if (hi.isEmpty()) return en
        if (en.isEmpty()) return hi

        return when {
            lidLang == "en" && lidProb >= 0.62f -> spliceGaps(en, hi)
            lidLang == "hi" && lidProb >= 0.55f -> spliceGaps(hi, en)
            en.size >= 3 && hi.size * 100 < en.size * 40 -> en
            hi.size >= 3 && en.size * 100 < hi.size * 40 -> hi
            else -> spliceGaps(hi, en)
        }
    }

    /**
     * Merges full-recording Hindi and English passes by pause-separated spans, invoking
     * [detectSpanLang] only on overlapping spans where both models emitted words.
     */
    fun merge(
        hiWords: List<TimedWord>,
        enWords: List<TimedWord>,
        detectSpanLang: ((Float, Float) -> Pair<String, Float>?)? = null,
    ): String {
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
                val enChunk = matchingEnIdx.flatMap { enSpans[it].words }
                matchingEnIdx.forEach { usedEn[it] = true }
                val spanStart = minOf(h.start, enChunk.first().start)
                val spanEnd = maxOf(h.end, enChunk.last().end)
                val lid = detectSpanLang?.invoke(spanStart, spanEnd)
                val mergedWords = arbitrateTurn(h.words, enChunk, lid?.first, lid?.second ?: 0f)
                if (mergedWords.isNotEmpty()) {
                    chosen.add(Span(mergedWords.first().start, mergedWords.last().end, mergedWords))
                }
            }
        }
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
 * - Live Dual-Stream Acoustic-Gated Hinglish Fusion (parallel Hindi + English streaming,
 *   turn-level acoustic TinyLID arbitration, sub-turn millisecond gap splicing, and curated +
 *   personal journal context biasing)
 * - Streaming multi-hour Voice-Note-to-Text (constant RAM via MediaCodec streaming + per-span
 *   windowed TinyLID verification + HinglishMerger)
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

    // Keep up to two loaded ASR models (hi + en = ~85 MB total) so dual-stream Hinglish needs zero reload.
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
            assetExists(EN_ASSET) &&
            assetExists(HI_ASSET) &&
            assetExists(VAD_ASSET) &&
            assetExists(PARA_ASSET) &&
            assetExists(LID_ASSET)
    }

    private fun assetExists(asset: String): Boolean =
        runCatching { context.assets.openFd(asset).use { it.length > 0L } }.getOrDefault(false)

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

    private fun mergeHinglishContext(userWords: String?): String =
        if (userWords.isNullOrBlank()) BASE_HINGLISH_CONTEXT else "$userWords, $BASE_HINGLISH_CONTEXT"

    private fun extractIfNeeded(assetPath: String, outName: String): File = synchronized(extractLock) {
        val dir = File(context.noBackupFilesDir, "tinyasr").apply { mkdirs() }
        val out = File(dir, outName)
        val stamp = File(dir, "$outName.ok")
        if (out.isFile && stamp.isFile && stamp.readText() == MODEL_TAG) return out
        val tmp = File(dir, "$outName.tmp")
        context.assets.open(assetPath).use { raw ->
            XZInputStream(raw).use { xz ->
                tmp.outputStream().buffered().use { dst -> xz.copyTo(dst) }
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

    /** Returns Pair("en"|"hi", probability) via acoustic TinyLID + Silero VAD, or null on silence. */
    private fun detectLanguageWithProb(pcm: FloatArray): Pair<String, Float>? {
        if (pcm.size < SAMPLE_RATE / 2) return null
        val lease = runCatching { acquireLid() }.getOrNull() ?: return null
        return try {
            val n = minOf(pcm.size, SAMPLE_RATE * 30)
            val raw = TinyAsrNative.nativeLidDetect(lease.handle, pcm, n, "en,hi") ?: return null
            val parts = raw.toString(Charsets.UTF_8).trim().split(':')
            if (parts.size != 2) return null
            val lang = parts[0]
            val prob = parts[1].toFloatOrNull() ?: return null
            if (lang == "en" || lang == "hi") lang to prob else null
        } catch (_: Exception) {
            null
        } finally {
            releaseLid(lease)
        }
    }

    /**
     * Pre-extracts and warms the active speech model(s) in the background so the first tap on
     * Speak-to-Text starts immediately without an unzip stall.
     */
    suspend fun prewarm(language: String) {
        if (!installed || closed) return
        val hinglish = isHinglish(language)
        val primary = codeFor(language)
        withContext(dispatcher) {
            runCatching {
                val lease = acquireModel(primary)
                releaseModel(lease)
            }
            if (hinglish) {
                runCatching {
                    val enLease = acquireModel("en")
                    releaseModel(enLease)
                }
                runCatching {
                    val lidLease = acquireLid()
                    releaseLid(lidLease)
                }
            }
        }
    }

    /**
     * Starts a live streaming recognition session.
     * - In Hinglish mode: runs parallel Hindi + English sessions on the same PCM stream, arbitrates
     *   every turn with acoustic TinyLID (~15 ms), and splices any dropped mid-sentence clauses by
     *   word timestamps.
     * - In English / Hindi mode: runs a single streaming session with TinyPar paragraphing.
     */
    fun startLive(
        language: String,
        contextWords: String? = null,
        romanizeHinglish: Boolean = false,
        onStatus: (String, Boolean) -> Unit = { _, _ -> },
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
        val needsWarmup = synchronized(poolLock) {
            if (hinglish) !models.containsKey("hi") || !models.containsKey("en") else !models.containsKey(lang)
        }
        if (needsWarmup) onStatus("Warming up offline speech engine…", true)
        liveRunning = true
        liveThread = Thread {
            if (hinglish) {
                runDualLiveLoop(queue, done, lowCpu, contextWords, romanizeHinglish, onStatus, onCommit, onPartial, onFailed)
            } else {
                runSingleLiveLoop(lang, queue, done, lowCpu, contextWords, onStatus, onCommit, onReplace, onPartial, onFailed)
            }
        }.apply { name = "aks-tinyasr-live"; start() }
    }

    private fun runSingleLiveLoop(
        lang: String,
        queue: LinkedBlockingQueue<FloatArray>,
        done: CompletableDeferred<Unit>,
        lowCpu: Boolean,
        contextWords: String?,
        onStatus: (String, Boolean) -> Unit,
        onCommit: (String) -> Unit,
        onReplace: (String) -> Unit,
        onPartial: (String) -> Unit,
        onFailed: (String) -> Unit,
    ) {
        var lease: NativeLease? = null
        var session = 0L
        try {
            lease = acquireModel(lang)
            session = TinyAsrNative.nativeSessionNew(lease.handle, lang, 4, lowCpu)
            val ctx = if (lang == "hi") mergeHinglishContext(contextWords) else contextWords
            if (!ctx.isNullOrBlank()) TinyAsrNative.nativeSessionSetContext(session, ctx, 1.2f)
            onStatus("", false)
            while (true) {
                val chunk = try { queue.take() } catch (_: InterruptedException) { break }
                if (chunk.isEmpty()) break
                val raw = TinyAsrNative.nativeSessionPush(session, chunk, chunk.size)
                if (raw != null) dispatchSingleEvents(raw.toString(Charsets.UTF_8), onCommit, onReplace, onPartial)
            }
            if (liveRunning) {
                val tail = TinyAsrNative.nativeSessionFinish(session)
                if (tail != null) dispatchSingleEvents(tail.toString(Charsets.UTF_8), onCommit, onReplace, onPartial)
            }
        } catch (e: Exception) {
            if (liveRunning) onFailed(e.message ?: "TinyASR stopped unexpectedly.")
        } finally {
            if (session != 0L) TinyAsrNative.nativeSessionFree(session)
            lease?.let(::releaseModel)
            liveRunning = false
            done.complete(Unit)
        }
    }

    private fun runDualLiveLoop(
        queue: LinkedBlockingQueue<FloatArray>,
        done: CompletableDeferred<Unit>,
        lowCpu: Boolean,
        contextWords: String?,
        romanizeHinglish: Boolean,
        onStatus: (String, Boolean) -> Unit,
        onCommit: (String) -> Unit,
        onPartial: (String) -> Unit,
        onFailed: (String) -> Unit,
    ) {
        var hiLease: NativeLease? = null
        var enLease: NativeLease? = null
        var hiSession = 0L
        var enSession = 0L
        try {
            hiLease = acquireModel("hi")
            enLease = acquireModel("en")
            hiSession = TinyAsrNative.nativeSessionNew(hiLease.handle, "hi", 4, lowCpu)
            enSession = TinyAsrNative.nativeSessionNew(enLease.handle, "en", 2, true)
            TinyAsrNative.nativeSessionSetContext(hiSession, mergeHinglishContext(contextWords), 1.2f)
            if (!contextWords.isNullOrBlank()) TinyAsrNative.nativeSessionSetContext(enSession, contextWords, 1.2f)
            onStatus("", false)

            val turnCap = SAMPLE_RATE * 15
            val turnBuf = FloatArray(turnCap)
            var turnLen = 0

            val pendingHi = ArrayList<TimedWord>()
            val pendingEn = ArrayList<TimedWord>()
            var hiPartial = ""
            var enPartial = ""
            var hiPartialWords: List<TimedWord> = emptyList()
            var enPartialWords: List<TimedWord> = emptyList()
            var waitSamples = 0
            val maxWaitSamples = SAMPLE_RATE * 6 / 10 // 600 ms window for sibling EOU alignment
            var liveTurnLang: String? = null
            var lastLidSamples = 0
            val lidStepSamples = SAMPLE_RATE * 12 / 10 // Re-check open turn language every ~1.2 s

            fun formatOut(s: String): String = if (romanizeHinglish) HinglishScript.toRoman(s) else s

            fun emitPartial() {
                val chosen = when {
                    liveTurnLang == "en" && enPartial.isNotBlank() -> enPartial
                    hiPartial.isNotBlank() -> hiPartial
                    else -> enPartial
                }
                onPartial(formatOut(chosen))
            }

            fun reconcileTurn(finalFlush: Boolean) {
                val hiCand = if (pendingHi.isNotEmpty()) pendingHi.toList() else if (finalFlush) hiPartialWords else emptyList()
                val enCand = if (pendingEn.isNotEmpty()) pendingEn.toList() else if (finalFlush) enPartialWords else emptyList()
                if (hiCand.isEmpty() && enCand.isEmpty()) {
                    waitSamples = 0
                    return
                }
                val lid = if (turnLen >= SAMPLE_RATE / 2) detectLanguageWithProb(turnBuf.copyOf(turnLen)) else null
                val chosen = HinglishMerger.arbitrateTurn(hiCand, enCand, lid?.first, lid?.second ?: 0f)
                val text = formatOut(HinglishMerger.format(chosen))
                if (text.isNotEmpty()) onCommit(text)
                pendingHi.clear()
                pendingEn.clear()
                hiPartial = ""; enPartial = ""
                hiPartialWords = emptyList(); enPartialWords = emptyList()
                turnLen = 0; waitSamples = 0; liveTurnLang = null; lastLidSamples = 0
                onPartial("")
            }

            while (true) {
                val chunk = try { queue.take() } catch (_: InterruptedException) { break }
                if (chunk.isEmpty()) break

                if (turnLen + chunk.size <= turnCap) {
                    System.arraycopy(chunk, 0, turnBuf, turnLen, chunk.size)
                    turnLen += chunk.size
                } else if (chunk.size < turnCap) {
                    val keep = turnCap - chunk.size
                    System.arraycopy(turnBuf, turnLen - keep, turnBuf, 0, keep)
                    System.arraycopy(chunk, 0, turnBuf, keep, chunk.size)
                    turnLen = turnCap
                }

                if (turnLen >= lidStepSamples && (turnLen - lastLidSamples) >= lidStepSamples) {
                    lastLidSamples = turnLen
                    val liveLid = detectLanguageWithProb(turnBuf.copyOf(turnLen))
                    if (liveLid != null) {
                        when {
                            liveLid.first == "en" && liveLid.second >= 0.62f -> liveTurnLang = "en"
                            liveLid.first == "hi" && liveLid.second >= 0.55f -> liveTurnLang = "hi"
                        }
                    }
                }

                val hiRaw = TinyAsrNative.nativeSessionPush(hiSession, chunk, chunk.size)
                if (hiRaw != null) {
                    collectLiveEvents(hiRaw.toString(Charsets.UTF_8), pendingHi) { text, words ->
                        hiPartial = text; hiPartialWords = words
                    }
                }
                val enRaw = TinyAsrNative.nativeSessionPush(enSession, chunk, chunk.size)
                if (enRaw != null) {
                    collectLiveEvents(enRaw.toString(Charsets.UTF_8), pendingEn) { text, words ->
                        enPartial = text; enPartialWords = words
                    }
                }

                if (pendingHi.isNotEmpty() && pendingEn.isNotEmpty()) {
                    reconcileTurn(finalFlush = false)
                } else if (pendingHi.isNotEmpty() || pendingEn.isNotEmpty()) {
                    waitSamples += chunk.size
                    if (waitSamples >= maxWaitSamples) {
                        reconcileTurn(finalFlush = false)
                    } else {
                        emitPartial()
                    }
                } else {
                    emitPartial()
                }
            }

            if (liveRunning) {
                TinyAsrNative.nativeSessionFinish(hiSession)?.let {
                    collectLiveEvents(it.toString(Charsets.UTF_8), pendingHi) { text, words ->
                        hiPartial = text; hiPartialWords = words
                    }
                }
                TinyAsrNative.nativeSessionFinish(enSession)?.let {
                    collectLiveEvents(it.toString(Charsets.UTF_8), pendingEn) { text, words ->
                        enPartial = text; enPartialWords = words
                    }
                }
                reconcileTurn(finalFlush = true)
            }
        } catch (e: Exception) {
            if (liveRunning) onFailed(e.message ?: "TinyASR stopped unexpectedly.")
        } finally {
            if (hiSession != 0L) TinyAsrNative.nativeSessionFree(hiSession)
            if (enSession != 0L) TinyAsrNative.nativeSessionFree(enSession)
            hiLease?.let(::releaseModel)
            enLease?.let(::releaseModel)
            liveRunning = false
            done.complete(Unit)
        }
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
     * - In Hinglish mode: runs streaming Hindi + English passes, then merges spans using windowed
     *   per-span acoustic TinyLID verification and sub-turn timestamp gap splicing.
     * - In English/Hindi mode: runs a single streaming pass in the selected language.
     */
    suspend fun transcribeFile(
        audioFile: File,
        language: String = SpeechLanguages.HINGLISH,
        contextWords: String? = null,
        romanizeHinglish: Boolean = false,
        progress: (Float) -> Unit = {},
    ): String = fileLock.withLock {
        withContext(dispatcher) {
            val activeJob = coroutineContext[kotlinx.coroutines.Job]
            val checkActive = { if (activeJob?.isActive == false) throw kotlinx.coroutines.CancellationException() }
            if (isHinglish(language)) {
                val hiWords = runStreamingPass(audioFile, "hi", mergeHinglishContext(contextWords), checkActive) { p -> progress(p * 0.45f) }
                checkActive()
                val enWords = runStreamingPass(audioFile, "en", contextWords, checkActive) { p -> progress(0.45f + p * 0.45f) }
                checkActive()
                val merged = HinglishMerger.merge(hiWords, enWords) { startSec, endSec ->
                    checkActive()
                    val slice = runCatching { AudioCodec.decodeWindow(audioFile, startSec, endSec) }.getOrNull()
                    if (slice != null && slice.size >= SAMPLE_RATE / 2) detectLanguageWithProb(slice) else null
                }
                progress(1f)
                if (romanizeHinglish) HinglishScript.toRoman(merged) else merged
            } else {
                val lang = codeFor(language)
                val ctx = if (lang == "hi") mergeHinglishContext(contextWords) else contextWords
                val words = runStreamingPass(audioFile, lang, ctx, checkActive, progress)
                progress(1f)
                HinglishMerger.format(words)
            }
        }
    }

    private fun runStreamingPass(
        audioFile: File,
        lang: String,
        contextWords: String?,
        checkActive: () -> Unit,
        progress: (Float) -> Unit,
    ): List<TimedWord> {
        val lease = acquireModel(lang)
        var file = 0L
        val out = ArrayList<TimedWord>()
        try {
            file = TinyAsrNative.nativeFileNew(lease.handle, lang, 4)
            if (!contextWords.isNullOrBlank()) TinyAsrNative.nativeFileSetContext(file, contextWords, 1.2f)
            var chunksSeen = 0
            AudioCodec.decodeToPcmStream(audioFile) { chunk, n, _ ->
                checkActive()
                TinyAsrNative.nativeFilePush(file, chunk, 0, n)
                drainFileWords(file, out)
                chunksSeen++
                val p = TinyAsrNative.nativeFileProgress(file)
                if (p >= 0f) progress((p * 0.9f).coerceIn(0f, 0.9f))
                else progress((chunksSeen / (chunksSeen + 4f)).coerceIn(0f, 0.85f))
            }
            checkActive()
            TinyAsrNative.nativeFileFinish(file)
            drainFileWords(file, out)
            return out
        } finally {
            if (file != 0L) TinyAsrNative.nativeFileFree(file)
            releaseModel(lease)
        }
    }

    private fun drainFileWords(file: Long, out: MutableList<TimedWord>) {
        while (true) {
            val raw = TinyAsrNative.nativeFileNext(file) ?: break
            val arr = runCatching { JSONArray(raw.toString(Charsets.UTF_8)) }.getOrNull() ?: continue
            parseTimedWords(arr, out)
        }
    }

    private fun parseTimedWords(arr: JSONArray?, out: MutableList<TimedWord>) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val w = arr.optJSONObject(i) ?: continue
            val text = w.optString("text")
            if (text.isEmpty()) continue
            out.add(TimedWord(text, w.optDouble("start", 0.0).toFloat(), w.optDouble("end", 0.0).toFloat(), w.optBoolean("join", false)))
        }
    }

    private fun collectLiveEvents(
        json: String,
        committedOut: MutableList<TimedWord>,
        onPartialUpdate: (String, List<TimedWord>) -> Unit,
    ) {
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return
        for (i in 0 until arr.length()) {
            val ev = arr.optJSONObject(i) ?: continue
            when (ev.optString("type")) {
                "commit" -> parseTimedWords(ev.optJSONArray("words"), committedOut)
                "partial" -> {
                    val words = ArrayList<TimedWord>()
                    parseTimedWords(ev.optJSONArray("open"), words)
                    parseTimedWords(ev.optJSONArray("tail"), words)
                    onPartialUpdate(HinglishMerger.format(words), words)
                }
            }
        }
    }

    private fun dispatchSingleEvents(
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
        const val MODEL_TAG = "tinyasr-c2e03f26-xz6"
        const val EN_ASSET = "tinyasr/en-ru-uk.tzf.tpack"
        const val HI_ASSET = "tinyasr/hi-mr-ur.tzf.tpack"
        const val VAD_ASSET = "tinyasr/silero_vad.onnx.tpack"
        const val PARA_ASSET = "tinyasr/tinypar.tpar.tpack"
        const val LID_ASSET = "tinyasr/tinylid.bin.tpack"

        private const val BASE_HINGLISH_CONTEXT =
            "meeting, office, project, deadline, client, call, message, email, weekend, family, " +
                "gym, workout, doctor, medicine, traffic, flight, budget, plan, focus, stress, " +
                "habit, morning, evening, laptop, phone, team, manager, startup, launch, review, " +
                "update, feedback, deploy, release, salary, rent, travel, dinner, lunch, coffee, " +
                "movie, friend, birthday, health, sleep, energy, goal, journal, idea, problem, " +
                "solution, decision, progress, routine, schedule"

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
