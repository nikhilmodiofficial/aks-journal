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
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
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
}

sealed interface Route {
    data object Today : Route; data object Journal : Route; data object Ask : Route
    data object Settings : Route; data object Storage : Route; data object Privacy : Route; data object Capture : Route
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
        bottomBar = { if (top in tabs) TabBar(top) { nav.tab(it) } },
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
                // Keyed by route so moving from one entry straight to another never reuses its state.
                is Route.Open -> androidx.compose.runtime.key(top) { EntryScreen(model, host, nav, top) }
            }
        }
    }
}

@Composable
private fun TabBar(current: Route, onPick: (Route) -> Unit) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.background, tonalElevation = 0.dp) {
        listOf(Triple(Route.Today, "Today", Icons.Outlined.Home), Triple(Route.Journal, "Journal", Icons.Outlined.CalendarMonth),
            Triple(Route.Ask, "Ask", Icons.Outlined.Search)).forEach { (route, label, icon) ->
            NavigationBarItem(
                selected = current == route, onClick = { onPick(route) },
                icon = { Icon(icon, contentDescription = null) }, label = { Text(label) },
                colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.secondaryContainer),
            )
        }
    }
}

@Composable
fun TodayScreen(model: AksModel, host: Host, nav: Nav) {
    val entries by model.entries.collectAsState()
    val storage = remember(entries) { model.storage() }
    val now = remember { Calendar.getInstance() }
    val onThisDay = remember(entries) {
        entries.filter { e -> Calendar.getInstance().apply { timeInMillis = e.createdAt }.let {
            it.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR) && it.get(Calendar.YEAR) < now.get(Calendar.YEAR) } }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
        Header(nav)
        Spacer(Modifier.height(28.dp))
        Text(DateFormat.getDateInstance(DateFormat.FULL).format(Date()), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Text(greeting(now.get(Calendar.HOUR_OF_DAY)), style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(40.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                onClick = { host.withMicrophone { model.startVoiceNote(); if (model.capture.value != null) nav.go(Route.Capture) } },
                shape = CircleShape, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(96.dp).semantics { contentDescription = "Record a voice note" },
            ) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Mic, null, tint = MaterialTheme.colorScheme.onTertiary, modifier = Modifier.size(36.dp)) } }
            Spacer(Modifier.height(14.dp))
            Text("Voice note", style = MaterialTheme.typography.titleMedium)
            Text("Saved as audio. Turn it into text any time.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { nav.go(Route.Open("new", Entry())) }) {
                    Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Write")
                }
                OutlinedButton(onClick = { host.withMicrophone { model.startSpeakToText(); if (model.capture.value != null) nav.go(Route.Capture) } }) {
                    Icon(Icons.Outlined.RecordVoiceOver, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Speak to text")
                }
            }
        }
        if (storage.audioBytes > 500L shl 20 || (storage.voiceOnly > 0 && storage.freeBytes < 1L shl 30)) {
            Spacer(Modifier.height(32.dp))
            Notice(
                "Voice notes use ${AksModel.formatBytes(storage.audioBytes)}. Turning them into text frees most of that.",
                "Review", onAction = { nav.go(Route.Storage) },
            )
        }
        if (onThisDay.isNotEmpty()) {
            Spacer(Modifier.height(36.dp)); SectionTitle("On this day")
            onThisDay.take(3).forEach { EntryRow(it, showYear = true) { nav.go(Route.Open(it.id)) } }
        }
        Spacer(Modifier.height(36.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Recent", Modifier.weight(1f))
            if (entries.size > 3) TextButton(onClick = { nav.tab(Route.Journal) }) { Text("All entries") }
        }
        if (entries.isEmpty()) Text("Your first entry will appear here.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
        entries.take(3).forEach { EntryRow(it) { nav.go(Route.Open(it.id)) } }
        Spacer(Modifier.height(32.dp))
    }
}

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
