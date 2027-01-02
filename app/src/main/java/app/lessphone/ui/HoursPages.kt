package app.lessphone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lessphone.R
import app.lessphone.core.AppItem
import app.lessphone.core.Catalog
import app.lessphone.core.Hours
import app.lessphone.core.Prefs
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

private val hourIdeas = listOf(
    R.string.idea_evening to Hours("", start = 22 * 60, end = 7 * 60),
    R.string.idea_morning to Hours("", start = 6 * 60, end = 9 * 60),
    R.string.idea_work to Hours("", days = Hours.WEEKDAYS, start = 9 * 60, end = 17 * 60),
)

/** The name the user gave, or simply when it is. */
@Composable
fun hoursTitle(hours: Hours) = hours.name.ifEmpty { span(hours) }

/** Apps keep hours, like a shop: outside them the door is shut. */
@Composable
fun HoursPage(
    prefs: Prefs, off: List<Notice>, blocked: List<Pair<AppItem, String>>, onBlocked: (AppItem) -> Unit,
    onEdit: (Hours) -> Unit, onAdd: (Hours?) -> Unit, onKeep: () -> Unit, onBack: () -> Unit,
) =
    ScrollPage(stringResource(R.string.closed_hours), onBack) {
        OffRows(off)
        if (blocked.isNotEmpty()) {
            Section(stringResource(R.string.blocked_now))
            blocked.forEach { (app, until) -> NavRow(app.name, note = stringResource(R.string.closed_until, until)) { onBlocked(app) } }
            Section(stringResource(R.string.every_week))
        }
        Note(stringResource(R.string.closed_hours_note))
        WaitingNote(prefs, onKeep)
        prefs.chosen.hours.forEach { hours ->
            val facts = listOfNotNull(span(hours).takeIf { hours.name.isNotEmpty() }, dayNames(hours.days), if (hours.apps.isEmpty()) stringResource(R.string.hours_no_apps) else appCount(hours.apps.size))
            NavRow(hoursTitle(hours), note = facts.joinToString(" · ")) { onEdit(hours) }
        }
        ActionRow(stringResource(R.string.add_hours)) { onAdd(null) }
        // Times that work for many people. One is gone from here once it is in use.
        val ideas = hourIdeas.filter { (_, idea) -> prefs.chosen.hours.none { it.start == idea.start && it.end == idea.end } }
        if (ideas.isNotEmpty()) Section(stringResource(R.string.ideas))
        ideas.forEach { (name, idea) ->
            val title = stringResource(name)
            NavRow(title, note = "${dayNames(idea.days)} · ${span(idea)}") { onAdd(idea.copy(name = title)) }
        }
    }

@Composable
fun HoursEditPage(
    hours: Hours, prefs: Prefs, catalog: Catalog, onChange: (Hours) -> Unit, onName: () -> Unit, onApps: () -> Unit, onTime: (start: Boolean) -> Unit,
    onRemove: () -> Unit, onKeep: () -> Unit, onBack: () -> Unit,
) = ScrollPage(hoursTitle(hours), onBack) {
    WaitingNote(prefs, onKeep)
    // All of it in one sentence, so nobody has to work out what the rows below add up to.
    Note(
        if (hours.apps.isEmpty()) stringResource(R.string.hours_empty)
        else stringResource(R.string.hours_summary, dayNames(hours.days), minuteTime(hours.start), minuteTime(hours.end), slowedNames(catalog, hours.apps)),
    )
    NavRow(stringResource(R.string.closed_apps), appCount(hours.apps.size), onClick = onApps)
    NavRow(stringResource(R.string.closes), minuteTime(hours.start)) { onTime(true) }
    NavRow(stringResource(R.string.opens), minuteTime(hours.end)) { onTime(false) }
    if (hours.end <= hours.start) Note(stringResource(R.string.next_morning))
    Days(hours.days) { onChange(hours.copy(days = it)) }
    NavRow(stringResource(R.string.name), hours.name.ifEmpty { stringResource(R.string.none) }, onClick = onName)
    ActionRow(stringResource(R.string.remove), onClick = onRemove)
    PillButton(stringResource(R.string.done), Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 14.dp), onClick = onBack)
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
                    .toggleable(on, enabled = !(on && days.size == 1), role = Role.Checkbox) {
                        val next = if (on) days - day.value else days + day.value
                        if (next.isNotEmpty()) onChange(next)
                    }
                    .semantics { contentDescription = full },
                Alignment.Center,
            ) {
                Box(
                    Modifier.sizeIn(maxWidth = 38.dp, maxHeight = 38.dp).fillMaxWidth().aspectRatio(1f)
                        .clip(CircleShape).background(if (on) Ink.text else Ink.panel)
                        .clearAndSetSemantics { },
                    Alignment.Center,
                ) {
                    Label(day.getDisplayName(TextStyle.NARROW, locale), size = 15.sp, color = if (on) Ink.back else Ink.text)
                }
            }
        }
    }
}
