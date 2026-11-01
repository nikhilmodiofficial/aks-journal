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
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * The phone's own on-device recogniser, kept listening across pauses. It never falls back
 * to a cloud recogniser: if on-device recognition is missing, [available] is false.
 */
class PhoneDictation(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    /** After one failure we retry with the plainest request (no language switching), which more recognisers accept. */
    private var plain = false
    var onPartial: (String) -> Unit = {}
    var onFinal: (String) -> Unit = {}
    var onError: (String) -> Unit = {}

    val available get() = SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    fun start() {
        if (!available) { onError("This phone has no offline speech recogniser. Aks will use the offline speech pack instead."); return }
        active = true; plain = false
        listen()
    }

    fun stop() { active = false; recognizer?.runCatching { stopListening(); destroy() }; recognizer = null }

    private fun listen() {
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf(String::isNotBlank)?.let(onFinal)
                    if (active) listen()
                }
                override fun onPartialResults(partial: Bundle?) {
                    partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPartial)
                }
                override fun onError(error: Int) {
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> if (active) listen()
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                            fail("The offline Hindi/English pack isn't installed in Android's speech settings. Use the offline speech pack instead.")
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> fail("Aks needs microphone permission.")
                        else -> if (!plain && active) { plain = true; listen() }
                            else fail("Your phone's speech recogniser stopped working.")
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
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                if (Build.VERSION.SDK_INT >= 34 && !plain) {
                    putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
                    putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, arrayListOf("hi-IN", "en-IN"))
                }
            })
        }
    }

    private fun fail(message: String) { stop(); onError(message) }
}

/**
 * Shruti (Apache-2.0, Hindi + English + Hinglish) running as WebAssembly inside an invisible,
 * locked-down WebView. There is no JavaScript bridge into the app: the page can only exchange
 * strings over an origin-restricted message channel, it cannot navigate, and every request
 * other than the bundled engine files and the local model file is refused.
 */
class ShrutiEngine(private val context: Context) {
    val modelFile = File(File(context.filesDir, "models").apply { mkdirs() }, "shruti.cact")
    private val main = Handler(Looper.getMainLooper())
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private val lock = Mutex()
    private var webView: WebView? = null
    private var reply: JavaScriptReplyProxy? = null
    private var hello = CompletableDeferred<Unit>()
    private var loaded = false

    val installed: Boolean get() {
        if (!modelFile.isFile || modelFile.length() != MODEL_BYTES) return false
        val prefs = context.getSharedPreferences("aks-engine", Context.MODE_PRIVATE)
        val stamp = "${modelFile.length()}:${modelFile.lastModified()}"
        if (prefs.getString("verified", "") == stamp) return true
        return (sha256(modelFile) == MODEL_SHA256).also { if (it) prefs.edit().putString("verified", stamp).apply() }
    }

    /** Called by the activity; the page needs a window to run its worker. */
    @SuppressLint("SetJavaScriptEnabled")
    fun attach(view: WebView) {
        failPending(); reply = null; loaded = false; hello = CompletableDeferred()
        val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context)).build()
        view.settings.apply {
            javaScriptEnabled = true; allowFileAccess = false; allowContentAccess = false; domStorageEnabled = false
            safeBrowsingEnabled = false; // Every request is already intercepted; Safe Browsing would contact Google. javaScriptCanOpenWindowsAutomatically = false; setSupportMultipleWindows(false)
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse {
                val u = r.url
                val ours = r.method == "GET" && u.scheme == "https" && u.host == HOST
                if (ours && u.path == "/model/shruti.cact" && modelFile.isFile)
                    return WebResourceResponse("application/octet-stream", null, FileInputStream(modelFile))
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
        check(installed) { "Install the offline speech pack in Settings first." }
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

    /** One-time download from Hugging Face, size- and SHA-256-verified before it is used. */
    suspend fun download(progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val temp = File(modelFile.parentFile, "shruti.part")
        try {
            val conn = open(URL(MODEL_URL))
            try {
                check(conn.responseCode in 200..299) { "Download failed (HTTP ${conn.responseCode})." }
                val digest = MessageDigest.getInstance("SHA-256")
                var loaded = 0L
                conn.inputStream.use { input ->
                    temp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf); if (n < 0) break
                            loaded += n
                            check(loaded <= MODEL_BYTES) { "The download is larger than expected." }
                            digest.update(buf, 0, n); out.write(buf, 0, n)
                            progress(loaded / MODEL_BYTES.toFloat())
                        }
                        out.fd.sync()
                    }
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                check(loaded == MODEL_BYTES && hash == MODEL_SHA256) { "The download failed its integrity check." }
            } finally { conn.disconnect() }
            check(temp.renameTo(modelFile)) { "Could not save the speech pack." }
        } finally { temp.delete() }
    }

    fun remove() { modelFile.delete(); loaded = false; main.post { webView?.reload() } }

    private fun open(start: URL): HttpURLConnection {
        var url = start
        repeat(6) {
            val host = url.host.lowercase()
            val trusted = host == "huggingface.co" || host.endsWith(".huggingface.co") || host.endsWith(".hf.co")
            check(url.protocol == "https" && trusted) { "The download redirected to an untrusted host." }
            val c = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000; readTimeout = 45_000; instanceFollowRedirects = false
            }
            if (c.responseCode !in 300..399) return c
            val next = c.getHeaderField("Location"); c.disconnect()
            url = URL(url, checkNotNull(next) { "Invalid redirect." })
        }
        error("Too many redirects.")
    }

    private fun sha256(file: File): String {
        val d = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val HOST = "appassets.androidplatform.net"
        // Pinned to a commit so the file can never change under us. Size and SHA-256 are taken from
        // Hugging Face's own LFS listing for this file (api/models/udgamlabs/Shruti/tree/main, 2026-11-01).
        const val MODEL_URL = "https://huggingface.co/udgamlabs/Shruti/resolve/ebf52e614065ce20e56affdab641f749a04511a5/shruti.cact?download=true"
        const val MODEL_SHA256 = "b189e954aaed4a9fd41acbad3ac05e486381e96325b22a4c695b9ea5153d7065"
        const val MODEL_BYTES = 29_546_527L
        val ORIGIN: Uri = Uri.parse("https://$HOST")
    }
}
