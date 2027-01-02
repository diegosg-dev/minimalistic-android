package app.lessphone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lessphone.R
import app.lessphone.core.AppItem
import app.lessphone.core.search
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** A minute of the day as the phone writes times. */
@Composable
fun minuteTime(minute: Int): String {
    val config = LocalConfiguration.current
    val context = LocalContext.current
    val formatter = remember(config, context) {
        val locale = config.locales[0]
        val pattern = if (android.text.format.DateFormat.is24HourFormat(context)) "H:mm" else "h:mm a"
        DateTimeFormatter.ofPattern(pattern, locale)
    }
    val safe = minute.mod(DAY)
    return LocalTime.of(safe / 60, safe % 60).format(formatter)
}

/** Big, forgiving steps instead of a keyboard or a fiddly wheel. */
@Composable
fun TimeForm(title: String, minute: Int, onChange: (Int) -> Unit, onRemove: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Label(title, Modifier.padding(vertical = 8.dp), size = 15.sp, color = Ink.dim)
        Label(minuteTime(minute), Modifier.padding(vertical = 6.dp), size = 48.sp, weight = FontWeight.Light, tabular = true)
        for ((label, step) in listOf(stringResource(R.string.hour) to 60, stringResource(R.string.minutes_label) to 5)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = Grid.edge, vertical = 5.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                val less = stringResource(R.string.earlier, label)
                val more = stringResource(R.string.later, label)
                OutlineButton("−", Modifier.weight(1f).semantics { contentDescription = less }) { onChange((minute - step + DAY) % DAY) }
                Label(label, Modifier.weight(1f), size = 15.sp, color = Ink.dim, align = androidx.compose.ui.text.style.TextAlign.Center)
                OutlineButton("+", Modifier.weight(1f).semantics { contentDescription = more }) { onChange((minute + step) % DAY) }
            }
        }
        if (onRemove != null) MenuRow(stringResource(R.string.remove), onClick = onRemove)
    }
}

private const val DAY = 24 * 60

/** Choosing several apps, by whatever [chosen] says. */
@Composable
fun PickAppsPage(title: String, note: String?, apps: List<AppItem>, chosen: (AppItem) -> Boolean, room: Boolean, onToggle: (AppItem) -> Unit, onBack: () -> Unit, extra: Pair<String, () -> Unit>? = null, onDone: (() -> Unit)? = null) {
    val field = rememberTextFieldState()
    val found = remember(apps, field.wanted) { search(apps, field.wanted) }
    ListPage(title, onBack, note, onDone, field) {
        if (extra != null && field.wanted.isEmpty()) item(key = "extra") { ActionRow(extra.first, onClick = extra.second) }
        items(found, key = { it.id }) { app ->
            val on = chosen(app)
            PickRow(app.name, on, enabled = on || room) { onToggle(app) }
        }
        if (found.isEmpty()) item { Note(stringResource(R.string.no_match)) }
    }
}

@Composable
fun MenuRow(label: String, enabled: Boolean = true, onClick: () -> Unit) = Box(
    Modifier.fillMaxWidth().heightIn(min = 50.dp).quietClick(enabled, onClick = onClick).padding(horizontal = Grid.edge),
    Alignment.CenterStart,
) { Label(label, size = 17.sp, color = if (enabled) Ink.text else Ink.dim) }
