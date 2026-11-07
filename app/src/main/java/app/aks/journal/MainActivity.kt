package app.aks.journal

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import app.aks.journal.ui.AksApp
import app.aks.journal.ui.AksTheme
import app.aks.journal.ui.Host
import app.aks.journal.ui.Nav
import app.aks.journal.ui.PREF_LOCK
import app.aks.journal.ui.PREF_LOCK_AFTER
import app.aks.journal.ui.PREF_SECURE
import app.aks.journal.ui.Route
import app.aks.journal.ui.Tour
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.OutputStream

class MainActivity : FragmentActivity(), Host {
    private val model: AksModel by viewModels()
    private val nav get() = model.nav
    private val locked = mutableStateOf(false)
    private var stoppedAt = 0L
    private var expectingReturn = false
    // Kept in the ViewModel so a rotation while a file picker is open doesn't lose the export.
    private var pendingWrite: ((OutputStream) -> Unit)?
        get() = model.pendingWrite; set(v) { model.pendingWrite = v }
    private var pendingPick: ((Uri) -> Unit)?
        get() = model.pendingPick; set(v) { model.pendingPick = v }
    private var pendingMic: (() -> Unit)? = null
    private var engineView: WebView? = null

    private val createDoc = registerForActivityResult(object : ActivityResultContract<Pair<String, String>, Uri?>() {
        override fun createIntent(context: Context, input: Pair<String, String>) = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(input.second).putExtra(Intent.EXTRA_TITLE, input.first)
        override fun parseResult(resultCode: Int, intent: Intent?) = if (resultCode == Activity.RESULT_OK) intent?.data else null
    }) { uri ->
        val write = pendingWrite; pendingWrite = null
        if (uri == null || write == null) return@registerForActivityResult
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { write(it) } }
                .onSuccess { model.notify("Saved.") }
                .onFailure { model.notify(it.message ?: "Could not save the file."); runCatching { android.provider.DocumentsContract.deleteDocument(contentResolver, uri) } }
        }
    }
    private val openDoc = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val pick = pendingPick; pendingPick = null
        if (uri != null) pick?.invoke(uri)
    }
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingMic; pendingMic = null
        if (granted) action?.invoke() else model.notify("AKS needs the microphone to record. You can allow it in Android settings.")
    }
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setScreenProtection(model.prefs.getBoolean(PREF_SECURE, true))
        WebView.setWebContentsDebuggingEnabled(false)
        // A rotation or theme change keeps the current lock state; only a fresh start locks.
        locked.value = savedInstanceState?.getBoolean("locked") ?: model.prefs.getBoolean(PREF_LOCK, false)
        stoppedAt = savedInstanceState?.getLong("stoppedAt") ?: 0L
        expectingReturn = savedInstanceState?.getBoolean("expectingReturn") ?: false
        val root = FrameLayout(this)
        // The speech engine page needs a live window to run; it is 1 px and invisible.
        engineView = WebView(this).also { root.addView(it, FrameLayout.LayoutParams(1, 1)); it.alpha = 0f; model.engine.attach(it) }
        root.addView(ComposeView(this).apply {
            setContent {
                val mode by model.themeMode.collectAsState()
                val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
                // Status and navigation bar icons follow the app's theme, not just the phone's.
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark
                    }
                }
                AksTheme(dark) {
                    val ready by model.ready.collectAsState()
                    val tour by model.tour.collectAsState()
                    Surface(color = MaterialTheme.colorScheme.background) {
                        when {
                            locked.value -> LockScreen { authenticate() }
                            tour -> Tour { model.showTour(false) }
                            ready -> AksApp(model, this@MainActivity, nav) { finish() }
                        }
                    }
                }
            }
        }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        ReminderScheduler.createChannel(this)
        ReminderScheduler.scheduleStored(this); Daily.schedule(this)
        if (savedInstanceState == null) handle(intent)
    }

    // The activity handles theme changes itself, so system bar icons must be re-tinted here.
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig); enableEdgeToEdge()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("locked", locked.value); out.putLong("stoppedAt", stoppedAt); out.putBoolean("expectingReturn", expectingReturn)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun handle(intent: Intent?) {
        // Reopening from Recents replays the original intent; it must never start a recording again.
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (BuildConfig.DEBUG && DemoHooks.handle(this, model, intent)) return
        when (intent.action) {
            // Only AKS's own tile knows the token, so no other app can make AKS start recording.
            ACTION_RECORD -> if (intent.getStringExtra(EXTRA_TOKEN) == tileToken(this))
                afterUnlock { withMicrophone { model.startVoiceNote(); if (model.capture.value != null) nav.go(Route.Capture) } }
            ACTION_WRITE -> afterUnlock { nav.go(Route.Open("new", Entry())) }
            "app.aks.journal.OPEN_EXPORTS" -> afterUnlock { nav.tab(Route.Today); nav.go(Route.Settings) }
        }
    }

    private var afterUnlockAction: (() -> Unit)? = null
    private fun afterUnlock(action: () -> Unit) { if (locked.value) afterUnlockAction = action else action() }

    override fun onStart() {
        super.onStart()
        val p = model.prefs
        val away = (SystemClock.elapsedRealtime() - stoppedAt) / 1000
        // Coming back from a file picker AKS opened doesn't relock, unless you were gone over 10 minutes.
        val excused = expectingReturn && away < 600
        if (p.getBoolean(PREF_LOCK, false) && stoppedAt > 0 && !excused && away >= p.getInt(PREF_LOCK_AFTER, 30)) locked.value = true
        expectingReturn = false
        if (locked.value) authenticate()
    }

    override fun onStop() { super.onStop(); stoppedAt = SystemClock.elapsedRealtime() }

    override fun onDestroy() { model.engine.detach(); engineView = null; super.onDestroy() }

    private var authenticating = false
    private fun authenticate() {
        if (authenticating) return
        if (BiometricManager.from(this).canAuthenticate(BIOMETRIC_STRONG or DEVICE_CREDENTIAL) != BiometricManager.BIOMETRIC_SUCCESS) {
            locked.value = false; return // The phone's own lock was removed; the app lock cannot be stricter than the phone.
        }
        authenticating = true
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                authenticating = false; locked.value = false
                afterUnlockAction?.invoke(); afterUnlockAction = null
            }
            override fun onAuthenticationError(code: Int, msg: CharSequence) { authenticating = false }
        }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock AKS").setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL).build())
    }

    // ---- Host -----------------------------------------------------------------------------

    override fun saveFile(name: String, mime: String, writer: (OutputStream) -> Unit) {
        pendingWrite = writer; expectingReturn = true; createDoc.launch(name to mime)
    }
    override fun pickBackup(onPicked: (Uri) -> Unit) { pendingPick = onPicked; expectingReturn = true; openDoc.launch(arrayOf("*/*")) }
    override fun share(subject: String, text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        if (subject.isNotBlank()) send.putExtra(Intent.EXTRA_SUBJECT, subject)
        expectingReturn = true
        runCatching { startActivity(Intent.createChooser(send, "Share with")) }.onFailure { model.notify("No app on this phone can receive shared text.") }
    }
    override fun copy(text: String) {
        val clip = android.content.ClipData.newPlainText("AKS entry", text)
        // Hidden from the clipboard preview and from keyboards' clipboard suggestions that respect it.
        clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        (getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(clip)
        if (Build.VERSION.SDK_INT < 33) model.notify("Copied.") // Android 13+ shows its own confirmation.
    }
    override fun withMicrophone(action: () -> Unit) {
        // The "recording" notification needs notification permission on Android 13+; ask once, alongside the mic.
        val withNotice = { action(); askNotificationsOnce() }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) withNotice()
        else { pendingMic = withNotice; micPermission.launch(Manifest.permission.RECORD_AUDIO) }
    }
    private fun askNotificationsOnce() {
        val p = model.prefs
        if (p.getBoolean("asked_notifications", false)) return
        p.edit().putBoolean("asked_notifications", true).apply()
        askNotifications()
    }
    override fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    override fun setScreenProtection(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    override fun setAppLock(on: Boolean, done: (Boolean) -> Unit) {
        if (!on) { done(true); return }
        if (BiometricManager.from(this).canAuthenticate(BIOMETRIC_STRONG or DEVICE_CREDENTIAL) != BiometricManager.BIOMETRIC_SUCCESS) {
            model.notify("Set a screen lock or fingerprint on your phone first."); done(false); return
        }
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done(true)
            override fun onAuthenticationError(code: Int, msg: CharSequence) = done(false)
        }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Turn on app lock").setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL).build())
    }

    companion object {
        const val ACTION_RECORD = "app.aks.journal.RECORD"
        const val ACTION_WRITE = "app.aks.journal.WRITE"
        const val EXTRA_TOKEN = "token"

        /** Random per-install secret shared only with our own tile service. */
        fun tileToken(context: Context): String {
            val p = context.getSharedPreferences("aks-tile", Context.MODE_PRIVATE)
            return p.getString("t", null) ?: java.util.UUID.randomUUID().toString().also { p.edit().putString("t", it).apply() }
        }
    }
}

@androidx.compose.runtime.Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("AKS", style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 3.sp))
        Spacer(Modifier.height(16.dp))
        Text("Locked", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onUnlock) { Text("Unlock") }
    }
}

/** Quick Settings tile: one tap from anywhere starts a voice note. */
class RecordTileService : TileService() {
    override fun onClick() {
        val intent = Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_RECORD)
            .putExtra(MainActivity.EXTRA_TOKEN, MainActivity.tileToken(this)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(intent)
    }
}
