package app.aks.journal

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : FragmentActivity(), TextToSpeech.OnInitListener {
    private lateinit var webView: WebView
    private lateinit var root: FrameLayout
    private lateinit var lockOverlay: LinearLayout
    private lateinit var assetLoader: WebViewAssetLoader
    private val vault by lazy { EncryptedVault(this) }
    private val worker = Executors.newSingleThreadExecutor()

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var activeLanguage = "auto"
    private var pendingDictationLanguage: String? = null
    private var pendingWebPermission: PermissionRequest? = null
    private var pendingWrite: ((OutputStream) -> Unit)? = null
    private var pendingWriteCleanup: (() -> Unit)? = null
    private var pendingFileName = ""
    private var isAuthenticating = false
    private var hasAuthenticatedThisResume = false

    private val modelDirectory by lazy { File(filesDir, "models").apply { mkdirs() } }
    private val shrutiModel by lazy { File(modelDirectory, "shruti.cact") }

    companion object {
        private const val REQ_AUDIO = 4101
        private const val REQ_CREATE_DOCUMENT = 4102
        private const val REQ_OPEN_BACKUP = 4103
        private const val REQ_NOTIFICATIONS = 4104
        private const val APP_ORIGIN = "https://appassets.androidplatform.net"
        private const val SHRUTI_URL = "https://huggingface.co/udgamlabs/Shruti/resolve/main/shruti.cact?download=true"
        private const val SHRUTI_SHA256 = "b189e954aaed4a9fd41acbad3ac05e486381e96325b22a4c695b9ea5153d7065"
        private const val SHRUTI_EXPECTED_BYTES = 30_932_992L
        private const val PREF_APP_LOCK = "app_lock_enabled"
        private const val PREF_SCREEN_PROTECTION = "screen_protection_enabled"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val darkTheme = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val pageBackground = if (darkTheme) Color.rgb(32, 34, 58) else Color.rgb(238, 238, 218)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }

        tts = TextToSpeech(this, this)
        assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        // The sideload build carries private journal code and data; never expose a debug port.
        WebView.setWebContentsDebuggingEnabled(false)
        webView = WebView(this).apply {
            setBackgroundColor(pageBackground)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = false
                databaseEnabled = false
                mediaPlaybackRequiresUserGesture = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                safeBrowsingEnabled = true
            }
            addJavascriptInterface(NativeBridge(), "AndroidBridge")
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    if (request.method != "GET") return blockedResource()
                    val path = request.url.path.orEmpty()
                    if (request.method == "GET" && request.url.host == "appassets.androidplatform.net" && path == "/model/shruti.cact") {
                        return if (isShrutiInstalled()) {
                            WebResourceResponse(
                                "application/octet-stream", "identity", FileInputStream(shrutiModel)
                            ).apply { responseHeaders = mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff") }
                        } else {
                            WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), "Model not installed".byteInputStream())
                        }
                    }
                    if (request.url.scheme != "https" || request.url.host != "appassets.androidplatform.net") {
                        return blockedResource()
                    }
                    return assetLoader.shouldInterceptRequest(request.url) ?: blockedResource()
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url
                    // Never navigate the bridge-enabled WebView outside bundled app assets.
                    return url.scheme != "https" || url.host != "appassets.androidplatform.net" ||
                        !url.path.orEmpty().startsWith("/assets/")
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) {
                    runOnUiThread {
                        val origin = request.origin
                        val sameOrigin = origin.scheme == "https" && origin.host == "appassets.androidplatform.net"
                        val wantsAudio = request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                        if (!sameOrigin || !wantsAudio) {
                            request.deny()
                            return@runOnUiThread
                        }
                        if (hasMicrophonePermission()) grantPendingWebPermission(request)
                        else {
                            pendingWebPermission = request
                            ActivityCompat.requestPermissions(this@MainActivity, arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO)
                        }
                    }
                }
            }
        }

        root = FrameLayout(this).apply { setBackgroundColor(pageBackground) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            webView.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        root.addView(webView, FrameLayout.LayoutParams(-1, -1))
        lockOverlay = createLockOverlay()
        root.addView(lockOverlay, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        val startPath = if (intent?.action == "app.aks.journal.OPEN_EXPORTS") "?open=exports" else ""
        webView.loadUrl("$APP_ORIGIN/assets/index.html$startPath")

        applyScreenProtection(prefs().getBoolean(PREF_SCREEN_PROTECTION, false))
        ReminderScheduler.createChannel(this)
        ReminderScheduler.scheduleStored(this)
    }

    private fun blockedResource() = WebResourceResponse(
        "text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArray(0).inputStream()
    )

    private fun createLockOverlay(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(36, 36, 36, 36)
            val darkTheme = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            setBackgroundColor(if (darkTheme) Color.rgb(32, 34, 58) else Color.rgb(238, 238, 218))
            val title = TextView(this@MainActivity).apply {
                text = "aks."
                textSize = 36f
                setTextColor(if (darkTheme) Color.rgb(238, 238, 218) else Color.rgb(40, 43, 74))
                gravity = Gravity.CENTER
            }
            val copy = TextView(this@MainActivity).apply {
                text = "Your journal is locked. Unlock to continue."
                textSize = 15f
                setTextColor(if (darkTheme) Color.rgb(197, 196, 213) else Color.rgb(91, 93, 118))
                gravity = Gravity.CENTER
                setPadding(0, 14, 0, 18)
            }
            val button = Button(this@MainActivity).apply {
                text = "Unlock Aks"
                setOnClickListener { authenticateForUnlock() }
            }
            addView(title, LinearLayout.LayoutParams(-1, -2))
            addView(copy, LinearLayout.LayoutParams(-1, -2))
            addView(button, LinearLayout.LayoutParams(-1, -2))
            visibility = if (prefs().getBoolean(PREF_APP_LOCK, false)) View.VISIBLE else View.GONE
        }
    }

    private fun prefs() = ReminderScheduler.prefs(this)

    private fun applyScreenProtection(enabled: Boolean) {
        if (enabled) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun hasMicrophonePermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun grantPendingWebPermission(request: PermissionRequest) {
        runCatching { request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) }
        pendingWebPermission = null
    }

    inner class NativeBridge {
        @JavascriptInterface
        fun deviceInfo(): String {
            val onDeviceAsr = runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(this@MainActivity) }.getOrDefault(false)
            return JSONObject().apply {
                put("androidVersion", Build.VERSION.RELEASE)
                put("apiLevel", Build.VERSION.SDK_INT)
                put("manufacturer", Build.MANUFACTURER)
                put("device", Build.MODEL)
                put("onDeviceSpeechRecognizer", onDeviceAsr)
                put("ttsReady", ttsReady)
                put("hasShrutiModel", isShrutiInstalled())
                put("appLockEnabled", prefs().getBoolean(PREF_APP_LOCK, false))
                put("screenProtectionEnabled", prefs().getBoolean(PREF_SCREEN_PROTECTION, false))
                put("reminder", ReminderScheduler.reminderJson(this@MainActivity))
            }.toString()
        }

        @JavascriptInterface fun loadEntries(): String = runCatching { vault.entries().toString() }.getOrDefault("[]")

        @JavascriptInterface
        fun saveEntry(raw: String): String = try {
            require(raw.length <= 60_000) { "This entry is too large." }
            vault.saveEntry(JSONObject(raw)).toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("message", safeMessage(e)).toString()
        }

        @JavascriptInterface
        fun deleteEntry(id: String): String = runCatching { vault.deleteEntry(id) }
            .fold({ JSONObject().put("ok", it).toString() }, { JSONObject().put("ok", false).put("message", safeMessage(it)).toString() })

        @JavascriptInterface
        fun deleteAllEntries(): String = runCatching { vault.deleteAll(); JSONObject().put("ok", true).toString() }
            .getOrElse { JSONObject().put("ok", false).put("message", safeMessage(it)).toString() }

        @JavascriptInterface
        fun saveAudio(id: String, base64: String): String = try {
            require(base64.length <= 24 * 1024 * 1024) { "Recording is too large." }
            val bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
            try { vault.saveAudio(id, bytes) }
            finally { bytes.fill(0) }
            JSONObject().put("ok", true).toString()
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("message", safeMessage(e)).toString()
        }

        @JavascriptInterface fun getAudioBase64(id: String): String? = runCatching { vault.audioBase64(id) }.getOrNull()
        @JavascriptInterface fun deleteEntryAudio(id: String): Boolean = runCatching { vault.deleteAudio(id) }.getOrDefault(false)

        @JavascriptInterface
        fun startDeviceDictation(languageTag: String?) {
            runOnUiThread { beginOnDeviceDictation(languageTag ?: "auto") }
        }

        @JavascriptInterface
        fun speak(text: String, languageTag: String?) {
            runOnUiThread { speakOffline(text.take(40_000), languageTag ?: "hi-IN") }
        }

        @JavascriptInterface fun stopSpeaking() { runOnUiThread { tts?.stop() } }

        @JavascriptInterface
        fun offlineTtsVoices(): String {
            val result = JSONArray()
            if (ttsReady) {
                tts?.voices.orEmpty()
                    .filter { !it.isNetworkConnectionRequired && it.locale.language in setOf("hi", "en") }
                    .sortedByDescending { it.quality }
                    .forEach { voice ->
                        result.put(JSONObject().apply {
                            put("name", voice.name)
                            put("locale", voice.locale.toLanguageTag())
                            put("quality", voice.quality)
                        })
                    }
            }
            return result.toString()
        }

        @JavascriptInterface
        fun downloadShrutiModel() {
            worker.execute { downloadShrutiModelOnWorker() }
        }

        @JavascriptInterface
        fun exportJournal(raw: String, format: String) {
            runOnUiThread {
                try {
                    require(raw.length <= 60_000) { "Entry is too large to export." }
                    val requested = JSONObject(raw)
                    val id = requested.optString("id")
                    val saved = findEntry(id) ?: throw IllegalArgumentException("Save this entry before exporting it.")
                    exportEntries(JSONArray().put(saved), format, saved.optString("title", "Aks-entry"))
                } catch (e: Exception) {
                    js("window.onExportFinished && window.onExportFinished(false, ${JSONObject.quote(safeMessage(e))})")
                }
            }
        }

        @JavascriptInterface
        fun exportAll(format: String) {
            runOnUiThread {
                try {
                    val entries = vault.entries()
                    if (format == "zip") beginEncryptedBackup()
                    else exportEntries(entries, format, "Aks-Journal-${todayStamp()}")
                } catch (e: Exception) {
                    js("window.onExportFinished && window.onExportFinished(false, ${JSONObject.quote(safeMessage(e))})")
                }
            }
        }

        @JavascriptInterface
        fun exportEntryAudio(id: String) {
            runOnUiThread {
                val entry = findEntry(id)
                if (entry == null || entry.optString("audio_file").isBlank()) {
                    js("window.onExportFinished && window.onExportFinished(false, 'No original voice note is attached.')")
                    return@runOnUiThread
                }
                beginCreateDocument(
                    "Aks-${DocumentExports.safeName(entry.optString("title"), "voice-note")}.webm",
                    "audio/webm"
                ) { output ->
                    val bytes = vault.audioBytes(id) ?: throw IllegalStateException("Original recording could not be read.")
                    try { output.write(bytes); output.flush() }
                    finally { bytes.fill(0) }
                }
            }
        }

        @JavascriptInterface
        fun setExportReminder(enabled: Boolean, frequency: String, weekday: Int, hour: Int, minute: Int): String {
            return try {
                ReminderScheduler.save(this@MainActivity, enabled, frequency, weekday, hour, minute)
                if (enabled && Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    runOnUiThread { ActivityCompat.requestPermissions(this@MainActivity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS) }
                }
                JSONObject().put("ok", true).toString()
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("message", safeMessage(e)).toString()
            }
        }

        @JavascriptInterface
        fun setAppLock(enabled: Boolean): String {
            if (!enabled) {
                prefs().edit().putBoolean(PREF_APP_LOCK, false).apply()
                hasAuthenticatedThisResume = true
                runOnUiThread { lockOverlay.visibility = View.GONE; webView.visibility = View.VISIBLE; js("window.onAppLockResult && window.onAppLockResult(true)") }
                return JSONObject().put("ok", true).toString()
            }
            val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            val status = BiometricManager.from(this@MainActivity).canAuthenticate(authenticators)
            if (status != BiometricManager.BIOMETRIC_SUCCESS) {
                return JSONObject().put("ok", false).put("message", "Set up a fingerprint or secure screen lock on your phone first.").toString()
            }
            runOnUiThread {
                lockOverlay.visibility = View.VISIBLE
                webView.visibility = View.INVISIBLE
                authenticate { success ->
                    if (success) {
                        prefs().edit().putBoolean(PREF_APP_LOCK, true).apply()
                        hasAuthenticatedThisResume = true
                        lockOverlay.visibility = View.GONE
                        webView.visibility = View.VISIBLE
                        js("window.onAppLockSettingResult && window.onAppLockSettingResult(true)")
                        js("window.onAppLockResult && window.onAppLockResult(true)")
                    } else {
                        prefs().edit().putBoolean(PREF_APP_LOCK, false).apply()
                        lockOverlay.visibility = View.GONE
                        webView.visibility = View.VISIBLE
                        js("window.onAppLockSettingResult && window.onAppLockSettingResult(false)")
                        js("window.onAppLockResult && window.onAppLockResult(true)")
                    }
                }
            }
            return JSONObject().put("ok", true).toString()
        }

        @JavascriptInterface
        fun setScreenProtection(enabled: Boolean) {
            prefs().edit().putBoolean(PREF_SCREEN_PROTECTION, enabled).apply()
            runOnUiThread { applyScreenProtection(enabled) }
        }

        @JavascriptInterface fun importBackup() { runOnUiThread { openBackupPicker() } }
        @JavascriptInterface fun exitApp() { runOnUiThread { finish() } }
    }

    private fun beginOnDeviceDictation(languageTag: String) {
        if (!hasMicrophonePermission()) {
            pendingDictationLanguage = languageTag
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO)
            js("window.onNativeDictationError && window.onNativeDictationError('Allow microphone access to dictate. Audio is processed by the selected on-device recogniser.')")
            return
        }
        val available = runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(this) }.getOrDefault(false)
        if (!available) {
            js("window.onNativeDictationError && window.onNativeDictationError('This phone does not expose an on-device recogniser right now. Record a note and use the local Shruti pack instead.')")
            return
        }
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = try { SpeechRecognizer.createOnDeviceSpeechRecognizer(this) }
        catch (_: Exception) {
            js("window.onNativeDictationError && window.onNativeDictationError('Could not start the phone’s on-device recogniser.')")
            return
        }
        activeLanguage = languageTag
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { js("window.onNativeDictationStarted && window.onNativeDictationStarted()") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { js("window.onNativeDictationWorking && window.onNativeDictationWorking()") }
            override fun onError(error: Int) {
                val message = when (error) {
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ->
                        "The offline $activeLanguage voice is not installed. Download it in Android speech settings or use Shruti."
                    SpeechRecognizer.ERROR_NO_MATCH -> "I couldn’t make out those words. Try again or record a voice note."
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "The phone’s speech service is busy. Try again in a moment."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is needed."
                    else -> "The phone’s on-device recogniser stopped (code $error). Try Shruti instead."
                }
                js("window.onNativeDictationError && window.onNativeDictationError(${JSONObject.quote(message)})")
                speechRecognizer?.destroy()
                speechRecognizer = null
            }
            override fun onResults(results: Bundle?) {
                val transcript = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                js("window.onNativeDictationResult && window.onNativeDictationResult(${JSONObject.quote(transcript)})")
                speechRecognizer?.destroy()
                speechRecognizer = null
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val transcript = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                js("window.onNativeDictationPartial && window.onNativeDictationPartial(${JSONObject.quote(transcript)})")
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            if (languageTag != "auto") {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
            } else if (Build.VERSION.SDK_INT >= 34) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
                putStringArrayListExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES,
                    arrayListOf("hi-IN", "en-IN")
                )
            }
        }
        runCatching { speechRecognizer?.startListening(intent) }.onFailure {
            js("window.onNativeDictationError && window.onNativeDictationError('Unable to start on-device dictation. Record a note and use Shruti instead.')")
        }
    }

    private fun speakOffline(text: String, languageTag: String) {
        if (!ttsReady || tts == null) {
            js("window.onNativeTtsError && window.onNativeTtsError('The phone text-to-speech engine is not ready.')")
            return
        }
        val locale = Locale.forLanguageTag(languageTag)
        val desiredLanguage = if (text.any { it in '\u0900'..'\u097F' }) "hi" else locale.language
        val voice: Voice? = tts?.voices
            ?.filter { !it.isNetworkConnectionRequired && it.locale.language == desiredLanguage }
            ?.maxByOrNull { it.quality }
        if (voice == null) {
            js("window.onNativeTtsError && window.onNativeTtsError(${JSONObject.quote("No offline ${locale.displayLanguage} voice is installed. Download one in Android Text-to-speech settings.")})")
            return
        }
        tts?.voice = voice
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "aks-${System.currentTimeMillis()}")
        js("window.onNativeTtsStarted && window.onNativeTtsStarted()")
    }

    private fun exportEntries(entries: JSONArray, format: String, name: String) {
        val clean = DocumentExports.safeName(name)
        when (format) {
            "txt" -> beginCreateDocument("$clean.txt", "text/plain") { DocumentExports.writeTxt(entries, it) }
            "pdf" -> beginCreateDocument("$clean.pdf", "application/pdf") { DocumentExports.writePdf(entries, it) }
            "docx" -> beginCreateDocument("$clean.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document") { DocumentExports.writeDocx(entries, it) }
            else -> js("window.onExportFinished && window.onExportFinished(false, 'Unsupported export format.')")
        }
    }

    private fun beginEncryptedBackup() {
        askForPassword(confirm = true) { password ->
            beginCreateDocument(
                "Aks-Journal-Backup.aksjournal",
                "application/octet-stream",
                onCancel = { password.fill('\u0000') }
            ) { output -> vault.backupEncryptedTo(output, backupSettings(), password) }
        }
    }

    private fun backupSettings(): JSONObject = JSONObject().apply {
        put("reminder", ReminderScheduler.reminderJson(this@MainActivity))
        put("screenProtectionEnabled", prefs().getBoolean(PREF_SCREEN_PROTECTION, false))
        put("appLockEnabled", false)
    }

    private fun openBackupPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/octet-stream", "application/zip", "*/*"))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(intent, REQ_OPEN_BACKUP)
    }

    private fun beginRestore(uri: Uri) {
        askForPassword(confirm = false) { password ->
            worker.execute {
                try {
                    val restored = contentResolver.openInputStream(uri)?.use { vault.restoreEncryptedBackup(it, password) }
                        ?: throw IllegalArgumentException("Could not open that backup file.")
                    withContextMain {
                        ReminderScheduler.restore(this@MainActivity, restored.settings)
                        applyScreenProtection(prefs().getBoolean(PREF_SCREEN_PROTECTION, false))
                        js("window.onBackupImported && window.onBackupImported(true, ${JSONObject.quote("Restored ${restored.entryCount} entries. Existing entries with matching IDs were replaced. Reminder preferences were restored; app lock was left unchanged.")})")
                    }
                } catch (e: Exception) {
                    val message = if (e is javax.crypto.AEADBadTagException || e.cause is javax.crypto.AEADBadTagException) {
                        "Could not decrypt this backup. Check the password and try again."
                    } else safeMessage(e)
                    js("window.onBackupImported && window.onBackupImported(false, ${JSONObject.quote(message)})")
                } finally {
                    password.fill('\u0000')
                }
            }
        }
    }

    private fun withContextMain(block: () -> Unit) = runOnUiThread(block)

    private fun beginCreateDocument(
        fileName: String,
        mimeType: String,
        onCancel: (() -> Unit)? = null,
        writer: (OutputStream) -> Unit
    ) {
        if (pendingWrite != null) {
            onCancel?.invoke()
            js("window.onExportFinished && window.onExportFinished(false, 'Finish or cancel the current export first.')")
            return
        }
        pendingFileName = fileName
        pendingWrite = writer
        pendingWriteCleanup = onCancel
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            putExtra(Intent.EXTRA_TITLE, fileName)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQ_CREATE_DOCUMENT)
        } catch (error: Exception) {
            pendingWrite = null
            pendingWriteCleanup?.invoke()
            pendingWriteCleanup = null
            throw error
        }
    }

    private fun askForPassword(confirm: Boolean, onPassword: (CharArray) -> Unit) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 6, 20, 0)
        }
        val first = EditText(this).apply {
            hint = if (confirm) "Create a backup password (8+ characters)" else "Backup password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            maxLines = 1
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        layout.addView(first, LinearLayout.LayoutParams(-1, -2))
        val second = if (confirm) EditText(this).apply {
            hint = "Confirm password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            maxLines = 1
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        } else null
        second?.let { layout.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (confirm) "Protect your backup" else "Unlock your backup")
            .setMessage(if (confirm) "This password encrypts the complete backup, including recordings. Aks cannot recover it if you forget it." else "Your backup is encrypted. The password is not stored by Aks.")
            .setView(layout)
            .setNegativeButton("Cancel") { d, _ -> d.dismiss() }
            .setPositiveButton(if (confirm) "Continue" else "Restore", null)
            .create()
        dialog.setOnDismissListener { first.text?.clear(); second?.text?.clear() }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val pass = first.text.toString()
                val confirmPass = second?.text?.toString()
                when {
                    pass.length < 8 -> first.error = "Use at least 8 characters."
                    pass.length > 128 -> first.error = "Use 128 characters or fewer."
                    confirm && pass != confirmPass -> second?.error = "Passwords do not match."
                    else -> {
                        val chars = pass.toCharArray()
                        first.text?.clear()
                        second?.text?.clear()
                        dialog.dismiss()
                        onPassword(chars)
                    }
                }
            }
        }
        dialog.show()
    }

    private fun findEntry(id: String): JSONObject? {
        if (!Regex("^[A-Za-z0-9_-]{8,64}$").matches(id)) return null
        val all = vault.entries()
        return (0 until all.length()).mapNotNull { all.optJSONObject(it) }.firstOrNull { it.optString("id") == id }
    }

    private fun todayStamp(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun safeMessage(error: Throwable): String =
        error.message?.take(220)?.replace(Regex("[\\r\\n]"), " ") ?: "The operation could not be completed."

    private fun downloadShrutiModelOnWorker() {
        val temp = File(modelDirectory, "shruti.cact.tmp")
        try {
            if (isShrutiInstalled()) {
                js("window.onShrutiDownloadFinished && window.onShrutiDownloadFinished(true, 'Already installed.')")
                return
            }
            temp.delete()
            val connection = openModelConnection(URL(SHRUTI_URL))
            connection.useConnection { conn ->
                require(conn.responseCode in 200..299) { "Speech model download failed (HTTP ${conn.responseCode})." }
                val expected = conn.contentLengthLong.takeIf { it > 0 } ?: SHRUTI_EXPECTED_BYTES
                val digest = MessageDigest.getInstance("SHA-256")
                var loaded = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(temp).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            loaded += count
                            require(loaded <= 40L * 1024L * 1024L) { "The speech model download is larger than expected." }
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                            if (loaded % (512 * 1024) < buffer.size) {
                                val pct = (loaded * 100 / expected).coerceIn(0, 99)
                                js("window.onShrutiDownloadProgress && window.onShrutiDownloadProgress($loaded, $expected)")
                            }
                        }
                        output.fd.sync()
                    }
                    val hash = digest.digest().joinToString("") { "%02x".format(it) }
                    require(loaded == SHRUTI_EXPECTED_BYTES && hash == SHRUTI_SHA256) {
                        "The speech model did not pass its size and SHA-256 verification."
                    }
                }
            }
            if (shrutiModel.exists()) shrutiModel.delete()
            check(temp.renameTo(shrutiModel)) { "Could not save the verified speech model." }
            js("window.onShrutiDownloadFinished && window.onShrutiDownloadFinished(true, 'Speech pack installed and verified.')")
        } catch (e: Exception) {
            temp.delete()
            js("window.onShrutiDownloadFinished && window.onShrutiDownloadFinished(false, ${JSONObject.quote(safeMessage(e))})")
        }
    }


    private fun openModelConnection(start: URL): HttpURLConnection {
        var url = start
        repeat(6) {
            val host = url.host.lowercase(Locale.US)
            val trustedHost = host == "huggingface.co" || host.endsWith(".huggingface.co") ||
                host == "xethub.hf.co" || host.endsWith(".xethub.hf.co")
            require(url.protocol == "https" && trustedHost) { "The speech model download redirected to an untrusted host." }
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 45_000
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Aks-Journal/1.0")
            }
            val status = connection.responseCode
            if (status in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                require(!location.isNullOrBlank()) { "The speech model host returned an invalid redirect." }
                url = URL(url, location)
            } else return connection
        }
        throw IllegalStateException("The speech model host redirected too many times.")
    }

    private fun HttpURLConnection.useConnection(block: (HttpURLConnection) -> Unit) {
        try { block(this) } finally { disconnect() }
    }

    private fun isShrutiInstalled(): Boolean {
        if (!shrutiModel.isFile || shrutiModel.length() != SHRUTI_EXPECTED_BYTES) return false
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(shrutiModel).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) } == SHRUTI_SHA256
        }.getOrDefault(false)
    }

    private fun authenticateForUnlock() {
        authenticate { success ->
            if (success) {
                hasAuthenticatedThisResume = true
                lockOverlay.visibility = View.GONE
                webView.visibility = View.VISIBLE
                js("window.onAppLockResult && window.onAppLockResult(true)")
            }
        }
    }

    private fun authenticate(callback: (Boolean) -> Unit) {
        if (isAuthenticating) return
        isAuthenticating = true
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isAuthenticating = false
                    callback(true)
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    isAuthenticating = false
                    callback(false)
                    if (prefs().getBoolean(PREF_APP_LOCK, false)) lockOverlay.visibility = View.VISIBLE
                }
                override fun onAuthenticationFailed() {
                    js("window.onAppLockResult && window.onAppLockResult(false)")
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Aks")
            .setSubtitle("Your journal stays on this device")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (::webView.isInitialized) js("window.refreshDeviceStatus && window.refreshDeviceStatus()")
    }

    private fun js(script: String) {
        if (::webView.isInitialized) webView.post { webView.evaluateJavascript(script, null) }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQ_AUDIO -> {
                val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
                pendingWebPermission?.let { request -> if (granted) grantPendingWebPermission(request) else { runCatching { request.deny() }; pendingWebPermission = null } }
                val language = pendingDictationLanguage
                pendingDictationLanguage = null
                if (granted && language != null) beginOnDeviceDictation(language)
                js("window.onMicrophonePermission && window.onMicrophonePermission($granted)")
            }
            REQ_NOTIFICATIONS -> js("window.refreshDeviceStatus && window.refreshDeviceStatus()")
        }
    }

    @Deprecated("Deprecated Android activity result API retained for Storage Access Framework document pickers")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_CREATE_DOCUMENT -> {
                val uri = if (resultCode == RESULT_OK) data?.data else null
                val writer = pendingWrite
                val cleanup = pendingWriteCleanup
                val fileName = pendingFileName
                pendingWrite = null
                pendingWriteCleanup = null
                if (uri == null || writer == null) {
                    cleanup?.invoke()
                    js("window.onExportFinished && window.onExportFinished(false, 'Export cancelled.')")
                    return
                }
                worker.execute {
                    try {
                        contentResolver.openOutputStream(uri, "w")?.use(writer)
                            ?: throw IllegalStateException("The selected location could not be opened.")
                        js("window.onExportFinished && window.onExportFinished(true, ${JSONObject.quote("Saved $fileName")})")
                    } catch (e: Exception) {
                        js("window.onExportFinished && window.onExportFinished(false, ${JSONObject.quote(safeMessage(e))})")
                    } finally {
                        cleanup?.invoke()
                    }
                }
            }
            REQ_OPEN_BACKUP -> {
                val uri = if (resultCode == RESULT_OK) data?.data else null
                if (uri == null) js("window.onBackupImported && window.onBackupImported(false, 'Restore cancelled.')")
                else beginRestore(uri)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == "app.aks.journal.OPEN_EXPORTS") {
            js("window.openExportsFromReminder && window.openExportsFromReminder()")
        }
    }

    override fun onBackPressed() {
        if (::webView.isInitialized) js("window.handleSystemBack && window.handleSystemBack()")
        else super.onBackPressed()
    }

    override fun onPause() {
        if (::webView.isInitialized) webView.onPause()
        if (prefs().getBoolean(PREF_APP_LOCK, false)) {
            hasAuthenticatedThisResume = false
            if (::lockOverlay.isInitialized) lockOverlay.visibility = View.VISIBLE
            if (::webView.isInitialized) webView.visibility = View.INVISIBLE
        }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) webView.onResume()
        if (prefs().getBoolean(PREF_APP_LOCK, false) && !hasAuthenticatedThisResume) {
            lockOverlay.visibility = View.VISIBLE
            webView.visibility = View.INVISIBLE
            authenticateForUnlock()
        }
    }

    override fun onDestroy() {
        runCatching { speechRecognizer?.destroy() }
        runCatching { tts?.stop(); tts?.shutdown() }
        worker.shutdown()
        if (::webView.isInitialized) {
            webView.removeJavascriptInterface("AndroidBridge")
            webView.destroy()
        }
        super.onDestroy()
    }
}
