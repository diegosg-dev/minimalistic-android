package app.plain.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plain.R
import app.plain.core.Hours
import app.plain.core.Prefs
import java.time.DayOfWeek
import java.time.format.TextStyle

@Composable
private fun span(hours: Hours) = stringResource(R.string.from_to, minuteTime(hours.start), minuteTime(hours.end))

@Composable
private fun dayNames(days: Set<Int>): String {
    val locale = LocalConfiguration.current.locales[0]
    return when (days) {
        Hours.EVERY_DAY -> stringResource(R.string.every_day)
        Hours.WEEKDAYS -> stringResource(R.string.weekdays)
        else -> days.sorted().joinToString(", ") { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, locale) }
    }
}

@Composable
private fun appCount(n: Int) = if (n == 0) stringResource(R.string.none) else pluralStringResource(R.plurals.apps, n, n)

/** Apps keep hours, like a shop: outside them the door is shut. */
@Composable
fun HoursPage(prefs: Prefs, onEdit: (Hours) -> Unit, onAdd: () -> Unit, onKeep: () -> Unit, onBack: () -> Unit) =
    ScrollPage(stringResource(R.string.closed_hours), onBack) {
        Note(stringResource(R.string.closed_hours_note))
        WaitingNote(prefs, onKeep)
        prefs.chosen.hours.forEach { hours ->
            NavRow(span(hours), note = "${dayNames(hours.days)} · ${appCount(hours.apps.size)}") { onEdit(hours) }
        }
        ActionRow(stringResource(R.string.add_hours), onClick = onAdd)
    }

@Composable
fun HoursEditPage(
    hours: Hours, prefs: Prefs, onChange: (Hours) -> Unit, onApps: () -> Unit, onTime: (start: Boolean) -> Unit,
    onRemove: () -> Unit, onKeep: () -> Unit, onBack: () -> Unit,
) = ScrollPage(span(hours), onBack) {
    WaitingNote(prefs, onKeep)
    NavRow(stringResource(R.string.closed_apps), appCount(hours.apps.size), onClick = onApps)
    NavRow(stringResource(R.string.closes), minuteTime(hours.start)) { onTime(true) }
    NavRow(stringResource(R.string.opens), minuteTime(hours.end)) { onTime(false) }
    Days(hours.days) { onChange(hours.copy(days = it)) }
    if (hours.end <= hours.start) Note(stringResource(R.string.next_morning))
    ActionRow(stringResource(R.string.remove), onClick = onRemove)
}

/** The last day cannot be switched off: hours without days would only look like a limit. */
@Composable
private fun Days(days: Set<Int>, onChange: (Set<Int>) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    Row(Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(horizontal = Grid.edge, vertical = 12.dp), Arrangement.spacedBy(6.dp)) {
        DayOfWeek.entries.forEach { day ->
            val on = day.value in days
            val full = day.getDisplayName(TextStyle.FULL, locale)
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .toggleable(on, role = Role.Checkbox) {
                        val next = if (on) days - day.value else days + day.value
                        if (next.isNotEmpty()) onChange(next)
                    }
                    .semantics { contentDescription = full },
                Alignment.Center,
            ) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(if (on) Ink.text else Ink.panel), Alignment.Center) {
                    Label(day.getDisplayName(TextStyle.NARROW, locale), size = 15.sp, color = if (on) Ink.back else Ink.text)
                }
            }
        }
    }
}
