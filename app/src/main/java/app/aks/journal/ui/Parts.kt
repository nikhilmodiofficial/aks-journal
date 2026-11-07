package app.aks.journal.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/*
 * AKS's own small set of controls. Stock Material buttons, chips and the tab bar made the app
 * read as "default Android"; these keep one shape (8 dp), hairline borders and quiet ink fills.
 */

/** A secondary action: hairline border, ink text. */
@Composable
fun QuietButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    Surface(
        onClick = onClick, enabled = enabled, modifier = modifier, shape = MaterialTheme.shapes.small, color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.4f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Row(Modifier.padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.labelLarge) { content() }
            }
        }
    }

/** One choice in a set (mood, frequency, lock delay). Selected = filled ink. */
@Composable
fun Pick(selected: Boolean, onClick: () -> Unit, label: String) {
    val c = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, shape = MaterialTheme.shapes.small,
        color = if (selected) c.primary else Color.Transparent, contentColor = if (selected) c.onPrimary else c.onSurface,
        border = if (selected) null else BorderStroke(1.dp, c.outlineVariant),
        modifier = Modifier.semantics { this.selected = selected; role = Role.Tab },
    ) { Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) }
}

/** The bottom tabs: a hairline, three quiet labels, and a small accent dot under the current one. */
@Composable
fun AksTabs(items: List<Triple<Route, String, ImageVector>>, current: Route, onPick: (Route) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
        HorizontalDivider(color = c.outlineVariant)
        Row(Modifier.fillMaxWidth().height(64.dp)) {
            items.forEach { (route, label, icon) ->
                val on = route == current
                Surface(onClick = { onPick(route) }, color = Color.Transparent, modifier = Modifier.weight(1f).height(64.dp)
                    .semantics { selected = on; role = Role.Tab }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(icon, null, tint = if (on) c.onSurface else c.onSurfaceVariant, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.height(4.dp))
                        Text(label, style = MaterialTheme.typography.labelMedium, color = if (on) c.onSurface else c.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.size(4.dp).then(if (on) Modifier.semantics { } else Modifier)) {
                            if (on) Dot(c.tertiary, 4)
                        }
                    }
                }
            }
        }
    }
}

/** The privacy promise, stated where you can see it. */
@Composable
fun PrivacyLine(locked: Boolean, modifier: Modifier = Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Lock, null, tint = muted, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (locked) "On this phone only  ·  Encrypted  ·  App lock on" else "On this phone only  ·  Encrypted  ·  Offline",
            style = MaterialTheme.typography.labelMedium, color = muted)
    }
}
