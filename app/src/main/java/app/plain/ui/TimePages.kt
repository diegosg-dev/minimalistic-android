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
import app.plain.core.Feed
import app.plain.core.Friction
import app.plain.core.Hours
import app.plain.core.Level
import app.plain.core.Prefs
import app.plain.core.Review
import app.plain.core.Rules
import app.plain.core.Site
import app.plain.core.WORTH_SAYING_MS
import app.plain.core.WeekBack
import app.plain.core.distracting
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Date
import kotlin.math.abs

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
        rules.budget(pkg)?.let { if (it == 0) stringResource(R.string.never_opens) else stringResource(R.string.a_day, duration(it * 60_000L)) },
        if (rules.hours.any { pkg in it.apps }) stringResource(R.string.has_closed_hours) else null,
    )
    return parts.joinToString(" · ").ifEmpty { null }
}

/** Only what differs from the level: that one is written above. */
@Composable
private fun ownSummary(rules: Rules, pkg: String): String? = listOfNotNull(
    rules.ownWait[pkg]?.takeIf { pkg in rules.timed }?.let { stringResource(R.string.level_wait, it).trimEnd('.') },
    when (val minutes = rules.budgets[pkg]) {
        null, Hours.DAY -> null
        0 -> stringResource(R.string.never_opens)
        else -> stringResource(R.string.a_day, duration(minutes * 60_000L))
    },
).joinToString(" · ").ifEmpty { null }

/** What a level comes down to, in its own numbers. */
@Composable
private fun frictionSummary(friction: Friction, block: Boolean): String {
    val parts = listOfNotNull(
        stringResource(R.string.level_wait, friction.wait),
        friction.longest?.let { stringResource(R.string.level_longest, duration(it * 60_000L)) },
        friction.daily?.let { stringResource(R.string.level_daily, duration(it * 60_000L)) },
        if (block) stringResource(R.string.level_rest, duration(friction.rest * 60_000L)) else null,
    )
    return (if (parts.size == 1) parts + stringResource(R.string.level_free) else parts).joinToString(" ")
}

@Composable
fun levelName(level: Level?): String = stringResource(
    when (level) {
        Level.Light -> R.string.level_light
        Level.Medium -> R.string.level_medium
        Level.Strict -> R.string.level_strict
        null -> R.string.level_own
    },
)

/**
 * One tap on a level sets everything up: Plain has picked the usual apps already. Whoever wants other
 * numbers finds them one page further.
 */
@Composable
fun SlowPage(
    prefs: Prefs, catalog: Catalog, installed: Set<String>, off: List<Notice>, quietAllowed: Boolean, onQuiet: () -> Unit,
    onOff: () -> Unit, onLevel: (Level) -> Unit, onTune: () -> Unit, onApp: (String) -> Unit, onAdd: () -> Unit,
    onSite: () -> Unit, onOpen: (AppItem) -> Unit, onBlockAll: (Set<String>) -> Unit, now: () -> Long, onKeep: () -> Unit, onBack: () -> Unit,
) {
    val rules = prefs.chosen
    val on = rules.timed.isNotEmpty()
    val picks = prefs.slowed(installed)
    // A row that was switched off stays where it is until the page is left.
    val seen = remember { mutableSetOf<String>() }.apply { addAll(picks) }
    val apps = catalog.sites(seen) + catalog.feeds + catalog.packages.filter { it.entry.place in seen || it.entry.place in distracting && it.entry.place in installed }

    ScrollPage(stringResource(R.string.slow_down), onBack) {
        WaitingNote(prefs, onKeep)
        OffRows(off)
        // Without it a video that already floats when its time ends cannot be stopped.
        if (on && !quietAllowed) NavRow(stringResource(R.string.stop_video), note = stringResource(R.string.stop_video_note), onClick = onQuiet)
        Note(stringResource(R.string.slow_page_note))
        PickRow(stringResource(R.string.off), !on, onClick = onOff)
        Level.entries.forEach { level ->
            PickRow(levelName(level), on && rules.level == level, frictionSummary(level.friction, level.block)) { onLevel(level) }
        }
        val own = rules.level == null
        PickRow(levelName(null), on && own, if (own) frictionSummary(rules.friction, rules.block) else stringResource(R.string.tune_note), onClick = onTune)

        if (picks.isNotEmpty()) {
            Hairline(Modifier.padding(horizontal = Grid.edge, vertical = 10.dp))
            NavRow(
                stringResource(R.string.block_all), prefs.rules.blockEnd(picks, now())?.let { stringResource(R.string.until, momentText(it, now())) },
                stringResource(R.string.block_all_row),
            ) { onBlockAll(picks) }
        }

        Section(stringResource(R.string.apps_and_sites))
        Note(stringResource(R.string.own_limits_note))
        apps.forEach { app ->
            val pkg = app.entry.place
            val blocked = prefs.rules.blockEnd(setOf(pkg), now())?.let { stringResource(R.string.closed_until, momentText(it, now())) }
            AppSwitchRow(app.name, pkg in picks, blocked ?: ownSummary(rules, pkg), faint = !on, { onOpen(app) }) { onApp(pkg) }
        }
        NavRow(stringResource(R.string.add_app), onClick = onAdd)
        ActionRow(stringResource(R.string.add_site), onClick = onSite)
    }
}

/** Once, after the first apps were chosen: what Plain is for, and one tap to begin. */
@Composable
fun StartPage(prefs: Prefs, catalog: Catalog, installed: Set<String>, onApps: () -> Unit, onLevel: (Level) -> Unit, onBack: () -> Unit) {
    val picks = prefs.slowed(installed)
    val names = catalog.packages.filter { it.entry.place in picks }.map { it.name } + catalog.sites(picks).map { it.name }
    ScrollPage(stringResource(R.string.slow_down), onBack) {
        Note(stringResource(R.string.start_note))
        Section(stringResource(R.string.apps_section))
        NavRow(if (names.isEmpty()) stringResource(R.string.choose_apps) else names.joinToString(", "), onClick = onApps)
        Section(stringResource(R.string.start_level))
        Level.entries.forEach { level ->
            PickRow(levelName(level), false, frictionSummary(level.friction, level.block), enabled = picks.isNotEmpty()) { onLevel(level) }
        }
        PillButton(stringResource(R.string.not_now), Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 10.dp), onClick = onBack)
        Note(stringResource(R.string.start_later))
    }
}

/** What cannot work until the user allows it. */
@Composable
fun OffRows(off: List<Notice>) = off.forEach { NavRow(it.text, note = stringResource(R.string.limits_off_hint), onClick = it.onClick) }

/** Every number behind the levels. */
@Composable
fun TunePage(prefs: Prefs, change: ChangeRules, onCustom: (Custom) -> Unit, onLine: (Boolean) -> Unit, onPip: () -> Unit, onKeep: () -> Unit, onBack: () -> Unit) {
    val rules = prefs.chosen
    fun set(next: Friction.() -> Friction) = change { it.copy(friction = it.friction.next()) }
    ScrollPage(levelName(null), onBack) {
        WaitingNote(prefs, onKeep)
        TimeChoices(stringResource(R.string.wait_first), Scale.Seconds, listOf(10, 20, 30), rules.friction.wait, onCustom) { set { copy(wait = it) } }
        TimeChoices(stringResource(R.string.longest), Scale.Minutes, listOf(15, 30, 60), rules.friction.longest ?: Friction.MOST, onCustom) { set { copy(longest = it.takeIf { m -> m < Friction.MOST }) } }
        val daily = stringResource(R.string.daily_each)
        Times(
            daily, listOf(null to stringResource(R.string.no_limit)) + listOf(30, 60).map { it to Scale.Daily.name(it) }, rules.friction.daily,
            rules.friction.daily?.let { Scale.Daily.name(it) }.orEmpty(),
            onCustom = { onCustom(Custom(daily, Scale.Daily, rules.friction.daily ?: 45) { m -> set { copy(daily = m) } }) },
        ) { set { copy(daily = it) } }

        SwitchRow(stringResource(R.string.time_line), prefs.timeLine, note = stringResource(R.string.time_line_note), onChange = onLine)

        Section(stringResource(R.string.when_up))
        SwitchRow(stringResource(R.string.auto_close), rules.autoClose, note = stringResource(R.string.auto_close_note)) { on -> change { it.copy(autoClose = on) } }
        SwitchRow(
            stringResource(R.string.keep_closed), rules.block,
            note = if (rules.block) stringResource(R.string.keep_closed_note) else pluralStringResource(R.plurals.extra_note, Rules.EXTRA, Rules.EXTRA),
        ) { block -> change { it.copy(block = block) } }
        if (rules.block) TimeChoices(null, Scale.Minutes, listOf(15, 30, 60), rules.friction.rest, onCustom, stringResource(R.string.keep_closed)) { set { copy(rest = it) } }
        ActionRow(stringResource(R.string.pip), stringResource(R.string.pip_note), onPip)

        Section(stringResource(R.string.section_change))
        SwitchRow(stringResource(R.string.slow_to_loosen), rules.slowToLoosen, note = stringResource(R.string.slow_note)) { slow -> change { it.copy(slowToLoosen = slow) } }
    }
}

/** Minutes a day. Apps that have a limit first, so the page doubles as an overview. */
@Composable
fun LimitsPage(prefs: Prefs, catalog: Catalog, exempt: Set<String>, off: List<Notice>, onPick: (AppItem) -> Unit, onSite: () -> Unit, onKeep: () -> Unit, onBack: () -> Unit) {
    val rules = prefs.chosen
    // Decided once, so rows never move under the finger.
    val first = remember { rules.budgets.keys }
    val apps = remember(catalog) { catalog.packages.filter { it.entry.pkg !in exempt }.sortedBy {
        when (it.entry.place) {
            in first -> 0
            in distracting -> 1
            else -> 2
        }
    } }
    ListPage(stringResource(R.string.daily_limits), onBack, stringResource(R.string.limits_note)) {
        item { WaitingNote(prefs, onKeep); OffRows(off) }
        if (catalog.feeds.isNotEmpty()) {
            item { Section(stringResource(R.string.shorts_title)) }
            items(catalog.feeds, key = { it.id }) { feed -> NavRow(feed.name, note = limitSummary(rules, feed.entry.pkg)) { onPick(feed) } }
        }
        item { Section(stringResource(R.string.sites_section)) }
        items(catalog.sites(rules.limited), key = { it.id }) { site -> NavRow(site.name, note = limitSummary(rules, site.entry.place)) { onPick(site) } }
        item { ActionRow(stringResource(R.string.add_site), onClick = onSite) }
        item { Section(stringResource(R.string.apps_section)) }
        items(apps, key = { it.id }) { app -> NavRow(app.name, note = limitSummary(rules, app.entry.place)) { onPick(app) } }
    }
}

/** A row of [offered] times of one [scale]. */
@Composable
private fun TimeChoices(title: String?, scale: Scale, offered: List<Int>, selected: Int, onCustom: (Custom) -> Unit, customTitle: String = title.orEmpty(), onSelect: (Int) -> Unit) =
    Times(title, offered.map { it to scale.name(it) }, selected, scale.name(selected), { onCustom(Custom(customTitle, scale, selected, onSet = onSelect)) }, onSelect)

@Composable
fun LimitForm(app: AppItem, prefs: Prefs, blocked: String?, change: ChangeRules, onCustom: (Custom) -> Unit, onBlock: () -> Unit) {
    val pkg = app.entry.place
    val rules = prefs.chosen
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        CardTitle(app.name, Modifier.padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 8.dp))
        val waiting = pkg in rules.timed
        SwitchRow(stringResource(R.string.wait_first), waiting) { change { it.toggledTimed(pkg) } }
        if (waiting) {
            val title = stringResource(R.string.wait_first)
            Times(
                null, listOf(null to stringResource(R.string.as_usual)) + listOf(30, 60).map { it to Scale.Seconds.name(it) }, rules.ownWait[pkg], Scale.Seconds.name(rules.waitOf(pkg)),
                onCustom = { onCustom(Custom(title, Scale.Seconds, rules.waitOf(pkg)) { s -> change { it.withWait(pkg, s) } }) },
            ) { seconds -> change { it.withWait(pkg, seconds) } }
        }
        val shared = rules.sharedBudget(pkg)
        val own = rules.budgets[pkg].takeIf { it != Hours.DAY || shared != null }
        // Short videos and websites can also stay shut for good.
        val shuts = Feed.of(pkg) != null || Site.of(pkg) != null
        val noLimit = stringResource(R.string.no_limit)
        val options = listOfNotNull(
            // An app that gets the time of all slowed apps can also be left out of it.
            if (shared == null) null to noLimit else null to stringResource(R.string.as_usual),
            if (shared == null) null else Hours.DAY to noLimit,
            if (shared != null && shuts) null else 30 to Scale.Daily.name(30),
            if (shuts) 0 to stringResource(R.string.never) else if (shared == null) 60 to Scale.Daily.name(60) else null,
        )
        val title = stringResource(R.string.time_a_day)
        Times(
            title, options, own, if (own == 0) stringResource(R.string.never) else Scale.Daily.name(own ?: 0),
            onCustom = { onCustom(Custom(title, Scale.Daily, own?.takeIf { it in 1 until Hours.DAY } ?: shared ?: 15) { m -> change { it.withBudget(pkg, m) } }) },
        ) { minutes -> change { it.withBudget(pkg, minutes) } }
        NavRow(stringResource(R.string.block_for), blocked, onClick = onBlock)
        if (prefs.wanted != null) Note(stringResource(R.string.slow_note))
    }
}

@Composable
fun TodayPage(review: Review, catalog: Catalog, counting: Boolean, keepsToday: Boolean, onAccess: () -> Unit, onClear: () -> Unit, onWeek: () -> Unit, onBack: () -> Unit) {
    fun name(pkg: String) = catalog.nameFor(pkg)
    val today = review.days.last()
    ListPage(stringResource(R.string.screen_time), onBack) {
        if (!counting) item { NavRow(stringResource(R.string.not_counting), note = stringResource(R.string.not_counting_hint), onClick = onAccess) }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 16.dp, bottom = 18.dp)) {
                FitLabel(duration(today.ms), size = 48.sp, weight = FontWeight.Light)
                if (review.days.size > 1) Week(review)
                if (review.week == null) review.before?.let { before ->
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
        review.week?.let { week -> item { NavRow(weekLine(week), onClick = onWeek) } }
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

/** A plain fact. More is no failure and less is no prize. */
@Composable
fun weekLine(week: WeekBack): String = when {
    abs(week.change) < WORTH_SAYING_MS -> stringResource(R.string.week_same)
    week.change < 0 -> stringResource(R.string.week_less, duration(-week.change))
    else -> stringResource(R.string.week_more, duration(week.change))
}

@Composable
fun WeekPage(week: WeekBack, catalog: Catalog, onBack: () -> Unit) = ScrollPage(stringResource(R.string.spent_week), onBack) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 16.dp)) {
        FitLabel(duration(week.ms), size = 48.sp, weight = FontWeight.Light)
        Label(weekLine(week), Modifier.padding(top = 6.dp), size = Type.note, color = Ink.dim, maxLines = 2)
        BothWeeks(week)
        Label(stringResource(R.string.week_legend), Modifier.padding(top = 12.dp, bottom = 12.dp), size = 13.sp, color = Ink.dim, maxLines = 2)
    }
    if (week.declined > 0) Fact(stringResource(R.string.turned_back_short), pluralStringResource(R.plurals.times, week.declined, week.declined))
    if (week.changes.isNotEmpty()) Section(stringResource(R.string.week_changes))
    week.changes.forEach { (pkg, ms) ->
        Fact(catalog.nameFor(pkg), stringResource(if (ms < 0) R.string.time_less else R.string.time_more, duration(abs(ms))))
    }
}

@Composable
private fun Fact(label: String, value: String) = Row(
    Modifier.fillMaxWidth().heightIn(min = Grid.line).padding(horizontal = Grid.edge, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Label(label, Modifier.weight(1f).padding(end = 16.dp))
    Label(value, size = Type.note, color = Ink.dim, tabular = true)
}

@Composable
private fun BothWeeks(week: WeekBack) {
    val most = (week.days + week.before).max().coerceAtLeast(1)
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    Row(Modifier.padding(top = 28.dp).widthIn(max = 420.dp).fillMaxWidth().clearAndSetSemantics { }, Arrangement.spacedBy(10.dp), Alignment.Bottom) {
        week.days.zip(week.before).forEachIndexed { i, (now, then) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                    val bar = 9.dp.toPx()
                    val gap = 3.dp.toPx()
                    fun draw(ms: Long, x: Float, color: androidx.compose.ui.graphics.Color) {
                        val h = (size.height * ms / most).coerceAtLeast(bar)
                        drawRoundRect(color, Offset(x, size.height - h), Size(bar, h), CornerRadius(bar / 2))
                    }
                    draw(then, center.x - bar - gap / 2, Ink.soft)
                    draw(now, center.x + gap / 2, Ink.text)
                }
                Label(
                    week.from.plusDays(i.toLong()).dayOfWeek.getDisplayName(TextStyle.NARROW, locale),
                    Modifier.padding(top = 6.dp), size = 13.sp, color = Ink.dim, align = TextAlign.Center,
                )
            }
        }
    }
}
