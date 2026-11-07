package app.aks.journal.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aks.journal.AksModel
import app.aks.journal.Entry
import java.io.OutputStream
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

/** What the activity does for the UI: system pickers, permissions, the lock. */
interface Host {
    fun saveFile(name: String, mime: String, writer: (OutputStream) -> Unit)
    fun pickBackup(onPicked: (Uri) -> Unit)
    fun withMicrophone(action: () -> Unit)
    fun askNotifications()
    fun setScreenProtection(on: Boolean)
    fun setAppLock(on: Boolean, done: (Boolean) -> Unit)
    /** Opens Android's share sheet with [text]; the person picks the app. Nothing leaves until they do. */
    fun share(subject: String, text: String)
    /** Copies [text], marked sensitive so Android hides it from clipboard previews. */
    fun copy(text: String)
}

sealed interface Route {
    data object Today : Route; data object Journal : Route; data object Ask : Route
    data object Settings : Route; data object Storage : Route; data object Privacy : Route; data object Capture : Route
    data object Insights : Route; data object Checks : Route
    data class Open(val id: String, val draft: Entry? = null) : Route
}

class Nav(start: Route = Route.Today) {
    val stack = mutableStateListOf(start)
    val top get() = stack.last()
    fun go(r: Route) { stack.add(r) }
    fun tab(r: Route) { stack.clear(); stack.add(r) }
    fun replace(r: Route) { stack.removeAt(stack.lastIndex); stack.add(r) }
    fun back(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
}

@Composable
fun AksApp(model: AksModel, host: Host, nav: Nav, onExit: () -> Unit) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { model.message.collect { snack.showSnackbar(it) } }
    val top = nav.top
    // Back during a recording saves it; a recording is never thrown away by a gesture.
    BackHandler { if (top == Route.Capture) { model.stopCapture { }; nav.back() } else if (!nav.back()) onExit() }
    val tabs = listOf(Route.Today, Route.Journal, Route.Ask)
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = { if (top in tabs) AksTabs(TABS, top) { nav.tab(it) } },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (top) {
                Route.Today -> TodayScreen(model, host, nav)
                Route.Journal -> JournalScreen(model, nav)
                Route.Ask -> AskScreen(model, nav)
                Route.Settings -> SettingsScreen(model, host, nav)
                Route.Storage -> StorageScreen(model, nav)
                Route.Privacy -> PrivacyScreen(nav)
                Route.Capture -> CaptureScreen(model, nav)
                Route.Insights -> InsightsScreen(model, host, nav)
                Route.Checks -> ChecksScreen(model, nav)
                // Keyed by route so moving from one entry straight to another never reuses its state.
                is Route.Open -> androidx.compose.runtime.key(top) { EntryScreen(model, host, nav, top) }
            }
        }
    }
}

private val TABS = listOf(Triple(Route.Today, "Today", Icons.Outlined.Home), Triple(Route.Journal, "Journal", Icons.Outlined.CalendarMonth),
    Triple(Route.Ask, "Ask", Icons.Outlined.Search))

@Composable
fun TodayScreen(model: AksModel, host: Host, nav: Nav) {
    val entries by model.entries.collectAsState()
    val storage = remember(entries) { model.storage() }
    val now = remember { Calendar.getInstance() }
    val onThisDay = remember(entries) {
        entries.filter { e -> Calendar.getInstance().apply { timeInMillis = e.createdAt }.let {
            it.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR) && it.get(Calendar.YEAR) < now.get(Calendar.YEAR) } }
    }
    // Reading on top, capturing at the bottom where the thumb rests.
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Header(nav)
            Spacer(Modifier.height(16.dp))
            Text(DateFormat.getDateInstance(DateFormat.FULL).format(Date()), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(greeting(now.get(Calendar.HOUR_OF_DAY)), style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            PrivacyLine(locked = remember { model.prefs.getBoolean(PREF_LOCK, false) })
            if (entries.isEmpty()) {
                Spacer(Modifier.height(28.dp))
                Notice("Your entries will appear here. Choose how you want to capture below, then tap the round button.")
            }
            if (storage.audioBytes > 500L shl 20 || (storage.voiceOnly > 0 && storage.freeBytes < 1L shl 30)) {
                Spacer(Modifier.height(24.dp))
                Notice(
                    "Recordings use ${AksModel.formatBytes(storage.audioBytes)}. Turn them into text to free most of it.",
                    "Free up space", onAction = { nav.go(Route.Storage) },
                )
            }
            if (entries.isNotEmpty()) {
                Spacer(Modifier.height(28.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Recent", Modifier.weight(1f))
                    if (entries.size > 4) TextButton(onClick = { nav.tab(Route.Journal) }) { Text("All entries") }
                }
                entries.take(4).forEach { EntryRow(it) { nav.go(Route.Open(it.id)) } }
            }
            if (entries.isNotEmpty()) {
                val snap = remember(entries) { model.snapshot() }
                Spacer(Modifier.height(28.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Your writing", Modifier.weight(1f))
                    TextButton(onClick = { nav.go(Route.Insights) }) { Text("Snapshot") }
                }
                Text(
                    (if (snap.currentStreak > 0) "${snap.currentStreak}-day streak  ·  " else "") +
                        "${snap.daysWritten30} of the last 30 days  ·  ${snap.words30} words",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            onThisDay.firstOrNull()?.let { past ->
                Spacer(Modifier.height(28.dp)); SectionTitle("On this day")
                EntryRow(past, showYear = true) { nav.go(Route.Open(past.id)) }
            }
            Spacer(Modifier.height(24.dp))
        }
            // A soft fade so the list sinks under the dock instead of being cut off.
            val bg = MaterialTheme.colorScheme.background
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(bg.copy(alpha = 0f), bg))))
        }
        CaptureDock(model, host, nav)
    }
}

private enum class Mode(val label: String, val hint: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val action: String) {
    Voice("Voice note", "Tap to record your voice. Turn it into text later.", Icons.Filled.Mic, "Record a voice note"),
    Speak("Speak to text", "Tap and talk. AKS types it; only the text is saved.", Icons.Outlined.RecordVoiceOver, "Start speaking to text"),
    Write("Write", "Tap for a blank page. It saves as you type.", Icons.Outlined.Edit, "Write a new entry"),
}

/** One primary button that does whatever mode is chosen above it, like a camera's photo/video switch. */
@Composable
private fun CaptureDock(model: AksModel, host: Host, nav: Nav) {
    val c = MaterialTheme.colorScheme
    var mode by remember { mutableStateOf(runCatching { Mode.valueOf(model.prefs.getString(PREF_MODE, "Voice")!!) }.getOrDefault(Mode.Voice)) }
    fun voice() = host.withMicrophone { model.startVoiceNote(); if (model.capture.value != null) nav.go(Route.Capture) }
    fun go() = when (mode) {
        Mode.Voice -> voice()
        Mode.Speak -> if (!model.canSpeakToText) model.notify("Speak to text isn't available on this phone. Record a voice note instead.")
            else host.withMicrophone { model.startSpeakToText(); if (model.capture.value != null) nav.go(Route.Capture) }
        Mode.Write -> nav.go(Route.Open("new", Entry()))
    }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Mode.entries.forEach { m -> Pick(selected = mode == m, onClick = { mode = m; model.prefs.edit().putString(PREF_MODE, m.name).apply() }, label = m.label) }
        }
        Spacer(Modifier.height(16.dp))
        Surface(
            onClick = { go() }, shape = CircleShape, color = c.tertiary,
            modifier = Modifier.size(76.dp).semantics { contentDescription = mode.action },
        ) { Box(contentAlignment = Alignment.Center) { Icon(mode.icon, null, tint = c.onTertiary, modifier = Modifier.size(30.dp)) } }
        Spacer(Modifier.height(10.dp))
        Text(mode.hint, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
    }
}

const val PREF_MODE = "capture_mode"

private fun greeting(hour: Int) = when (hour) { in 5..11 -> "Good morning."; in 12..16 -> "Good afternoon."; in 17..21 -> "Good evening."; else -> "A quiet hour." }

@Composable
fun Header(nav: Nav) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("AKS", style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 3.sp), modifier = Modifier.weight(1f))
        IconButton(onClick = { nav.go(Route.Settings) }) { Icon(Icons.Outlined.Settings, contentDescription = "Settings") }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = modifier.padding(bottom = 4.dp))

@Composable
fun Notice(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (action != null) TextButton(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
fun EntryRow(e: Entry, showYear: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 16.dp)) {
        Text(
            (if (showYear) DateFormat.getDateInstance(DateFormat.MEDIUM) else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)).format(Date(e.createdAt)) +
                (if (e.hasAudio) "  ·  Voice ${clock(e.audioMs)}" else "") + (if (e.mood > 0) "  ·  ${MOODS[e.mood - 1]}" else ""),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(e.heading, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val preview = if (e.title.isBlank()) e.body.lineSequence().drop(1).joinToString(" ") else e.body
        if (preview.isNotBlank()) Text(preview.trim(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

val MOODS = listOf("Heavy", "Low", "Steady", "Good", "Bright")

fun clock(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }

@Composable
fun Dot(color: androidx.compose.ui.graphics.Color, size: Int = 5) = Box(Modifier.size(size.dp).background(color, CircleShape))

val ScreenPadding = PaddingValues(horizontal = 24.dp)
