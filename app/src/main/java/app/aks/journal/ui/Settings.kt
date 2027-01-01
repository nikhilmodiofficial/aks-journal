@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.aks.journal.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.aks.journal.AksModel
import app.aks.journal.ReminderScheduler
import java.text.DateFormat
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Date

const val PREF_LOCK = "app_lock_enabled"
const val PREF_LOCK_AFTER = "lock_after_seconds"
const val PREF_SECURE = "screen_protection_enabled"
const val PREF_THEME = "theme" // "system" | "light" | "dark"
const val PREF_SPEECH_LANG = "speech_language" // "hinglish" | "en-IN" | "hi-IN"
const val PREF_HINGLISH_ROMAN = "hinglish_roman" // true -> Roman Hinglish, false -> Devanagari + English

@Composable
fun SubHeader(title: String, nav: Nav) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Spacer(Modifier.height(28.dp))
    Text(title, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(4.dp))
    content()
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun Line(title: String, detail: String? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (detail != null) Text(detail, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

@Composable
private fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit) = Switch(checked = checked, onCheckedChange = onChange,
    colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.tertiary, checkedThumbColor = MaterialTheme.colorScheme.onTertiary))

@Composable
fun SettingsScreen(model: AksModel, host: Host, nav: Nav) {
    val p = model.prefs
    val engineReady by model.engineInstalledFlow.collectAsState()
    val entries by model.entries.collectAsState()
    val storage = remember(entries) { model.storage() }
    var lock by remember { mutableStateOf(p.getBoolean(PREF_LOCK, false)) }
    var lockAfter by remember { mutableStateOf(p.getInt(PREF_LOCK_AFTER, 30)) }
    var secure by remember { mutableStateOf(p.getBoolean(PREF_SECURE, true)) }
    var password by remember { mutableStateOf<String?>(null) } // "backup" | "restore:<uri>"
    var restoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var deleteAll by remember { mutableStateOf(false) }
    var exportOpen by remember { mutableStateOf(false) }
    val theme by model.themeMode.collectAsState()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        SubHeader("Settings", nav)
        Column(Modifier.padding(horizontal = 8.dp)) {
            Group("Appearance") {
                Line("Theme", "System follows your phone's light or dark setting.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to "System", "light" to "Light", "dark" to "Dark").forEach { (k, label) ->
                        Pick(selected = theme == k, onClick = { model.setTheme(k) }, label = label)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Group("Speech") {
                Line("Speak to text", if (engineReady) "Powered by TinyASR, built natively into AKS on this phone. Works 100% offline with no Google or cloud speech services."
                    else "Not available in this build. Voice notes still work.")
                if (engineReady) {
                    var lang by remember { mutableStateOf(p.getString(PREF_SPEECH_LANG, "hinglish") ?: "hinglish") }
                    Text("Speech language", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("hinglish" to "Hinglish", "en-IN" to "English", "hi-IN" to "हिन्दी").forEach { (k, label) ->
                            Pick(selected = lang == k, onClick = { lang = k; p.edit().putString(PREF_SPEECH_LANG, k).apply() }, label = label)
                        }
                    }
                    Text(when (lang) {
                        "hinglish" -> "Captures mixed Hindi + English: runs parallel Hindi & English streams with acoustic language arbitration."
                        "hi-IN" -> "Uses the bundled TinyASR Hindi model (Devanagari) for live speak-to-text and voice notes."
                        else -> "Uses the bundled TinyASR English model for live speak-to-text and voice notes."
                    },
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    if (lang == "hinglish") {
                        var roman by remember { mutableStateOf(p.getBoolean(PREF_HINGLISH_ROMAN, false)) }
                        Spacer(Modifier.height(12.dp))
                        Text("Hinglish script", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pick(selected = !roman, onClick = { roman = false; p.edit().putBoolean(PREF_HINGLISH_ROMAN, false).apply() }, label = "Devanagari + English")
                            Pick(selected = roman, onClick = { roman = true; p.edit().putBoolean(PREF_HINGLISH_ROMAN, true).apply() }, label = "Roman (aaj meeting)")
                        }
                        Text("Roman script is easier to edit with an English keyboard. Search works across both scripts.",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Line("Built-in TinyASR engine", if (engineReady) "English and Hindi TinyASR models, TinyLID language detection, Silero VAD and TinyPar are bundled inside AKS, so it never downloads anything."
                    else "Missing from this build, so saved voice notes can't be turned into text.")
            }
            Group("Storage") {
                Line("Recordings use ${AksModel.formatBytes(storage.audioBytes)}", "${AksModel.formatBytes(storage.freeBytes)} free on this phone. Turn recordings into text to free space.") {
                    TextButton(onClick = { nav.go(Route.Storage) }) { Text("Free up space") }
                }
            }
            Group("Export and backup") {
                Line("Export as a document", "Choose which entries, then PDF, Word or text. To read or share; not for restoring.") {
                    TextButton(onClick = { exportOpen = true }) { Text("Export") }
                }
                Line("Encrypted backup", "Everything, with recordings, locked with a password. The only way to move AKS to a new phone.") {
                    TextButton(onClick = { password = "backup" }) { Text("Create") }
                }
                Line("Restore a backup", "Bring back entries from a backup file. Works with backups from the earlier version too.") {
                    TextButton(onClick = { host.pickBackup { restoreUri = it; password = "restore" } }) { Text("Restore") }
                }
            }
            DailyGroup(host)
            ReminderGroup(model, host)
            Group("Your writing") {
                Line("Snapshot", "Streaks, days written, words and moods, worked out on this phone each time you look.") {
                    TextButton(onClick = { nav.go(Route.Insights) }) { Text("Open") }
                }
                Line("Search check", "Save questions with the entry each should find, and see how well Ask does. Stays on this phone.") {
                    TextButton(onClick = { nav.go(Route.Checks) }) { Text("Open") }
                }
            }
            Group("Help") {
                Line("How AKS works", "The short tour you saw on first launch.") { TextButton(onClick = { model.showTour(true) }) { Text("Show") } }
            }
            Group("Privacy") {
                Line("App lock", "Ask for fingerprint or screen lock when AKS opens.") {
                    Toggle(lock) { want -> host.setAppLock(want) { ok -> lock = ok && want; p.edit().putBoolean(PREF_LOCK, lock).apply() } }
                }
                if (lock) Text("Lock again after leaving AKS", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                if (lock) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Immediately", 30 to "30 seconds", 300 to "5 minutes").forEach { (s, label) ->
                        Pick(selected = lockAfter == s, onClick = { lockAfter = s; p.edit().putInt(PREF_LOCK_AFTER, s).apply() }, label = label)
                    }
                }
                Line("Hide from screenshots", "On by default. Blocks screenshots, screen recordings and app-switcher previews. Turn off if you want to take screenshots of your entries or snapshot.") {
                    Toggle(secure) { secure = it; p.edit().putBoolean(PREF_SECURE, it).apply(); host.setScreenProtection(it) }
                }
                Line("Privacy and terms", "What AKS stores, and what it never does.") { TextButton(onClick = { nav.go(Route.Privacy) }) { Text("Read") } }
            }
            Group("Delete") {
                Line("Delete everything", "All entries and recordings on this phone. This can't be undone.") {
                    TextButton(onClick = { deleteAll = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            }
            Text("AKS ${app.aks.journal.BuildConfig.VERSION_NAME} · No internet access. Nothing leaves this phone unless you export or share it.", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
        }
    }

    when (password) {
        "backup" -> PasswordDialog(create = true, onDismiss = { password = null }) { pw ->
            password = null; host.saveFile("AKS-Backup-${stamp()}.aksbackup", "application/octet-stream", model.backupWriter(pw))
        }
        "restore" -> PasswordDialog(create = false, onDismiss = { password = null; restoreUri = null }) { pw ->
            password = null; restoreUri?.let { model.restore(it, pw) }; restoreUri = null
        }
    }
    if (exportOpen) ExportJournalDialog(model, onDismiss = { exportOpen = false }) { list, f ->
        exportOpen = false
        host.saveFile("AKS-Journal-${stamp()}.$f", MIME.getValue(f), model.exportWriter(list, f))
    }
    if (deleteAll) DeleteAllDialog(onDismiss = { deleteAll = false }) { deleteAll = false; model.deleteEverything() }
}

/** Choose which entries to export, then the format. Exports are for reading and sharing; backups are for restoring. */
@Composable
private fun ExportJournalDialog(model: AksModel, onDismiss: () -> Unit, onExport: (List<app.aks.journal.Entry>, String) -> Unit) {
    val ctx = LocalContext.current
    val entries by model.entries.collectAsState()
    var scope by remember { mutableStateOf("all") }
    var format by remember { mutableStateOf("pdf") }
    val day = 86_400_000L
    val today = remember { Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis }
    var from by remember { mutableStateOf(today - 30 * day) }
    var to by remember { mutableStateOf(today) }
    val yearStart = remember { Calendar.getInstance().apply { timeInMillis = today; set(Calendar.DAY_OF_YEAR, 1) }.timeInMillis }
    val range = when (scope) {
        "7" -> (today - 6 * day) until (today + day)
        "30" -> (today - 29 * day) until (today + day)
        "year" -> yearStart until (today + day)
        "custom" -> from until (to + day)
        else -> Long.MIN_VALUE until Long.MAX_VALUE
    }
    val chosen = entries.filter { it.createdAt in range }.sortedBy { it.createdAt }
    fun pick(start: Long, set: (Long) -> Unit) {
        val c = Calendar.getInstance().apply { timeInMillis = start }
        android.app.DatePickerDialog(ctx, { _, y, m, d -> set(Calendar.getInstance().apply { clear(); set(y, m, d) }.timeInMillis) },
            c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
    }
    val fmt = DateFormat.getDateInstance(DateFormat.MEDIUM)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export entries") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Which entries?", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("all" to "All", "7" to "Last 7 days", "30" to "Last 30 days", "year" to "This year", "custom" to "Pick dates").forEach { (k, label) ->
                        Pick(selected = scope == k, onClick = { scope = k }, label = label)
                    }
                }
                if (scope == "custom") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuietButton(onClick = { pick(from) { from = minOf(it, to) } }) { Text("From ${fmt.format(Date(from))}") }
                    QuietButton(onClick = { pick(to) { to = maxOf(it, from) } }) { Text("To ${fmt.format(Date(to))}") }
                }
                Text("Format", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("pdf" to "PDF", "docx" to "Word", "txt" to "Text").forEach { (k, label) -> Pick(selected = format == k, onClick = { format = k }, label = label) }
                }
                Text(if (chosen.isEmpty()) "No entries in this range." else "${chosen.size} ${if (chosen.size == 1) "entry" else "entries"}. The file is not encrypted.",
                    style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(enabled = chosen.isNotEmpty(), onClick = { onExport(chosen, format) }) { Text("Export") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun stamp() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(Date())

@Composable
private fun DailyGroup(host: Host) {
    val ctx = LocalContext.current
    val d = remember { app.aks.journal.Daily.json(ctx) }
    var on by remember { mutableStateOf(d.optBoolean("enabled")) }
    var hour by remember { mutableStateOf(d.optInt("hour", 21)) }
    var minute by remember { mutableStateOf(d.optInt("minute", 30)) }
    fun apply() { runCatching { app.aks.journal.Daily.save(ctx, on, hour, minute) }; if (on) host.askNotifications() }
    Group("Daily reminder") {
        Line("Remind me to write", if (on) "Every day at %02d:%02d. Skipped on days you've already written.".format(hour, minute)
            else "Off. One quiet nudge a day, at a time you choose. It never shows what you wrote.") {
            Toggle(on) { on = it; apply() }
        }
        if (on) Line("Time", "%02d:%02d".format(hour, minute)) {
            TextButton(onClick = { TimePickerDialog(ctx, { _, h, m -> hour = h; minute = m; apply() }, hour, minute, true).show() }) { Text("Change") }
        }
    }
}

@Composable
private fun ReminderGroup(model: AksModel, host: Host) {
    val ctx = LocalContext.current
    val r = remember { ReminderScheduler.reminderJson(ctx) }
    var on by remember { mutableStateOf(r.optBoolean("enabled")) }
    var freq by remember { mutableStateOf(r.optString("frequency", "weekly")) }
    var weekday by remember { mutableStateOf(r.optInt("weekday", Calendar.SUNDAY)) }
    var hour by remember { mutableStateOf(r.optInt("hour", 20)) }
    var minute by remember { mutableStateOf(r.optInt("minute", 0)) }
    var next by remember { mutableStateOf(r.optLong("nextAt")) }
    fun apply() {
        runCatching { ReminderScheduler.save(ctx, on, freq, weekday, hour, minute) }
        next = ReminderScheduler.reminderJson(ctx).optLong("nextAt")
        if (on) host.askNotifications()
    }
    Group("Backup reminder") {
        Line("Remind me to back up", if (on && next > 0) "Next reminder: ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(next))}" else "Off. A gentle nudge to save a copy; nothing is ever exported by itself.") {
            Toggle(on) { on = it; apply() }
        }
        if (on) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("daily" to "Daily", "weekly" to "Weekly", "biweekly" to "Every 2 weeks").forEach { (f, label) ->
                    Pick(selected = freq == f, onClick = { freq = f; apply() }, label = label)
                }
            }
            if (freq != "daily") FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val names = DateFormatSymbols().shortWeekdays
                (Calendar.SUNDAY..Calendar.SATURDAY).forEach { d -> Pick(selected = weekday == d, onClick = { weekday = d; apply() }, label = names[d]) }
            }
            Line("Time", "%02d:%02d".format(hour, minute)) {
                TextButton(onClick = { TimePickerDialog(ctx, { _, h, m -> hour = h; minute = m; apply() }, hour, minute, true).show() }) { Text("Change") }
            }
        }
    }
}

@Composable
private fun PasswordDialog(create: Boolean, onDismiss: () -> Unit, onOk: (CharArray) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val error = when {
        a.isNotEmpty() && a.length < 8 -> "Use at least 8 characters."
        create && b.isNotEmpty() && a != b -> "Passwords don't match."
        else -> null
    }
    val ok = a.length in 8..128 && (!create || a == b)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (create) "Protect your backup" else "Unlock backup") },
        text = {
            Column {
                Text(if (create) "AKS can't recover this password. Without it, the backup can't be opened by anyone, including you."
                    else "Enter the password used when the backup was made.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                val opts = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
                OutlinedTextField(a, { a = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = opts)
                if (create) OutlinedTextField(b, { b = it }, label = { Text("Repeat password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = opts)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp)) }
            }
        },
        confirmButton = { TextButton(enabled = ok, onClick = { val pw = a.toCharArray(); a = ""; b = ""; onOk(pw) }) { Text(if (create) "Create backup" else "Restore") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun DeleteAllDialog(onDismiss: () -> Unit, onYes: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete everything?") },
        text = {
            Column {
                Text("Every entry and recording on this phone will be erased. Make a backup first if you might want them. Type DELETE to confirm.")
                OutlinedTextField(typed, { typed = it }, singleLine = true, modifier = Modifier.padding(top = 12.dp))
            }
        },
        confirmButton = { TextButton(enabled = typed.trim() == "DELETE", onClick = onYes) { Text("Delete everything", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Free space by turning voice notes into text. Recordings are only removed after their text is saved. */
@Composable
fun StorageScreen(model: AksModel, nav: Nav) {
    val entries by model.entries.collectAsState()
    val converting by model.converting.collectAsState()
    val engineReady by model.engineInstalledFlow.collectAsState()
    val storage = remember(entries) { model.storage() }
    val voiceOnly = entries.filter { it.hasAudio && it.body.isBlank() }.sortedByDescending { it.audioBytes }
    val both = entries.filter { it.hasAudio && it.body.isNotBlank() }.sortedByDescending { it.audioBytes }
    var confirmAll by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)) {
        item {
            SubHeader("Storage", nav)
            Column(Modifier.padding(horizontal = 8.dp)) {
                Text(AksModel.formatBytes(storage.audioBytes), style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = 12.dp))
                Text("used by recordings · ${AksModel.formatBytes(storage.freeBytes)} free on this phone", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Text("Text takes about 1% of the space audio does. Turning a recording into text keeps your words and frees the rest. Each recording is deleted only after its text is saved.",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                if (!engineReady) Notice("This build of AKS is missing its speech engine, so recordings can't be turned into text here.")
                else if (voiceOnly.isNotEmpty()) Button(onClick = { confirmAll = true }, enabled = converting.isEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)) {
                    Text("Turn all ${voiceOnly.size} into text and delete the audio")
                }
            }
        }
        if (voiceOnly.isNotEmpty()) item { Text("Recordings without text", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp, top = 28.dp, bottom = 4.dp)) }
        items(voiceOnly, key = { it.id }) { e -> StorageRow(e, converting[e.id], "Turn into text", engineReady, onOpen = { nav.go(Route.Open(e.id)) }, onCancel = { model.cancelTranscribe(e.id) }) { model.transcribe(e.id, removeAudio = true) } }
        if (both.isNotEmpty()) item { Text("Recordings that already have text", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp, top = 28.dp, bottom = 4.dp)) }
        items(both, key = { it.id }) { e -> StorageRow(e, null, "Delete audio", true, onOpen = { nav.go(Route.Open(e.id)) }, onCancel = {}) { model.removeAudio(e.id) } }
        if (voiceOnly.isEmpty() && both.isEmpty()) item { Text("No recordings on this phone.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp, 24.dp)) }
        item { Spacer(Modifier.height(32.dp)) }
    }
    if (confirmAll) Confirm("Turn all into text?",
        "AKS will turn ${voiceOnly.size} recordings into text on this phone and delete each recording once its text is saved. Recordings with no clear words are kept as they are. You can keep using AKS meanwhile.",
        "Turn all into text", onYes = { confirmAll = false; model.convertAllVoiceNotes() }, onNo = { confirmAll = false })
}

@Composable
private fun StorageRow(e: app.aks.journal.Entry, progress: Float?, action: String, enabled: Boolean, onOpen: () -> Unit, onCancel: () -> Unit, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 8.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(e.heading, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                Text("${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(e.createdAt))} · ${clock(e.audioMs)} · ${AksModel.formatBytes(e.audioBytes)}",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (progress == null) TextButton(onClick = onAction, enabled = enabled) { Text(action) }
            else TextButton(onClick = onCancel) { Text("Cancel") }
        }
        progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), color = MaterialTheme.colorScheme.tertiary) }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
fun PrivacyScreen(nav: Nav) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        SubHeader("Privacy and terms", nav)
        Column(Modifier.padding(horizontal = 8.dp)) {
            listOf(
                "Your journal stays on this phone" to "Entries live in an encrypted database and recordings in encrypted files, both in storage only AKS can read. The keys are held by Android's secure hardware. There is no account, no cloud sync, no analytics, no ads and no crash reporting.",
                "No internet access" to "AKS does not have Android's internet permission, so it cannot send or receive anything over the network. You can check this in the app's permissions. Everything it needs, including its speech engine and search model, is inside the app.",
                "Speech recognition" to "Speak to text and voice-note transcription run natively on this phone using TinyASR (no Google Speech, ML Kit, or cloud services). AKS keeps only the text, unless some words may be missing; then it keeps the recording too, so nothing you said is lost. Transcripts can contain mistakes. Your keyboard is a separate app with its own privacy rules.",
                "Ask, search and related entries" to "Searching by meaning uses a small model inside AKS that turns passages into numbers. Those numbers are stored in the same encrypted database as your entries. Answers are always your own words; nothing is generated.",
                "Snapshot and reminders" to "Your writing snapshot is worked out on this phone each time you open it; nothing about how you use AKS is recorded or sent. The daily reminder stores only the time you chose and the date of your latest entry, so it can stay quiet on days you've written.",
                "Sharing and copying" to "When you share or copy an entry, only its title and text go to the app you choose or to the clipboard. From there, that app's privacy rules apply. AKS never shares anything by itself.",
                "Reading aloud" to "AKS only uses text-to-speech voices installed on the phone that need no internet.",
                "Exports and backups" to "Exports are ordinary files saved where you choose; they are not encrypted. Backups are encrypted with your password (AES-256-GCM, PBKDF2 with 600,000 rounds). AKS cannot recover a forgotten password.",
                "Deleting" to "You can delete one entry, one recording, or everything. Deleted data cannot be recovered unless you have a backup. Android's own cloud backup is switched off for AKS.",
                "Not applicable" to "AKS has no website, cookies, payments, subscriptions, refunds, emails or user accounts, so policies for those do not apply. It is a personal tool and does not knowingly collect anyone's data, including children's.",
                "Open-source parts" to "Newsreader and IBM Plex Sans typefaces (SIL Open Font License). TinyASR speech models and engine by Telegram / dkaraush (Apache 2.0) with Silero VAD (MIT). potion-base-8M embedding model by MinishLab (MIT). SQLCipher (BSD-style licence).",
                "Terms" to "AKS is provided as is, without warranty. Keep a backup of anything you can't afford to lose.",
            ).forEach { (h, t) ->
                Text(h, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
                Text(t, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
