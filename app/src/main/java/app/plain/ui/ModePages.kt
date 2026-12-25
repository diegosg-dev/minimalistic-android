package app.plain.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plain.R
import app.plain.core.ActiveMode
import app.plain.core.AppItem
import app.plain.core.Mode
import app.plain.core.Prefs
import app.plain.core.Schedule
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

/** A minute of the day as the phone writes times. */
@Composable
fun minuteTime(minute: Int): String {
    val locale = LocalConfiguration.current.locales[0]
    val pattern = if (android.text.format.DateFormat.is24HourFormat(LocalContext.current)) "H:mm" else "h:mm a"
    return LocalTime.of(minute / 60 % 24, minute % 60).format(DateTimeFormatter.ofPattern(pattern, locale))
}

@Composable
fun scheduleText(schedule: Schedule): String {
    val locale = LocalConfiguration.current.locales[0]
    val days = when (schedule.days) {
        Schedule.EVERY_DAY -> stringResource(R.string.every_day)
        Schedule.WEEKDAYS -> stringResource(R.string.weekdays)
        else -> schedule.days.sorted().joinToString(", ") { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, locale) }
    }
    return stringResource(R.string.schedule_text, days, minuteTime(schedule.start), minuteTime(schedule.end))
}

@Composable
fun modeUntil(active: ActiveMode): String =
    active.until?.let { stringResource(R.string.mode_until, active.mode.name, clockTime(it)) } ?: active.mode.name

@Composable
fun ModesPage(
    prefs: Prefs, active: ActiveMode?, onEdit: (Mode) -> Unit, onAdd: (Mode) -> Unit, onKeep: () -> Unit, onBack: () -> Unit,
) = ScrollPage(stringResource(R.string.modes), onBack) {
    Note(stringResource(R.string.modes_note))
    WaitingNote(prefs, onKeep)
    prefs.chosen.modes.forEach { mode ->
        val about = when {
            active?.mode?.id == mode.id -> active.until?.let { stringResource(R.string.on_until, clockTime(it)) } ?: stringResource(R.string.on)
            mode.schedule != null -> scheduleText(mode.schedule)
            else -> stringResource(R.string.by_hand)
        }
        NavRow(mode.name, note = about) { onEdit(mode) }
    }
    val have = prefs.chosen.modes.map { it.id }.toSet()
    Section(stringResource(R.string.add_mode))
    templates().filter { it.id !in have }.forEach { template ->
        NavRow(template.name) { onAdd(template.copy(schedule = null)) }
    }
    val own = stringResource(R.string.mode_own)
    NavRow(own) { onAdd(Mode("own-${System.currentTimeMillis()}", own)) }
}

/** Starting points. They are added without their hours, so nothing begins unasked. */
@Composable
fun templates(): List<Mode> = listOf(
    Mode("work", stringResource(R.string.mode_work), schedule = Schedule(Schedule.WEEKDAYS, 9 * 60, 17 * 60)),
    Mode("evening", stringResource(R.string.mode_evening), schedule = Schedule(Schedule.EVERY_DAY, 19 * 60, 22 * 60)),
    Mode("sleep", stringResource(R.string.mode_sleep), quiet = true, schedule = Schedule(Schedule.EVERY_DAY, 22 * 60, 7 * 60)),
)

enum class ModeField { Name, Home, Closed, Start, End }

@Composable
fun ModePage(
    mode: Mode,
    prefs: Prefs,
    active: ActiveMode?,
    fixed: Boolean,
    onChange: (Mode) -> Unit,
    onQuiet: (Boolean) -> Unit,
    onField: (ModeField) -> Unit,
    onStart: () -> Unit,
    onEnd: () -> Unit,
    onRemove: () -> Unit,
    onKeep: () -> Unit,
    onBack: () -> Unit,
) = ScrollPage(mode.name, onBack) {
    val on = active?.mode?.id == mode.id
    if (on && fixed) Note(stringResource(R.string.on_until, clockTime(active.until ?: 0)))
    else PillButton(
        stringResource(if (on) R.string.end_now else R.string.start_now),
        Modifier.fillMaxWidth().padding(horizontal = Grid.edge, vertical = 10.dp), enabled = on || !fixed,
    ) { if (on) onEnd() else onStart() }
    WaitingNote(prefs, onKeep)
    NavRow(stringResource(R.string.name), mode.name) { onField(ModeField.Name) }
    NavRow(
        stringResource(R.string.home_apps),
        if (mode.home.isEmpty()) stringResource(R.string.usual_ones) else pluralStringResource(R.plurals.apps, mode.home.size, mode.home.size),
    ) { onField(ModeField.Home) }
    NavRow(
        stringResource(R.string.closed_apps),
        if (mode.closed.isEmpty()) stringResource(R.string.none) else pluralStringResource(R.plurals.apps, mode.closed.size, mode.closed.size),
    ) { onField(ModeField.Closed) }
    SwitchRow(stringResource(R.string.hold_notifications), mode.quiet, onChange = onQuiet)

    val template = templates().firstOrNull { it.id == mode.id }?.schedule ?: Schedule(Schedule.WEEKDAYS, 9 * 60, 17 * 60)
    SwitchRow(stringResource(R.string.start_by_itself), mode.schedule != null) { onChange(mode.copy(schedule = if (it) template else null)) }
    mode.schedule?.let { schedule ->
        val locale = LocalConfiguration.current.locales[0]
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Grid.edge, vertical = 8.dp),
            Arrangement.spacedBy(6.dp),
        ) {
            DayOfWeek.entries.forEach { day ->
                val chosen = day.value in schedule.days
                val full = day.getDisplayName(TextStyle.FULL, locale)
                Box(
                    Modifier.weight(1f, fill = false).size(44.dp).aspectRatio(1f).clip(CircleShape).background(if (chosen) Ink.text else Ink.panel)
                        .toggleable(chosen, role = Role.Checkbox) {
                            val days = if (chosen) schedule.days - day.value else schedule.days + day.value
                            if (days.isNotEmpty()) onChange(mode.copy(schedule = schedule.copy(days = days)))
                        }.semantics { contentDescription = full },
                    Alignment.Center,
                ) { Label(day.getDisplayName(TextStyle.NARROW, locale), size = 15.sp, color = if (chosen) Ink.back else Ink.text) }
            }
        }
        NavRow(stringResource(R.string.starts), minuteTime(schedule.start)) { onField(ModeField.Start) }
        NavRow(stringResource(R.string.ends), minuteTime(schedule.end)) { onField(ModeField.End) }
    }
    ActionRow(stringResource(R.string.remove_mode), onClick = onRemove)
}

/** How long a mode that is started by hand should last. */
@Composable
fun ModeSheet(prefs: Prefs, active: ActiveMode?, fixed: Boolean, onStart: (Mode, Int?) -> Unit, onEnd: () -> Unit, onManage: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        if (active != null) {
            CardTitle(modeUntil(active), Modifier.padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 8.dp))
            if (fixed) Note(stringResource(R.string.fixed_note)) else MenuRow(stringResource(R.string.end_now), onClick = onEnd)
        }
        if (!fixed) prefs.modes.filter { it.id != active?.mode?.id }.forEach { mode ->
            Label(mode.name, Modifier.padding(start = Grid.edge, end = Grid.edge, top = 14.dp), size = 20.sp)
            Choices(
                null, listOf(30 to duration(30 * 60_000L), 60 to duration(60 * 60_000L), 120 to duration(120 * 60_000L), 0 to stringResource(R.string.until_i_stop)),
                -1,
            ) { onStart(mode, it.takeIf { m -> m > 0 }) }
        }
        MenuRow(stringResource(if (prefs.modes.isEmpty()) R.string.set_up_modes else R.string.manage_modes), onClick = onManage)
    }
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
fun PickAppsPage(title: String, note: String?, apps: List<AppItem>, chosen: (AppItem) -> Boolean, room: Boolean, onToggle: (AppItem) -> Unit, onBack: () -> Unit) =
    ListPage(title, onBack, note) {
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
