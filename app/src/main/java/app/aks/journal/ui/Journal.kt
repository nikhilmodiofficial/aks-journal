@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.aks.journal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import app.aks.journal.AksModel
import app.aks.journal.Search
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Date

@Composable
fun JournalScreen(model: AksModel, nav: Nav) {
    val entries by model.entries.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var month by rememberSaveable { mutableIntStateOf(0) } // months back from now
    var day by rememberSaveable { mutableStateOf<Int?>(null) }
    val cal = remember(month) { Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, -month) } }
    val daysWithEntries = remember(entries, month) {
        entries.mapNotNull { e -> Calendar.getInstance().apply { timeInMillis = e.createdAt }
            .takeIf { it.get(Calendar.YEAR) == cal.get(Calendar.YEAR) && it.get(Calendar.MONTH) == cal.get(Calendar.MONTH) }
            ?.get(Calendar.DAY_OF_MONTH) }.toSet()
    }
    val hits by produceState(initialValue = emptyList<Search.Hit>(), query, entries) {
        if (query.isBlank()) { value = emptyList(); return@produceState }
        delay(200); value = withContext(Dispatchers.IO) { model.find(query) }
    }
    val shown = when {
        query.isNotBlank() -> hits.map { it.entry }
        day != null -> entries.filter { e -> Calendar.getInstance().apply { timeInMillis = e.createdAt }.let {
            it.get(Calendar.YEAR) == cal.get(Calendar.YEAR) && it.get(Calendar.MONTH) == cal.get(Calendar.MONTH) && it.get(Calendar.DAY_OF_MONTH) == day } }
        else -> entries
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding) {
        item { Header(nav); Text("Journal", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp, bottom = 16.dp)) }
        item { SearchField(query, { query = it; day = null }, "Search, or try 'last week'") }
        if (query.isBlank()) item {
            MonthGrid(cal, daysWithEntries, day, onDay = { day = if (day == it) null else it },
                onPrev = { month++; day = null }, onNext = { if (month > 0) { month--; day = null } }, canNext = month > 0)
        }
        item {
            val label = when { query.isNotBlank() -> "${shown.size} found"; day != null -> "${shown.size} on this day"; else -> "${entries.size} entries" }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (day != null) TextButton(onClick = { day = null }) { Text("Show all") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        items(shown, key = { it.id }) { EntryRow(it) { nav.go(Route.Open(it.id)) } }
        if (shown.isEmpty()) item { Text(if (query.isBlank()) "No entries yet. Add your first from Today." else "No entries match. Try a shorter word.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 20.dp)) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun MonthGrid(cal: Calendar, marked: Set<Int>, selected: Int?, onDay: (Int) -> Unit, onPrev: () -> Unit, onNext: () -> Unit, canNext: Boolean) {
    val title = DateFormatSymbols().months[cal.get(Calendar.MONTH)] + " " + cal.get(Calendar.YEAR)
    val first = (cal.get(Calendar.DAY_OF_WEEK) - cal.firstDayOfWeek + 7) % 7
    val days = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val today = Calendar.getInstance()
    val isThisMonth = today.get(Calendar.YEAR) == cal.get(Calendar.YEAR) && today.get(Calendar.MONTH) == cal.get(Calendar.MONTH)
    val weekdays = DateFormatSymbols().shortWeekdays
    Column(Modifier.padding(vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onPrev) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month") }
            IconButton(onClick = onNext, enabled = canNext) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month") }
        }
        Row(Modifier.fillMaxWidth()) {
            (0 until 7).forEach { i ->
                Text(weekdays[(cal.firstDayOfWeek - 1 + i) % 7 + 1].take(2), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        (0 until (first + days + 6) / 7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                (0 until 7).forEach { col ->
                    val d = week * 7 + col - first + 1
                    Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                        if (d in 1..days) {
                            val isSel = selected == d
                            val ring = if (isThisMonth && today.get(Calendar.DAY_OF_MONTH) == d) Modifier.border(1.dp, MaterialTheme.colorScheme.outline, CircleShape) else Modifier
                            Column(
                                Modifier.fillMaxSize().padding(3.dp).then(ring)
                                    .background(if (isSel) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent, CircleShape)
                                    .clickable(enabled = d in marked) { onDay(d) }
                                    .semantics { contentDescription = "$d" + if (d in marked) ", has entries" else "" },
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                            ) {
                                Text("$d", style = MaterialTheme.typography.bodyMedium,
                                    color = if (d in marked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                                Dot(if (d in marked) MaterialTheme.colorScheme.tertiary else androidx.compose.ui.graphics.Color.Transparent, 4)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, hint: String) = OutlinedTextField(
    value = value, onValueChange = onChange, singleLine = true, modifier = Modifier.fillMaxWidth(),
    textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp),
    placeholder = { Text(hint, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
    trailingIcon = { if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Outlined.Close, contentDescription = "Clear") } },
    shape = MaterialTheme.shapes.medium,
    colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant, focusedBorderColor = MaterialTheme.colorScheme.outline),
)

/** Ask: answers are always your own dated passages. Nothing is generated, so nothing is invented. */
@Composable
fun AskScreen(model: AksModel, nav: Nav) {
    val entries by model.entries.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val hits by produceState(initialValue = emptyList<Search.Hit>(), query, entries) {
        if (query.isBlank()) { value = emptyList(); return@produceState }
        delay(250); value = withContext(Dispatchers.IO) { model.find(query) }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ScreenPadding) {
        item {
            Header(nav)
            Text("Ask your journal", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp))
            Text("Ask in your own words, like 'when did I feel stuck at work' or 'pichhle hafte family'. AKS shows only what you wrote, with the closest sentence marked. It never makes anything up.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
            SearchField(query, { query = it }, "e.g. kaam, last week, March")
            if (query.isBlank()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 14.dp)) {
                listOf("Last week", "Last month", "Kal", "Work", "Family", "Pichhle mahine").forEach { s -> Pick(selected = false, onClick = { query = s }, label = s) }
            }
        }
        if (query.isNotBlank()) item {
            Text(if (hits.isEmpty()) "Nothing found. Try one simpler word." else "${hits.size} entries", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
        }
        items(hits, key = { it.entry.id }) { hit -> EvidenceCard(hit) { nav.go(Route.Open(hit.entry.id)) } }
        item { Spacer(Modifier.height(24.dp)) }
    }
}


/** One answer: when you wrote it, why it matched, and your own words with the closest sentence marked. */
@Composable
fun EvidenceCard(hit: Search.Hit, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val why = when (hit.why) { "both" -> "Your words, close in meaning"; "meaning" -> "Close in meaning"; "date" -> "From that time"; else -> "Your words" }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp)) {
        Text("${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(hit.entry.createdAt))}  ·  $why",
            style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
        Text(hit.entry.heading, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (hit.snippet.isNotBlank()) {
            val text = androidx.compose.ui.text.buildAnnotatedString {
                append(hit.snippet)
                hit.highlight?.takeIf { it.first >= 0 && it.last < hit.snippet.length }?.let { r ->
                    addStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        background = c.tertiary.copy(alpha = 0.14f)), r.first, r.last + 1)
                }
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        }
    }
    HorizontalDivider(color = c.outlineVariant)
}
