package app.plain.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plain.R
import app.plain.core.AppItem
import app.plain.core.Catalog
import app.plain.core.Prefs
import app.plain.core.Review
import app.plain.core.Rules
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Date

typealias ChangeRules = ((Rules) -> Rules) -> Unit

@Composable
fun duration(ms: Long): String {
    val minutes = (ms / 60_000).toInt()
    return when {
        minutes < 60 -> stringResource(R.string.min_short, minutes)
        minutes % 60 == 0 -> stringResource(R.string.whole_hours, minutes / 60)
        else -> stringResource(R.string.hours_short, minutes / 60, minutes % 60)
    }
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier) = Label(
    text, modifier.padding(horizontal = Grid.edge, vertical = 8.dp), size = 14.sp, color = Ink.dim, maxLines = 12, lineHeight = 21.sp,
)

/** Says that looser limits are on their way, and lets the user keep the strict ones. */
@Composable
fun WaitingNote(prefs: Prefs, onKeep: () -> Unit) {
    if (prefs.wanted == null) return
    val at = Date(prefs.wantedAt)
    val context = androidx.compose.ui.platform.LocalContext.current
    val time = android.text.format.DateUtils.formatDateTime(
        context, at.time, android.text.format.DateUtils.FORMAT_SHOW_TIME or android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY,
    )
    ActionRow(stringResource(R.string.loosens_at, time), note = stringResource(R.string.keep_strict), onClick = onKeep)
}

@Composable
private fun limitSummary(rules: Rules, pkg: String): String? {
    val parts = listOfNotNull(
        if (pkg in rules.timed) stringResource(R.string.asks_how_long) else null,
        rules.budgets[pkg]?.let { stringResource(R.string.a_day, duration(it * 60_000L)) },
    )
    return parts.joinToString(" · ").ifEmpty { null }
}

/** How hard it is to talk yourself out of a limit. */
@Composable
fun StrictnessPage(prefs: Prefs, change: ChangeRules, onKeep: () -> Unit, onBack: () -> Unit) = ScrollPage(stringResource(R.string.strictness), onBack) {
    Choices(
        stringResource(R.string.pause_first),
        listOf(0, 3, 5, 15).map { it to if (it == 0) stringResource(R.string.off) else stringResource(R.string.seconds_short, it) },
        prefs.chosen.pauseSeconds,
    ) { s -> change { it.copy(pauseSeconds = s) } }
    Note(stringResource(R.string.pause_note))
    Spacer(Modifier.height(16.dp))
    SwitchRow(stringResource(R.string.slow_to_loosen), prefs.chosen.slowToLoosen) { on -> change { it.copy(slowToLoosen = on) } }
    Note(stringResource(R.string.slow_note))
    WaitingNote(prefs, onKeep)
}

/** Apps with limits first, so the page doubles as an overview. */
@Composable
fun LimitsPage(prefs: Prefs, catalog: Catalog, exempt: Set<String>, onPick: (AppItem) -> Unit, onKeep: () -> Unit, onBack: () -> Unit) {
    val rules = prefs.chosen
    // Decided once, so rows never move under the finger.
    val first = remember { rules.timed + rules.budgets.keys }
    val apps = remember(catalog) { catalog.packages.filter { it.entry.pkg !in exempt }.sortedBy { it.entry.pkg !in first } }
    ListPage(stringResource(R.string.limits), onBack, stringResource(R.string.limits_note)) {
        item { WaitingNote(prefs, onKeep) }
        items(apps, key = { it.id }) { app -> NavRow(app.name, note = limitSummary(rules, app.entry.pkg)) { onPick(app) } }
    }
}

private val budgets = listOf(null, 5, 15, 30, 45, 60, 90, 120)

/** Short enough to stay the same size as its neighbours. */
@Composable
private fun budgetName(minutes: Int) =
    if (minutes % 60 == 0) duration(minutes * 60_000L) else stringResource(R.string.min_short, minutes)

@Composable
fun LimitForm(app: AppItem, prefs: Prefs, change: ChangeRules) {
    val pkg = app.entry.pkg
    val rules = prefs.chosen
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        CardTitle(app.name, Modifier.padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 8.dp))
        SwitchRow(stringResource(R.string.ask_time), pkg in rules.timed) { change { it.toggledTimed(pkg) } }
        Choices(
            stringResource(R.string.time_a_day),
            budgets.map { it to if (it == null) stringResource(R.string.no_limit) else budgetName(it) },
            rules.budgets[pkg],
        ) { minutes -> change { it.withBudget(pkg, minutes) } }
        if (prefs.wanted != null) Note(stringResource(R.string.slow_note))
    }
}

@Composable
fun TodayPage(review: Review, catalog: Catalog, counting: Boolean, keepsToday: Boolean, onAccess: () -> Unit, onClear: () -> Unit, onBack: () -> Unit) {
    fun name(pkg: String) = catalog.forPackage(pkg)?.name ?: pkg
    val today = review.days.last()
    ListPage(stringResource(R.string.today), onBack) {
        if (!counting) item { NavRow(stringResource(R.string.not_counting), note = stringResource(R.string.not_counting_hint), onClick = onAccess) }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 16.dp, bottom = 18.dp)) {
                FitLabel(duration(today.ms), size = 48.sp, weight = FontWeight.Light)
                if (review.days.size > 1) Week(review)
                review.before?.let { before ->
                    val now = review.days.sumOf { it.ms } / review.days.size
                    Label(
                        stringResource(R.string.week_compare, duration(now), duration(before)),
                        Modifier.padding(top = 14.dp), size = 15.sp, color = Ink.dim, maxLines = 3, lineHeight = 22.sp,
                    )
                }
                val declined = review.total.declined
                if (declined > 0) Label(
                    pluralStringResource(R.plurals.turned_back, declined, declined),
                    Modifier.padding(top = 6.dp), size = 15.sp, color = Ink.dim, maxLines = 3, lineHeight = 22.sp,
                )
            }
        }
        val used = today.apps.toList().filter { it.second.ms >= 60_000 }.sortedByDescending { it.second.ms }
        items(used, key = { it.first }) { (pkg, use) ->
            Row(Modifier.fillMaxWidth().heightIn(min = Grid.line).padding(horizontal = Grid.edge, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Label(name(pkg))
                    if (use.opens > 0) Label(pluralStringResource(R.plurals.opened, use.opens, use.opens), Modifier.padding(top = 4.dp), size = 14.sp, color = Ink.dim)
                }
                Label(duration(use.ms), tabular = true)
            }
        }
        if (used.isEmpty()) item { Note(stringResource(R.string.nothing_yet)) }
        item { Hairline(Modifier.padding(horizontal = Grid.edge, vertical = 12.dp)) }
        item { ActionRow(stringResource(R.string.clear_history), note = stringResource(if (keepsToday) R.string.clear_history_keeps else R.string.clear_history_hint), onClick = onClear) }
    }
}

@Composable
private fun Week(review: Review) {
    val most = review.days.maxOf { it.ms }.coerceAtLeast(1)
    val text = Ink.text
    val line = Ink.soft
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    Row(
        Modifier.padding(top = 24.dp).widthIn(max = 420.dp).fillMaxWidth().clearAndSetSemantics { },
        Arrangement.spacedBy(10.dp), Alignment.Bottom,
    ) {
        review.days.forEachIndexed { i, day ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(84.dp)) {
                    Canvas(Modifier.matchParentSize()) {
                        val bar = 10.dp.toPx()
                        val h = (size.height * day.ms / most).coerceAtLeast(bar)
                        drawRoundRect(
                            if (i == review.days.lastIndex) text else line,
                            Offset((size.width - bar) / 2, size.height - h), Size(bar, h), CornerRadius(bar / 2),
                        )
                    }
                }
                val initial = runCatching { LocalDate.parse(day.date).dayOfWeek.getDisplayName(TextStyle.NARROW, locale) }.getOrDefault("")
                Label(initial, Modifier.padding(top = 6.dp), size = 13.sp, color = Ink.dim, align = TextAlign.Center)
            }
        }
    }
}
