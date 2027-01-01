@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.aks.journal.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.aks.journal.AksModel
import app.aks.journal.DocumentExports
import app.aks.journal.Entry
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/** Read and write in one place. Changes save themselves a moment after you stop typing. */
@Composable
fun EntryScreen(model: AksModel, host: Host, nav: Nav, route: Route.Open) {
    val entries by model.entries.collectAsState()
    val converting by model.converting.collectAsState()
    val playing by model.playing.collectAsState()
    val engineReady by model.engineInstalledFlow.collectAsState()
    val draftId = remember { route.draft?.id ?: route.id }
    val saved = entries.firstOrNull { it.id == draftId }
    val base = saved ?: route.draft ?: run { LaunchedEffect(Unit) { nav.back() }; return }

    var title by remember(draftId) { mutableStateOf(base.title) }
    var body by remember(draftId) { mutableStateOf(base.body) }
    // When the stored text changes underneath us (a transcription landed), show it.
    var synced by remember(draftId) { mutableStateOf(base.body) }
    LaunchedEffect(saved?.body) {
        val stored = saved?.body ?: return@LaunchedEffect
        if (stored != synced && stored != body) body = stored
        synced = stored
    }
    var tags by remember(draftId) { mutableStateOf(base.tags.joinToString(", ")) }
    var mood by remember(draftId) { mutableIntStateOf(base.mood) }
    var menu by remember { mutableStateOf(false) }
    var exportOpen by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var tidy by remember { mutableStateOf<app.aks.journal.Cleanup.Result?>(null) }
    var shareAsk by remember { mutableStateOf<String?>(null) } // "share" | "copy" before the first time
    val meaningReady by model.meaningReady.collectAsState()
    val related by androidx.compose.runtime.produceState(initialValue = emptyList<Entry>(), draftId, meaningReady) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { model.related(draftId) }
    }
    /** Only what you wrote leaves: the title and text. No date, mood, tags or recording. */
    fun shareText() = listOf(title.trim(), body.trim()).filter(String::isNotEmpty).joinToString("\n\n")
    fun doShare(kind: String) {
        if (shareText().isBlank()) { model.notify("There's no text to share yet."); return }
        if (!model.prefs.getBoolean(PREF_SHARE_SEEN, false)) { shareAsk = kind; return }
        if (kind == "copy") host.copy(shareText()) else host.share(title.trim(), shareText())
    }

    fun current(): Entry = (model.entry(draftId) ?: base).copy(
        title = title.trim(), body = body, mood = mood,
        tags = tags.split(',').map(String::trim).filter(String::isNotEmpty).distinct().take(20),
    )
    val latest by rememberUpdatedState(::current)
    LaunchedEffect(title, body, tags, mood) {
        delay(600)
        val e = latest()
        if (e.title != base.title || e.body != base.body || e.mood != base.mood || e.tags != base.tags) model.save(e)
    }
    DisposableEffect(draftId) { onDispose { model.stopSpeaking(); val e = latest(); if (saved != null || !e.isEmpty) model.save(e) } }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text(DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT).format(Date(base.createdAt)),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (model.canSpeakToText) {
                IconButton(onClick = {
                    val e = current()
                    if (saved != null || !e.isEmpty) model.save(e)
                    host.withMicrophone {
                        model.startSpeakToText(appendToEntryId = draftId)
                        if (model.capture.value != null) nav.go(Route.Capture)
                    }
                }) { Icon(Icons.Outlined.Mic, contentDescription = "Speak to add text") }
            }
            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Share…") }, onClick = { menu = false; doShare("share") })
                DropdownMenuItem(text = { Text("Copy text") }, onClick = { menu = false; doShare("copy") })
                DropdownMenuItem(text = { Text("Tidy up text") }, onClick = {
                    menu = false
                    val r = model.tidy(body)
                    if (r.changed) tidy = r else model.notify("Nothing to tidy. The text already looks clean.")
                })
                DropdownMenuItem(text = { Text("Read aloud") }, onClick = { menu = false; model.readAloud("$title. $body") })
                DropdownMenuItem(text = { Text("Export") }, onClick = { menu = false; exportOpen = true })
                DropdownMenuItem(text = { Text("Delete", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; confirm = "delete" })
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            if (base.fromVoice) Text("Typed from your voice. Check for misheard words.",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(8.dp))
            Bare(title, { title = it }, "Title", MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            if (base.hasAudio) AudioCard(
                e = base, playing = playing == base.id, progress = converting[base.id], engineReady = engineReady,
                defaultLang = model.prefs.getString(PREF_SPEECH_LANG, app.aks.journal.SpeechLanguages.HINGLISH) ?: app.aks.journal.SpeechLanguages.HINGLISH,
                onPlay = { model.togglePlay(base.id) },
                onConvert = { remove, lang -> model.transcribe(base.id, remove, lang) },
                onCancel = { model.cancelTranscribe(base.id) },
                onRemove = { confirm = "audio" },
            )
            Spacer(Modifier.height(8.dp))
            Bare(body, { body = it }, if (base.hasAudio) "Add your own note (optional)" else "Start writing. It saves as you type.", MaterialTheme.typography.bodyLarge, minLines = 8)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 12.dp))
            Text("Mood", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MOODS.forEachIndexed { i, name ->
                    Pick(selected = mood == i + 1, onClick = { mood = if (mood == i + 1) 0 else i + 1 }, label = name)
                }
            }
            Spacer(Modifier.height(20.dp))
            Text("Tags", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Bare(tags, { tags = it }, "work, family, ideas", MaterialTheme.typography.bodyMedium)
            if (related.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
                Text("You wrote something similar", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp))
                related.forEach { r -> EntryRow(r, showYear = true) { nav.go(Route.Open(r.id)) } }
            }
            Spacer(Modifier.height(40.dp))
        }
    }

    if (exportOpen) ExportDialog(
        hasAudio = base.hasAudio, onDismiss = { exportOpen = false },
        onPick = { format ->
            exportOpen = false
            val e = current(); model.save(e)
            val name = DocumentExports.safeName(e.heading, "aks-entry")
            if (format == "audio") host.saveFile("$name.${if (base.audioMime == "audio/webm") "webm" else if (base.audioMime == "audio/wav") "wav" else "m4a"}", base.audioMime.ifBlank { "audio/mp4" }, model.audioWriter(base.id))
            else host.saveFile("$name.$format", MIME.getValue(format), model.exportWriter(listOf(e), format))
        },
    )
    tidy?.let { r ->
        AlertDialog(
            onDismissRequest = { tidy = null },
            title = { Text("Tidy up this text?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    r.changes.forEach { Text("· $it", style = MaterialTheme.typography.bodyMedium) }
                    Spacer(Modifier.height(12.dp))
                    Text("Preview", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(r.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Your words are not changed, only spacing, filler sounds and capitals. Hindi and Hinglish stay as you said them.",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = { body = r.text; tidy = null }) { Text("Use this") } },
            dismissButton = { TextButton(onClick = { tidy = null }) { Text("Keep mine") } },
        )
    }
    shareAsk?.let { kind ->
        AlertDialog(
            onDismissRequest = { shareAsk = null },
            title = { Text(if (kind == "copy") "Copy this entry?" else "Share this entry?") },
            text = { Text(if (kind == "copy") "The text goes to your phone's clipboard, where your keyboard and other apps may be able to read it. AKS marks it private, but can't control what they do."
                else "The text will leave AKS and go to the app you pick, like ChatGPT, Claude or WhatsApp. From there, that app's privacy rules apply. Only the title and text are sent: no date, mood, tags or recording.") },
            confirmButton = { TextButton(onClick = {
                model.prefs.edit().putBoolean(PREF_SHARE_SEEN, true).apply(); shareAsk = null; doShare(kind)
            }) { Text(if (kind == "copy") "Copy" else "Continue") } },
            dismissButton = { TextButton(onClick = { shareAsk = null }) { Text("Cancel") } },
        )
    }
    when (confirm) {
        "delete" -> Confirm("Delete this entry?", "It will be removed from this phone, with any recording. This can't be undone.", "Delete",
            onYes = { confirm = null; model.delete(base.id); nav.back() }, onNo = { confirm = null })
        "audio" -> Confirm("Delete the recording?", "Any text in this entry stays. Only the audio is deleted, for good.", "Delete audio",
            onYes = { confirm = null; model.removeAudio(base.id) }, onNo = { confirm = null })
    }
}

const val PREF_SHARE_SEEN = "share_notice_seen"

val MIME = mapOf("pdf" to "application/pdf", "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "txt" to "text/plain")

@Composable
private fun AudioCard(
    e: Entry,
    playing: Boolean,
    progress: Float?,
    engineReady: Boolean,
    defaultLang: String,
    onPlay: () -> Unit,
    onConvert: (Boolean, String) -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
) {
    var chosenLang by remember(e.id, defaultLang) { mutableStateOf(defaultLang) }
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = onPlay) { Icon(if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow, contentDescription = if (playing) "Stop" else "Play") }
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text("Voice note · ${clock(e.audioMs)}", style = MaterialTheme.typography.titleSmall)
                    Text(AksModel.formatBytes(e.audioBytes) + " on this phone", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (progress != null) {
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Turning your voice into text, on this phone…", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = onCancel) { Text("Cancel") }
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.tertiary)
            } else {
                if (!engineReady) Text("This build of AKS is missing its offline speech engine, so it can't turn recordings into text.", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
                if (engineReady) {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("hinglish" to "Hinglish", "en-IN" to "English", "hi-IN" to "हिन्दी").forEach { (k, label) ->
                            Pick(selected = chosenLang == k, onClick = { chosenLang = k }, label = label)
                        }
                    }
                }
                FlowRow(Modifier.padding(top = 4.dp)) {
                    if (engineReady) TextButton(onClick = { onConvert(false, chosenLang) }) { Text("Turn into text") }
                    if (engineReady) TextButton(onClick = { onConvert(true, chosenLang) }) { Text("Turn into text, delete audio") }
                    TextButton(onClick = onRemove) { Text("Delete audio", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

/** A borderless field whose text lines up exactly with the labels around it (no inner padding). */
@Composable
fun Bare(value: String, onChange: (String) -> Unit, hint: String, style: TextStyle, minLines: Int = 1) {
    val color = MaterialTheme.colorScheme.onSurface
    BasicTextField(
        value = value, onValueChange = onChange, textStyle = style.copy(color = color), minLines = minLines,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.tertiary), modifier = Modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(hint, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
                inner()
            }
        },
    )
}

@Composable
fun ExportDialog(hasAudio: Boolean, onDismiss: () -> Unit, onPick: (String) -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Export this entry") },
    text = {
        Column {
            Text("Pick a format. Android then asks where to save it. Exported files are not encrypted, so keep them somewhere safe.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            listOf("pdf" to "PDF document", "docx" to "Word document", "txt" to "Plain text").forEach { (f, label) -> TextButton(onClick = { onPick(f) }) { Text(label) } }
            if (hasAudio) TextButton(onClick = { onPick("audio") }) { Text("The recording (audio file)") }
        }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
)

@Composable
fun Confirm(title: String, text: String, yes: String, onYes: () -> Unit, onNo: () -> Unit) = AlertDialog(
    onDismissRequest = onNo, title = { Text(title) }, text = { Text(text) },
    confirmButton = { TextButton(onClick = onYes) { Text(yes, color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(onClick = onNo) { Text("Cancel") } },
)
