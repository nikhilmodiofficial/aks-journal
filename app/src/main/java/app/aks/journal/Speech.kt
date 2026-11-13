package app.aks.journal

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import androidx.annotation.RequiresApi
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Base64
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

/**
 * The phone's own on-device recogniser, fed from AKS's recording instead of the microphone.
 *
 * Android's recogniser is built for short commands and stops at a pause. Since Android 13 an app
 * can pass its own audio through a pipe (EXTRA_AUDIO_SOURCE) and ask for a segmented session, in
 * which "the recognition session will end when and only when the audio is closed". AKS therefore
 * keeps the microphone itself (so every word is recorded no matter what the recogniser does) and
 * streams a copy to the recogniser. If a recogniser ends early anyway, a new session is started on
 * the same stream; if it fails, [onFailed] tells the caller, and the recording is still complete.
 * It never uses a cloud recogniser.
 */
class PhoneTranscriber(private val context: Context) {
    val available: Boolean get() = Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    var language = "en-IN"
    var onPartial: (String) -> Unit = {}
    var onSegment: (String) -> Unit = {}
    /**
     * The recogniser gave up for good. [why] is in words the person can act on; [languageMissing]
     * is true when only the chosen language was the problem, so dictation can carry on in English.
     */
    var onFailed: (why: String, languageMissing: Boolean) -> Unit = { _, _ -> }

    /**
     * Languages this phone can recognise fully offline right now, or null when Android can't tell
     * (before Android 13, or the recogniser didn't answer). Asks Android only; nothing is downloaded.
     */
    suspend fun installedLanguages(): List<String>? {
        if (Build.VERSION.SDK_INT < 33 || !available) return null
        return withContext(Dispatchers.Main) { kotlinx.coroutines.withTimeoutOrNull(3_000) { askInstalled() } }
    }

    @RequiresApi(33)
    private suspend fun askInstalled(): List<String>? = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        val probe = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull()
        if (probe == null) { cont.resumeWith(Result.success(null)); return@suspendCancellableCoroutine }
        fun done(v: List<String>?) { runCatching { probe.destroy() }; if (cont.isActive) cont.resumeWith(Result.success(v)) }
        cont.invokeOnCancellation { main.post { runCatching { probe.destroy() } } }
        runCatching {
            probe.checkRecognitionSupport(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), context.mainExecutor, object : RecognitionSupportCallback {
                override fun onSupportResult(support: RecognitionSupport) = done(support.installedOnDeviceLanguages.toList())
                override fun onError(error: Int) = done(null)
            })
        }.onFailure { done(null) }
    }

    private val main = Handler(Looper.getMainLooper())
    private val queue = java.util.concurrent.LinkedBlockingQueue<ByteArray>()
    @Volatile private var sink: java.io.OutputStream? = null
    @Volatile private var running = false
    private var recognizer: SpeechRecognizer? = null
    private var readSide: android.os.ParcelFileDescriptor? = null
    private var writer: Thread? = null
    private var restarts = 0
    private var hiccups = 0
    private var ended = CompletableDeferred<Unit>()

    /** Call on the main thread. */
    fun start() {
        running = true; restarts = 0; hiccups = 0; ended = CompletableDeferred(); queue.clear()
        writer = Thread {
            while (true) {
                val b = try { queue.take() } catch (_: InterruptedException) { break }
                if (b.isEmpty()) break
                runCatching { sink?.write(b) } // a closed pipe just drops audio; the recording keeps it
            }
            runCatching { sink?.close() }
        }.apply { name = "aks-recogniser-feed"; start() }
        session()
    }

    /** Called from the recording thread with every buffer; never blocks it. */
    fun feed(pcm: ShortArray, n: Int) {
        if (!running) return
        val b = ByteArray(n * 2)
        for (i in 0 until n) { val v = pcm[i].toInt(); b[2 * i] = v.toByte(); b[2 * i + 1] = (v shr 8).toByte() }
        queue.offer(b)
    }

    /** Closes the audio so the recogniser can deliver its last words, waiting at most [timeoutMs]. */
    suspend fun finish(timeoutMs: Long = 4_000) {
        if (!running) return
        running = false
        queue.offer(ByteArray(0))
        kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { ended.await() }
        withContext(Dispatchers.Main) { teardown() }
    }

    fun cancel() { running = false; queue.offer(ByteArray(0)); main.post { teardown() }; ended.complete(Unit) }

    private fun teardown() {
        recognizer?.runCatching { cancel(); destroy() }; recognizer = null
        runCatching { readSide?.close() }; readSide = null
    }

    private fun session() {
        teardown()
        val (read, write) = android.os.ParcelFileDescriptor.createPipe()
        runCatching { sink?.close() }
        sink = android.os.ParcelFileDescriptor.AutoCloseOutputStream(write)
        readSide = read
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onSegmentResults(segmentResults: Bundle) { hiccups = 0; first(segmentResults)?.let(onSegment) }
                override fun onEndOfSegmentedSession() { if (running) again() else ended.complete(Unit) }
                // Recognisers without segmented sessions answer once and stop: keep the text, start again.
                override fun onResults(results: Bundle?) { results?.let(::first)?.let(onSegment); if (running) again() else ended.complete(Unit) }
                override fun onPartialResults(partial: Bundle?) { hiccups = 0; partial?.let(::first)?.let(onPartial) }
                override fun onError(error: Int) {
                    when {
                        !running -> ended.complete(Unit)
                        error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> again()
                        // Busy, client or service hiccups are often momentary: retry a few times before giving up.
                        error in TRANSIENT && ++hiccups <= 3 -> main.postDelayed({ if (running) session() }, 300L * hiccups)
                        else -> { running = false; queue.offer(ByteArray(0)); ended.complete(Unit); teardown(); onFailed(reason(error), error == 12 || error == 13) }
                    }
                }
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, SAMPLE_RATE)
                putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            })
        }
    }

    private fun reason(error: Int) = when (error) {
        12, 13 -> "this phone has no offline speech pack for ${languageName()}. Add it in Android Settings › System › Languages › On-device speech recognition, or pick another language in AKS Settings › Speech"
        9 -> "the microphone permission was refused to the phone's recogniser"
        1, 2 -> "the phone's recogniser wanted the internet for ${languageName()}, and AKS only allows on-device speech"
        3 -> "the recogniser couldn't read the audio"
        else -> "the phone's recogniser stopped (code $error)"
    }

    private fun languageName() = java.util.Locale.forLanguageTag(language).getDisplayName(java.util.Locale.ENGLISH)

    private fun again() {
        if (!running) return
        if (++restarts > 200) { running = false; onFailed("it ran for a very long time", false); return }
        main.post { if (running) session() }
    }

    private companion object {
        /** ERROR_SERVER, ERROR_CLIENT, ERROR_RECOGNIZER_BUSY, ERROR_TOO_MANY_REQUESTS, ERROR_SERVER_DISCONNECTED. */
        val TRANSIENT = setOf(4, 5, 8, 10, 11)
    }

    private fun first(b: Bundle) = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf(String::isNotEmpty)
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
 * Shruti (Apache-2.0, Hindi + English + Hinglish) running as WebAssembly inside an invisible,
 * locked-down WebView. There is no JavaScript bridge into the app: the page can only exchange
 * strings over an origin-restricted message channel, it cannot navigate, and every request
 * other than the bundled engine files and the bundled model is refused.
 *
 * The model ships inside the APK (verified by checksum when the app is built), so AKS never
 * downloads anything and needs no internet permission.
 */
class ShrutiEngine(private val context: Context) {
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private val lock = Mutex()
    private var webView: WebView? = null
    private var reply: JavaScriptReplyProxy? = null
    private var hello = CompletableDeferred<Unit>()
    private var loaded = false

    /** Built in. False only if the APK was built without the model, which the build does not allow. */
    val installed: Boolean by lazy { runCatching { context.assets.openFd(MODEL_ASSET).use { it.length == MODEL_BYTES } }.getOrDefault(false) }

    /** The earlier version downloaded the model into app storage; that copy is no longer needed. */
    fun removeOldDownload() { runCatching { File(File(context.filesDir, "models"), "shruti.cact").delete(); File(context.filesDir, "models").delete() } }

    /** Called by the activity; the page needs a window to run its worker. */
    @SuppressLint("SetJavaScriptEnabled")
    fun attach(view: WebView) {
        failPending(); reply = null; loaded = false; hello = CompletableDeferred()
        val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context)).build()
        view.settings.apply {
            javaScriptEnabled = true; allowFileAccess = false; allowContentAccess = false; domStorageEnabled = false
            safeBrowsingEnabled = false // Every request is already intercepted; Safe Browsing would contact Google.
            javaScriptCanOpenWindowsAutomatically = false; setSupportMultipleWindows(false)
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse {
                val u = r.url
                val ours = r.method == "GET" && u.scheme == "https" && u.host == HOST
                if (ours && u.path == "/model/shruti.cact")
                    return runCatching { WebResourceResponse("application/octet-stream", null, context.assets.open(MODEL_ASSET)) }.getOrNull()
                        ?: WebResourceResponse("text/plain", "utf-8", 404, "Missing", emptyMap(), ByteArray(0).inputStream())
                if (ours) loader.shouldInterceptRequest(u)?.let { return it }
                return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArray(0).inputStream())
            }
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(view, "aksEngine", setOf("https://$HOST")) { _, message, _, isMainFrame, proxy ->
                if (!isMainFrame) return@addWebMessageListener
                val m = runCatching { JSONObject(message.data ?: "") }.getOrNull() ?: return@addWebMessageListener
                when (m.optString("type")) {
                    "hello" -> { reply = proxy; hello.complete(Unit) }
                    "ready" -> pending.remove("init")?.complete(m)
                    "result" -> pending.remove(m.optString("id"))?.complete(m)
                    "error" -> (pending.remove(m.optString("id").ifEmpty { "init" }) ?: pending.remove("init"))?.complete(m)
                }
            }
        }
        webView = view
        view.loadUrl("https://$HOST/assets/engine/engine.html")
    }

    fun detach() { failPending(); webView?.destroy(); webView = null; reply = null; loaded = false; hello = CompletableDeferred() }

    /** Anything waiting on a page that is going away fails now instead of after a long timeout. */
    private fun failPending() {
        val error = JSONObject().put("type", "error").put("message", "The speech engine restarted. Please try again.")
        pending.keys.toList().forEach { pending.remove(it)?.complete(error) }
        if (!hello.isCompleted) hello.completeExceptionally(IllegalStateException("The speech engine restarted. Please try again."))
    }

    /** Transcribes 16 kHz mono audio in 25-second windows. [progress] gets 0..1. */
    suspend fun transcribe(pcm: FloatArray, progress: (Float) -> Unit = {}): String = lock.withLock {
        check(installed) { "The offline speech engine is missing from this build of AKS." }
        withTimeout(20_000) { hello.await() }
        if (!loaded) {
            val r = request("init", JSONObject().put("type", "init").put("sha256", MODEL_SHA256).put("bytes", MODEL_BYTES), 90_000)
            check(r.optString("type") == "ready") { r.optString("message", "The speech engine could not start.") }
            loaded = true
        }
        val window = SAMPLE_RATE * 25
        val parts = ArrayList<String>()
        var start = 0
        while (start < pcm.size) {
            val end = minOf(pcm.size, start + window)
            val id = "t${System.nanoTime()}"
            val r = request(id, JSONObject().put("type", "transcribe").put("id", id).put("pcm", encode(pcm, start, end)), 180_000)
            check(r.optString("type") == "result") { r.optString("message", "Transcription failed.") }
            r.optString("text").trim().takeIf(String::isNotEmpty)?.let(parts::add)
            start = end
            progress(start / pcm.size.toFloat())
        }
        parts.joinToString(" ")
    }

    private suspend fun request(id: String, body: JSONObject, timeoutMs: Long): JSONObject {
        val done = CompletableDeferred<JSONObject>().also { pending[id] = it }
        withContext(Dispatchers.Main) { reply?.postMessage(body.toString()) ?: error("The speech engine is not ready.") }
        return try { withTimeout(timeoutMs) { done.await() } } finally { pending.remove(id) }
    }

    private fun encode(pcm: FloatArray, from: Int, to: Int): String {
        val buf = ByteBuffer.allocate((to - from) * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in from until to) buf.putShort((pcm[i].coerceIn(-1f, 1f) * 32767).toInt().toShort())
        return Base64.encodeToString(buf.array(), Base64.NO_WRAP)
    }


    companion object {
        const val HOST = "appassets.androidplatform.net"
        // Bundled from udgamlabs/Shruti at commit ebf52e61 and checked against these at build time
        // (app/build.gradle.kts); the worker checks the SHA-256 again before it loads the model.
        const val MODEL_ASSET = "model/shruti.cact"
        const val MODEL_SHA256 = "b189e954aaed4a9fd41acbad3ac05e486381e96325b22a4c695b9ea5153d7065"
        const val MODEL_BYTES = 29_546_527L
        val ORIGIN: Uri = Uri.parse("https://$HOST")
    }
}

/**
 * Which language to dictate in. The person's choice when the phone has it offline; otherwise the
 * best English the phone has, so live typing keeps working instead of falling back to slow chunks.
 * Pure logic, unit-tested.
 */
object SpeechLanguages {
    const val ENGLISH = "en-IN"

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
