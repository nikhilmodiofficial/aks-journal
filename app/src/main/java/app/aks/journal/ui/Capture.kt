package app.aks.journal.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aks.journal.AksModel
import app.aks.journal.CaptureMode
import kotlinx.coroutines.delay

/** One screen for both capture modes: a timer, a quiet level meter, pause/resume, live words when speaking to text. */
@Composable
fun CaptureScreen(model: AksModel, nav: Nav) {
    val cap by model.capture.collectAsState()
    var elapsed by remember { mutableLongStateOf(0L) }
    var level by remember { mutableFloatStateOf(0f) }
    val bars = remember { mutableStateListOf<Float>().apply { repeat(28) { add(0f) } } }
    var confirmDiscard by remember { mutableStateOf(false) }
    val current = cap
    LaunchedEffect(current == null) { if (current == null) nav.back() }
    LaunchedEffect(Unit) {
        while (true) {
            val c = model.capture.value ?: break
            val now = if (c.paused && c.pausedAtMs > 0L) c.pausedAtMs else System.currentTimeMillis()
            elapsed = (now - c.startedAt - c.totalPausedMs).coerceAtLeast(0L)
            level = if (c.paused) 0f else model.level
            bars.removeAt(0); bars.add(level)
            delay(120)
        }
    }
    if (current == null) return
    val voice = current.mode == CaptureMode.Voice
    val appending = current.appendToEntryId != null
    val headerTitle = when {
        voice -> "Voice note"
        appending -> "Continue speaking"
        else -> "Speak to text"
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(headerTitle, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { confirmDiscard = true }, enabled = !current.saving) { Icon(Icons.Outlined.Close, contentDescription = "Discard") }
        }
        Spacer(Modifier.height(32.dp))
        Text(clock(elapsed), style = MaterialTheme.typography.displaySmall, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            bars.forEach { v ->
                val h by animateFloatAsState(4f + v * 44f, label = "bar")
                Box(Modifier.width(3.dp).height(h.dp).background(MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(2.dp)))
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.align(Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (current.warming) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.tertiary)
            }
            Text(current.engine, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (current.warming) {
            Spacer(Modifier.height(4.dp))
            Text("Your voice is already being recorded.", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
        Spacer(Modifier.height(24.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (voice) {
                Text(if (current.paused) "Paused. Tap Resume whenever you're ready to continue."
                    else "Recording. Speak naturally; tap Stop when you're done. You can turn this into text later.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val words = listOf(current.text, current.partial).filter { it.isNotBlank() }.joinToString(" ")
                val placeholder = when {
                    current.paused -> "Paused. Tap Resume to keep speaking."
                    current.warming -> "Warming up offline speech engine… Start talking; nothing you say will be lost."
                    else -> "Start talking. Your words appear here as AKS hears them."
                }
                Text(words.ifBlank { placeholder },
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (words.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.verticalScroll(rememberScrollState()))
            }
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (current.saving) {
                CircularProgressIndicator(Modifier.size(40.dp), color = MaterialTheme.colorScheme.tertiary)
                Spacer(Modifier.height(10.dp)); Text("Saving…", style = MaterialTheme.typography.bodyMedium)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val pauseLabel = if (current.paused) "Resume" else "Pause"
                        Surface(
                            onClick = { model.togglePauseCapture() },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(64.dp).semantics { contentDescription = pauseLabel },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(if (current.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(28.dp))
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(pauseLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val stopLabel = if (appending) "Stop and add" else "Stop and save"
                        Surface(
                            onClick = { model.stopCapture { id -> if (appending) nav.back() else nav.replace(Route.Open(id)) } },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(80.dp).semantics { contentDescription = stopLabel },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Stop, null, tint = MaterialTheme.colorScheme.onTertiary, modifier = Modifier.size(32.dp))
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(stopLabel, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text("Throw this away?") },
        text = { Text("Nothing you just recorded will be saved.") },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; model.discardCapture() }) { Text("Throw away", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep recording") } },
    )
}
