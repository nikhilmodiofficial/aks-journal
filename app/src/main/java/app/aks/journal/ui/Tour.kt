package app.aks.journal.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

private data class Step(val title: String, val lines: List<Pair<ImageVector, String>>)

private val STEPS = listOf(
    Step("A journal only you can read.", listOf(
        Icons.Outlined.Lock to "Everything stays on this phone, encrypted. No account, no cloud, no ads.",
        Icons.Outlined.Shield to "Turn on App lock in Settings to ask for your fingerprint when AKS opens.",
        Icons.Outlined.Shield to "Screenshots are blocked by default for privacy — you can change this anytime in Settings › Privacy.",
    )),
    Step("Three ways to capture a thought.", listOf(
        Icons.Filled.Mic to "Voice note records your voice. Turn it into text whenever you like.",
        Icons.Outlined.RecordVoiceOver to "Speak to text: you talk, AKS types. Only the words are saved.",
        Icons.Outlined.Edit to "Write gives you a blank page that saves as you type.",
    )),
    Step("Find anything later.", listOf(
        Icons.Outlined.Search to "Ask your journal in plain words: 'kal', 'last week', 'board meeting'. AKS shows only what you wrote.",
        Icons.Filled.Mic to "Recordings take space. Settings › Storage turns them into text and frees it up.",
    )),
    Step("Keep a copy somewhere safe.", listOf(
        Icons.Outlined.Lock to "Your journal lives only here. If this phone is lost, so is the journal.",
        Icons.Outlined.Shield to "Make an encrypted backup from Settings now and then, or turn on a backup reminder.",
    )),
)

/** First-run tour: four short pages, skippable, and reachable again from Settings › Help. */
@Composable
fun Tour(onDone: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = page > 0) { page-- }
    val step = STEPS[page]
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 28.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("AKS", style = MaterialTheme.typography.titleMedium.copy(letterSpacing = MaterialTheme.typography.labelSmall.letterSpacing * 4), modifier = Modifier.weight(1f))
            if (page < STEPS.lastIndex) TextButton(onClick = onDone) { Text("Skip") }
        }
        Spacer(Modifier.weight(1f))
        Text(step.title, style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(28.dp))
        step.lines.forEach { (icon, text) ->
            Row(Modifier.padding(bottom = 18.dp)) {
                Icon(icon, null, tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp).padding(top = 2.dp))
                Spacer(Modifier.width(14.dp))
                Text(text, style = MaterialTheme.typography.bodyLarge)
            }
        }
        Spacer(Modifier.weight(1.4f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                STEPS.indices.forEach { i -> Dot(if (i == page) c.onSurface else c.outlineVariant, 7) }
            }
            Surface(onClick = { if (page < STEPS.lastIndex) page++ else onDone() }, shape = MaterialTheme.shapes.small, color = c.primary, contentColor = c.onPrimary) {
                Text(if (page < STEPS.lastIndex) "Next" else "Start", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 28.dp, vertical = 14.dp))
            }
        }
    }
}
