package app.plain.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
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
import app.plain.R
import app.plain.core.AppItem
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** A minute of the day as the phone writes times. */
@Composable
fun minuteTime(minute: Int): String {
    val locale = LocalConfiguration.current.locales[0]
    val pattern = if (android.text.format.DateFormat.is24HourFormat(LocalContext.current)) "H:mm" else "h:mm a"
    return LocalTime.of(minute / 60 % 24, minute % 60).format(DateTimeFormatter.ofPattern(pattern, locale))
}

/** Big, forgiving steps instead of a keyboard or a fiddly wheel. */
@Composable
fun TimeForm(title: String, minute: Int, onChange: (Int) -> Unit, onRemove: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Label(title, Modifier.padding(vertical = 8.dp), size = 15.sp, color = Ink.dim)
        Label(minuteTime(minute), Modifier.padding(vertical = 6.dp), size = 48.sp, weight = FontWeight.Light, tabular = true)
        for ((label, step) in listOf(stringResource(R.string.hour) to 60, stringResource(R.string.minutes_plain) to 5)) {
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
fun PickAppsPage(title: String, note: String?, apps: List<AppItem>, chosen: (AppItem) -> Boolean, room: Boolean, onToggle: (AppItem) -> Unit, onBack: () -> Unit, extra: Pair<String, () -> Unit>? = null) =
    ListPage(title, onBack, note) {
        if (extra != null) item(key = "extra") { ActionRow(extra.first, onClick = extra.second) }
        items(apps, key = { it.id }) { app ->
            val on = chosen(app)
            PickRow(app.name, on, enabled = on || room) { onToggle(app) }
        }
    }

@Composable
fun MenuRow(label: String, enabled: Boolean = true, onClick: () -> Unit) = Box(
    Modifier.fillMaxWidth().heightIn(min = 50.dp).quietClick(enabled, onClick = onClick).padding(horizontal = Grid.edge),
    Alignment.CenterStart,
) { Label(label, size = 17.sp, color = if (enabled) Ink.text else Ink.dim) }
