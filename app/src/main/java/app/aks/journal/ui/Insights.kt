package app.aks.journal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.aks.journal.AksModel
import app.aks.journal.Insights
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** Your writing at a glance, worked out on this phone each time you open it. */
@Composable
fun InsightsScreen(model: AksModel, host: Host, nav: Nav) {
    val entries by model.entries.collectAsState()
    val s = remember(entries) { model.snapshot() }
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        SubHeader("Your writing", nav)
        Column(Modifier.padding(horizontal = 8.dp)) {
            Text("Worked out on this phone from your entries. AKS records nothing about how you use it.",
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 20.dp))
            if (s.entries == 0) {
                Notice("Your snapshot appears after your first entry.")
                return@Column
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stat("${s.currentStreak}", "day streak", Modifier.weight(1f))
                Stat("${s.daysWritten30}/30", "days written", Modifier.weight(1f))
                Stat("${s.longestStreak}", "longest streak", Modifier.weight(1f))
            }
            Spacer(Modifier.height(24.dp))
            Text("Days written, last 8 weeks", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().height(96.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                s.weeks.forEachIndexed { i, days ->
                    Column(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = "${8 - i} weeks ago: $days of 7 days" },
                        verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$days", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                        Box(Modifier.fillMaxWidth().height((4 + days * 10).dp).background(if (i == 7) c.tertiary else c.outline, MaterialTheme.shapes.small))
                    }
                }
            }
            Text("This week is on the right.", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(20.dp)); HorizontalDivider(color = c.outlineVariant)
            Fact("Entries", "${s.entries} in all, ${s.entries30} in the last 30 days")
            Fact("Words", "${s.words} in all, ${s.words30} in the last 30 days. About ${s.averageWords} per entry.")
            s.favouriteTime?.let { Fact("You usually write", it.lowercase()) }
            Fact("Spoken", "${s.voiceShare}% of entries started as your voice")
            if (s.moods30.sum() > 0) Fact("Moods, last 30 days", MOODS.indices.filter { s.moods30[it] > 0 }.joinToString("  ·  ") { "${MOODS[it]} ${s.moods30[it]}" })
            if (s.topTags.isNotEmpty()) Fact("Most used tags", s.topTags.joinToString("  ·  ") { "${it.first} ${it.second}" })
            s.firstEntry?.let { Fact("Writing since", DateFormat.getDateInstance(DateFormat.LONG).format(Date(it))) }
            Spacer(Modifier.height(20.dp))
            QuietButton(onClick = { host.share("My journaling", Insights.shareText(s)) }) { Text("Share these numbers") }
            Text("Shares only the numbers above, never a word you wrote.", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, bottom = 32.dp))
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.headlineMedium)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Fact(title: String, detail: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(detail, style = MaterialTheme.typography.bodyMedium)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

/**
 * Search check: your own questions, each with the entry it should find. AKS scores how often that
 * entry is in the top three, with words only and with words + meaning. Everything stays on the phone.
 */
@Composable
fun ChecksScreen(model: AksModel, nav: Nav) {
    val entries by model.entries.collectAsState()
    var version by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    var run by remember { mutableIntStateOf(0) }
    val cases by produceState(initialValue = emptyList<Triple<Long, String, String>>(), version, entries) {
        value = withContext(Dispatchers.IO) { model.checks() }
    }
    val result by produceState<AksModel.CheckResult?>(initialValue = null, run) {
        value = if (run == 0) null else withContext(Dispatchers.IO) { model.runChecks() }
    }
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        SubHeader("Search check", nav)
        Column(Modifier.padding(horizontal = 8.dp)) {
            Text("Write a question the way you'd ask it, then pick the entry it should find. Ten to fifty questions give a fair score. They are saved in your encrypted journal and never leave this phone.",
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuietButton(onClick = { adding = true }, enabled = entries.isNotEmpty()) { Text("Add a question") }
                QuietButton(onClick = { run++ }, enabled = cases.isNotEmpty()) { Text("Run the check") }
            }
            result?.let { r ->
                Spacer(Modifier.height(16.dp))
                Notice("Right entry in the top 3: words only ${r.wordsTop3} of ${r.cases} (${pct(r.wordsTop3, r.cases)}), words + meaning ${r.hybridTop3} of ${r.cases} (${pct(r.hybridTop3, r.cases)}).")
                if (r.misses.isNotEmpty()) Text("Missed: " + r.misses.joinToString("; "), style = MaterialTheme.typography.labelMedium,
                    color = c.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height(16.dp))
            val byId = entries.associateBy { it.id }
            cases.forEach { (id, q, entryId) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(q, style = MaterialTheme.typography.bodyMedium)
                        Text("→ " + (byId[entryId]?.heading ?: "deleted entry"), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { model.deleteCheck(id) { version++ } }) { Text("Remove") }
                }
                HorizontalDivider(color = c.outlineVariant)
            }
            Spacer(Modifier.height(32.dp))
        }
    }
    if (adding) AddCheckDialog(model, onDismiss = { adding = false }) { q, id -> adding = false; model.addCheck(q, id) { version++ } }
}

private fun pct(n: Int, of: Int) = if (of == 0) "–" else "${n * 100 / of}%"

@Composable
private fun AddCheckDialog(model: AksModel, onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    val entries by model.entries.collectAsState()
    var question by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<String?>(null) }
    val shown = entries.filter { filter.isBlank() || it.heading.contains(filter, true) || it.body.contains(filter, true) }.take(30)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a question") },
        text = {
            Column {
                SearchField(question, { question = it }, "e.g. when did I feel stuck at work")
                Spacer(Modifier.height(12.dp))
                Text("Which entry should it find?", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                SearchField(filter, { filter = it }, "Filter entries")
                Column(Modifier.height(220.dp).verticalScroll(rememberScrollState())) {
                    shown.forEach { e ->
                        val sel = picked == e.id
                        Row(Modifier.fillMaxWidth().clickable { picked = e.id }
                            .background(if (sel) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                            .padding(vertical = 8.dp, horizontal = 6.dp)) {
                            Text(DateFormat.getDateInstance(DateFormat.SHORT).format(Date(e.createdAt)), style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(80.dp))
                            Text(e.heading, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = question.isNotBlank() && picked != null, onClick = { onAdd(question.trim(), picked!!) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
