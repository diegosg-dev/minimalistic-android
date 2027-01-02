package app.lessphone.ui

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
import androidx.compose.foundation.text.input.rememberTextFieldState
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lessphone.R
import app.lessphone.core.AppItem
import app.lessphone.core.Catalog
import app.lessphone.core.Extensions
import app.lessphone.core.Feed
import app.lessphone.core.Friction
import app.lessphone.core.Hours
import app.lessphone.core.Level
import app.lessphone.core.Prefs
import app.lessphone.core.Review
import app.lessphone.core.Rules
import app.lessphone.core.Site
import app.lessphone.core.WORTH_SAYING_MS
import app.lessphone.core.WeekBack
import app.lessphone.core.distracting
import app.lessphone.core.search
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
        weekendSummary(rules, pkg),
        rules.mostOpens(pkg)?.let { pluralStringResource(R.plurals.visits_a_day, it, it) },
        if (rules.hours.any { pkg in it.apps }) stringResource(R.string.has_closed_hours) else null,
    )
    return parts.joinToString(" · ").ifEmpty { null }
}

/** What [pkg] gets on Saturday and Sunday, if it has a number of its own for them. */
@Composable
private fun weekendSummary(rules: Rules, pkg: String): String? = rules.weekend.budgets[pkg]?.let {
    stringResource(R.string.on_weekends, if (it >= Hours.DAY) stringResource(R.string.no_limit) else duration(it * 60_000L))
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
    weekendSummary(rules, pkg),
    rules.opens[pkg]?.takeIf { it < Rules.ANY }?.let { pluralStringResource(R.plurals.visits_a_day, it, it) },
).joinToString(" · ").ifEmpty { null }

/** What a level comes down to, in its own numbers. */
@Composable
fun frictionSummary(friction: Friction, block: Boolean): String {
    val parts = listOfNotNull(
        stringResource(R.string.level_wait, friction.wait),
        friction.longest?.let { stringResource(R.string.level_longest, duration(it * 60_000L)) },
        friction.daily?.let { stringResource(R.string.level_daily, duration(it * 60_000L)) },
        if (block) stringResource(R.string.level_rest, duration(friction.rest * 60_000L)) else null,
    )
    return (if (parts.size == 1) parts + stringResource(R.string.level_free) else parts).joinToString("\n")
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
 * One tap on a level sets everything up: LessPhone has picked the usual apps already. Whoever wants other
 * numbers finds them one page further.
 */
@Composable
fun SlowPage(
    prefs: Prefs, catalog: Catalog, installed: Set<String>, off: List<Notice>, quietAllowed: Boolean, unsupportedBrowser: Boolean = false, onQuiet: () -> Unit,
    onSwitch: (Boolean) -> Unit, onLevel: (Level) -> Unit, onTune: () -> Unit, onMore: () -> Unit, onApp: (String) -> Unit, onAdd: () -> Unit,
    onSite: () -> Unit, onOpen: (AppItem) -> Unit, onBlockAll: (Set<String>) -> Unit, now: () -> Long, onKeep: () -> Unit, onBack: () -> Unit,
) {
    val rules = prefs.chosen
    val on = rules.timed.isNotEmpty()
    val picks = prefs.slowed(installed)
    // A row that was switched off stays where it is until the page is left.
    val seen = remember { mutableSetOf<String>() }
    val seenSnapshot = remember(picks) { seen.apply { addAll(picks) }.toSet() }
    val apps = remember(catalog, seenSnapshot, installed) {
        catalog.sites(seenSnapshot) + catalog.feeds + catalog.packages.filter { it.entry.place in seenSnapshot || it.entry.place in distracting && it.entry.place in installed }
    }

    ScrollPage(stringResource(R.string.slow_down), onBack) {
        WaitingNote(prefs, onKeep)
        OffRows(off)
        SwitchRow(stringResource(R.string.slow_switch), on, note = stringResource(R.string.slow_page_note), onChange = onSwitch)
        // Which apps this is about comes before how strict to be with them.
        NavRow(stringResource(R.string.choose_apps), note = slowedNames(catalog, picks).ifEmpty { null }, onClick = onAdd)
        Section(stringResource(R.string.start_level))
        Level.entries.forEach { level ->
            PickRow(levelName(level), on && rules.level == level, frictionSummary(level.friction, level.block)) { onLevel(level) }
        }
        val own = rules.level == null
        PickRow(levelName(null), on && own, if (own) frictionSummary(rules.friction, rules.block) else stringResource(R.string.tune_note), onClick = onTune)
        if (rules.limited.isNotEmpty() || rules.extensions != Extensions()) {
            Hairline(Modifier.padding(horizontal = Grid.edge, vertical = 10.dp))
            NavRow(stringResource(R.string.more_limits), note = moreSummary(rules) ?: stringResource(R.string.more_limits_row), onClick = onMore)
        }
        // Without it a video that already floats when its time ends cannot be stopped.
        if (on && !quietAllowed) NavRow(stringResource(R.string.stop_video), note = stringResource(R.string.stop_video_note), onClick = onQuiet)

        if (picks.isNotEmpty()) {
            Hairline(Modifier.padding(horizontal = Grid.edge, vertical = 10.dp))
            NavRow(
                stringResource(R.string.block_all), prefs.rules.blockEnd(picks, now())?.let { stringResource(R.string.until, momentText(it, now())) },
                stringResource(R.string.block_all_row),
            ) { onBlockAll(picks) }
        }

        Section(stringResource(R.string.apps_and_sites))
        Note(stringResource(R.string.own_limits_note))
        if (unsupportedBrowser && apps.any { Site.of(it.entry.place) != null }) Note(stringResource(R.string.sites_unsupported_browser))
        apps.forEach { app ->
            val pkg = app.entry.place
            val blocked = prefs.rules.blockEnd(setOf(pkg), now())?.let { stringResource(R.string.closed_until, momentText(it, now())) }
            AppSwitchRow(app.name, pkg in picks, blocked ?: ownSummary(rules, pkg), faint = !on, { onOpen(app) }) { onApp(pkg) }
        }
        NavRow(stringResource(R.string.add_app), onClick = onAdd)
        ActionRow(stringResource(R.string.add_site), onClick = onSite)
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
        Note(stringResource(R.string.tune_page_note))
        FrictionChoices(rules.friction, onCustom, ::set)

        SwitchRow(stringResource(R.string.time_line), prefs.timeLine, note = stringResource(R.string.time_line_note), onChange = onLine)

        Section(stringResource(R.string.when_up))
        SwitchRow(stringResource(R.string.auto_close), rules.autoClose, note = stringResource(R.string.auto_close_note)) { on -> change { it.copy(autoClose = on) } }
        BlockChoices(rules.block, rules.friction, rules.extensions, onCustom, { block -> change { it.copy(block = block) } }, ::set)
        ActionRow(stringResource(R.string.pip), stringResource(R.string.pip_note), onPip)
    }
}

@Composable
private fun moreSummary(rules: Rules): String? = listOfNotNull(
    rules.together?.let { stringResource(R.string.together_short, duration(it * 60_000L)) },
    rules.opensEach?.let { pluralStringResource(R.plurals.visits_a_day, it, it) },
    if (rules.adaptive) stringResource(R.string.adaptive) else if (rules.growing) stringResource(R.string.growing) else null,
    if (rules.extensions != Extensions()) stringResource(R.string.extra_time) else null,
    if (rules.weekend.daily != null || rules.weekend.together != null) stringResource(R.string.weekend_other) else null,
).joinToString(" · ").ifEmpty { null }

/** What comes on top of a level, whichever that is. */
@Composable
fun MoreLimitsPage(prefs: Prefs, change: ChangeRules, onCustom: (Custom) -> Unit, onKeep: () -> Unit, onBack: () -> Unit) {
    val rules = prefs.chosen
    ScrollPage(stringResource(R.string.more_limits), onBack) {
        WaitingNote(prefs, onKeep)
        Note(stringResource(R.string.more_limits_note))
        DailyChoices(stringResource(R.string.together), rules.together, listOf(60, 120), 90, onCustom, stringResource(R.string.together_note)) { m -> change { it.copy(together = m) } }
        VisitChoices(rules.opensEach, listOf(null to stringResource(R.string.no_limit), 5 to "5", 10 to "10"), onCustom, stringResource(R.string.visits_note)) { n -> change { it.copy(opensEach = n) } }
        SwitchRow(stringResource(R.string.adaptive), rules.adaptive, note = stringResource(R.string.adaptive_note)) { on -> change { it.copy(adaptive = on) } }
        if (!rules.adaptive) SwitchRow(stringResource(R.string.growing), rules.growing, note = pluralStringResource(R.plurals.growing_note, Rules.GROWS, Rules.GROWS)) { on -> change { it.copy(growing = on) } }

        Section(stringResource(R.string.extra_time))
        val extras = rules.extensions
        val title = stringResource(R.string.extensions_daily)
        fun setCount(daily: Int?) = change { it.copy(extensions = it.extensions.copy(daily = daily)) }
        Times(
            title, listOf(null to stringResource(R.string.no_limit), 0 to "0", 1 to "1"), extras.daily, extras.daily?.toString().orEmpty(),
            onCustom = { onCustom(Custom(title, Scale.ExtraCount, extras.daily ?: 2, onSet = ::setCount)) },
            note = stringResource(R.string.extensions_note), onSelect = ::setCount,
        )
        if (extras.daily != 0) {
            TimeChoices(stringResource(R.string.extension_length), Scale.ExtraMinutes, listOf(1, 3, 5), extras.minutes, onCustom) { minutes ->
                change { it.copy(extensions = it.extensions.copy(minutes = minutes)) }
            }
        }

        Section(stringResource(R.string.weekend))
        WeekendChoices(stringResource(R.string.daily_each), rules.weekend.daily, rules.friction.daily, onCustom) { m -> change { it.copy(weekend = it.weekend.copy(daily = m)) } }
        WeekendChoices(stringResource(R.string.together), rules.weekend.together, rules.together, onCustom) { m -> change { it.copy(weekend = it.weekend.copy(together = m)) } }
    }
}

@Composable
private fun DailyChoices(title: String, selected: Int?, offered: List<Int>, start: Int, onCustom: (Custom) -> Unit, note: String?, onSelect: (Int?) -> Unit) = Times(
    title, listOf(null to stringResource(R.string.no_limit)) + offered.map { it to Scale.Daily.name(it) }, selected, selected?.let { Scale.Daily.name(it) }.orEmpty(),
    onCustom = { onCustom(Custom(title, Scale.Daily, selected ?: start) { onSelect(it) }) }, note = note, onSelect = onSelect,
)

@Composable
private fun VisitChoices(selected: Int?, options: List<Pair<Int?, String>>, onCustom: (Custom) -> Unit, note: String?, onSelect: (Int?) -> Unit) {
    val title = stringResource(R.string.visits)
    Times(
        title, options, selected, "${selected ?: ""}",
        onCustom = { onCustom(Custom(title, Scale.Visits, selected?.takeIf { it < Rules.ANY } ?: 5) { onSelect(it) }) }, note = note, onSelect = onSelect,
    )
}

/** Saturday and Sunday: the [usual] time, or another. */
@Composable
private fun WeekendChoices(title: String, selected: Int?, usual: Int?, onCustom: (Custom) -> Unit, onSelect: (Int?) -> Unit) = Times(
    title, listOf(null to stringResource(R.string.same), Hours.DAY to stringResource(R.string.no_limit), 60 to Scale.Daily.name(60)),
    selected, selected?.let { Scale.Daily.name(it) }.orEmpty(),
    onCustom = { onCustom(Custom(title, Scale.Daily, selected?.takeIf { it < Hours.DAY } ?: usual ?: 90) { onSelect(it) }) }, onSelect = onSelect,
)

/** How long the pause, a visit and a day are. */
@Composable
fun FrictionChoices(friction: Friction, onCustom: (Custom) -> Unit, set: (Friction.() -> Friction) -> Unit) {
    TimeChoices(stringResource(R.string.wait_first), Scale.Seconds, listOf(10, 20, 30), friction.wait, onCustom, note = stringResource(R.string.wait_first_note)) { set { copy(wait = it) } }
    TimeChoices(stringResource(R.string.longest), Scale.Minutes, listOf(15, 45, 60), friction.longest ?: Friction.MOST, onCustom, note = stringResource(R.string.longest_note)) { set { copy(longest = it.takeIf { m -> m < Friction.MOST }) } }
    val daily = stringResource(R.string.daily_each)
    Times(
        daily, listOf(null to stringResource(R.string.no_limit)) + listOf(30, 60).map { it to Scale.Daily.name(it) }, friction.daily,
        friction.daily?.let { Scale.Daily.name(it) }.orEmpty(),
        onCustom = { onCustom(Custom(daily, Scale.Daily, friction.daily ?: 45) { m -> set { copy(daily = m) } }) },
        note = stringResource(R.string.daily_each_note),
    ) { set { copy(daily = it) } }
}

/** Whether an app stays shut once its time is up, and for how long. */
@Composable
fun BlockChoices(block: Boolean, friction: Friction, extensions: Extensions, onCustom: (Custom) -> Unit, onBlock: (Boolean) -> Unit, set: (Friction.() -> Friction) -> Unit) {
    SwitchRow(
        stringResource(R.string.keep_closed), block,
        note = when {
            block -> stringResource(R.string.keep_closed_note)
            extensions.daily == 0 -> stringResource(R.string.extensions_off)
            else -> pluralStringResource(R.plurals.extra_note, extensions.minutes, extensions.minutes)
        },
        onChange = onBlock,
    )
    if (block) TimeChoices(stringResource(R.string.rest_title), Scale.Rest, listOf(15, 30, 60), friction.rest, onCustom, note = stringResource(R.string.rest_note)) { set { copy(rest = it) } }
}

/** Minutes a day. Apps that have a limit first, so the page doubles as an overview. */
@Composable
fun LimitsPage(prefs: Prefs, catalog: Catalog, exempt: Set<String>, off: List<Notice>, unsupportedBrowser: Boolean = false, change: ChangeRules, onPick: (AppItem) -> Unit, onSite: () -> Unit, onKeep: () -> Unit, onBack: () -> Unit) {
    val rules = prefs.chosen
    // Decided once, so rows never move under the finger.
    val first = remember { rules.daily }
    val (limited, others) = remember(catalog) {
        catalog.packages.filter { it.entry.pkg !in exempt }.sortedBy { it.entry.place !in distracting }.partition { it.entry.place in first }
    }
    val field = rememberTextFieldState()
    val whenUp = when {
        rules.block -> stringResource(R.string.limits_end_block)
        rules.extensions.daily == 0 -> stringResource(R.string.extensions_off)
        else -> stringResource(R.string.limits_end_extra, Scale.Minutes.name(rules.extensions.minutes))
    }
    val sites = remember(catalog, rules.limited) { catalog.sites(rules.limited) }
    val searchable = remember(limited, others, catalog, sites) { limited + others + catalog.feeds + sites }
    val found = remember(searchable, field.wanted) { if (field.wanted.isEmpty()) emptyList() else search(searchable, field.wanted) }
    ListPage(
        stringResource(R.string.daily_limits), onBack,
        "${stringResource(R.string.limits_note)} $whenUp", search = field,
    ) {
        if (field.wanted.isNotEmpty()) {
            items(found, key = { it.id }) { app -> NavRow(app.name, note = limitSummary(rules, app.entry.place)) { onPick(app) } }
            if (found.isEmpty()) item { Note(stringResource(R.string.no_match)) }
            item { ActionRow(stringResource(R.string.add_site), onClick = onSite) }
            return@ListPage
        }
        item { WaitingNote(prefs, onKeep); OffRows(off) }
        item {
            val starts = listOf(0, 3 * 60, 4 * 60, 5 * 60).let { if (rules.dayStart in it) it else it.dropLast(1) + rules.dayStart }
            ChoiceRow(
                stringResource(R.string.day_start), starts.map { at -> Choice(minuteTime(at), at == rules.dayStart) { change { it.copy(dayStart = at) } } },
                stringResource(R.string.day_start_note),
            )
        }
        if (limited.isNotEmpty()) item { Section(stringResource(R.string.limits_yours)) }
        items(limited, key = { it.id }) { app -> NavRow(app.name, note = limitSummary(rules, app.entry.place)) { onPick(app) } }
        if (catalog.feeds.isNotEmpty()) {
            item { Section(stringResource(R.string.shorts_section)) }
            items(catalog.feeds, key = { it.id }) { feed -> NavRow(feed.name, note = limitSummary(rules, feed.entry.pkg)) { onPick(feed) } }
        }
        item { Section(stringResource(R.string.sites_section)) }
        if (unsupportedBrowser) item { Note(stringResource(R.string.sites_unsupported_browser)) }
        items(sites, key = { it.id }) { site -> NavRow(site.name, note = limitSummary(rules, site.entry.place)) { onPick(site) } }
        item { ActionRow(stringResource(R.string.add_site), onClick = onSite) }
        item { Section(stringResource(if (limited.isEmpty()) R.string.apps_section else R.string.all_others)) }
        items(others, key = { it.id }) { app -> NavRow(app.name, note = limitSummary(rules, app.entry.place)) { onPick(app) } }
    }
}

/** A row of [offered] times of one [scale]. */
@Composable
private fun TimeChoices(title: String, scale: Scale, offered: List<Int>, selected: Int, onCustom: (Custom) -> Unit, note: String? = null, onSelect: (Int) -> Unit) =
    Times(title, offered.map { it to scale.name(it) }, selected, scale.name(selected), { onCustom(Custom(title, scale, selected, onSet = onSelect)) }, note, onSelect)

@Composable
fun LimitForm(app: AppItem, prefs: Prefs, blocked: String?, unsupportedBrowser: Boolean = false, change: ChangeRules, onCustom: (Custom) -> Unit, onBlock: () -> Unit) {
    val pkg = app.entry.place
    val rules = prefs.chosen
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        CardTitle(app.name, Modifier.padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 8.dp))
        if (unsupportedBrowser && Site.of(pkg) != null) Note(stringResource(R.string.sites_unsupported_browser))
        val waiting = pkg in rules.timed
        SwitchRow(stringResource(R.string.wait_first), waiting) { change { it.toggledTimed(pkg) } }
        if (waiting) {
            val title = stringResource(R.string.wait_first)
            Times(
                null, listOf(null to stringResource(R.string.as_usual)) + listOf(30, 60).map { it to Scale.Seconds.name(it) }, rules.ownWait[pkg], Scale.Seconds.name(rules.waitOf(pkg)),
                onCustom = { onCustom(Custom(title, Scale.Seconds, rules.waitOf(pkg)) { s -> change { it.withWait(pkg, s) } }) },
                note = stringResource(R.string.default_is, Scale.Seconds.name(rules.friction.wait)),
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
            note = shared?.let { stringResource(R.string.default_is, Scale.Daily.name(it)) },
        ) { minutes -> change { it.withBudget(pkg, minutes) } }
        WeekendChoices(stringResource(R.string.weekend), rules.weekend.budgets[pkg], own?.takeIf { it in 1 until Hours.DAY } ?: shared, onCustom) { m -> change { it.withWeekend(pkg, m) } }
        val sharedVisits = rules.sharedOpens(pkg)
        VisitChoices(
            rules.opens[pkg].takeIf { it != Rules.ANY || sharedVisits != null },
            listOfNotNull(
                null to if (sharedVisits == null) noLimit else stringResource(R.string.as_usual),
                if (sharedVisits == null) null else Rules.ANY to noLimit,
                5 to "5", if (sharedVisits == null) 10 to "10" else null,
            ),
            onCustom, sharedVisits?.let { stringResource(R.string.default_is_more, it) },
        ) { most -> change { it.withOpens(pkg, most) } }
        NavRow(stringResource(R.string.block_for), blocked, onClick = onBlock)
        if (prefs.wanted != null) Note(stringResource(R.string.slow_note))
    }
}

@Composable
fun TodayPage(review: Review, catalog: Catalog, counting: Boolean, keepsToday: Boolean, onAccess: () -> Unit, onClear: () -> Unit, onWeek: () -> Unit, onBack: () -> Unit) {
    fun name(pkg: String) = catalog.nameFor(pkg)
    val today = review.days.last()
    val used = remember(today) { today.apps.toList().filter { it.second.ms >= 60_000 }.sortedByDescending { it.second.ms } }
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
        items(used, key = { it.first }) { (pkg, use) ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = Grid.line).semantics(mergeDescendants = true) {}.padding(horizontal = Grid.edge, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
    val dayMeta = remember(review.days, locale) {
        review.days.map { day ->
            val dow = runCatching { LocalDate.parse(day.date).dayOfWeek }.getOrNull()
            (dow?.getDisplayName(TextStyle.FULL, locale) ?: day.date) to (dow?.getDisplayName(TextStyle.NARROW, locale) ?: "")
        }
    }
    val summary = review.days.mapIndexed { i, day ->
        stringResource(R.string.chart_day, dayMeta[i].first, duration(day.ms))
    }.joinToString(", ")
    val description = stringResource(R.string.week_chart_desc, summary)
    Row(
        Modifier.padding(top = 24.dp).widthIn(max = 420.dp).fillMaxWidth().clearAndSetSemantics {
            contentDescription = description
        },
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
                Label(dayMeta[i].second, Modifier.padding(top = 6.dp), size = 13.sp, color = Ink.dim, align = TextAlign.Center)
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
fun Fact(label: String, value: String) = Row(
    Modifier.fillMaxWidth().heightIn(min = Grid.line).semantics(mergeDescendants = true) {}.padding(horizontal = Grid.edge, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Label(label, Modifier.weight(1f).padding(end = 16.dp))
    Label(value, size = Type.note, color = Ink.dim, tabular = true)
}

@Composable
private fun BothWeeks(week: WeekBack) {
    val most = (week.days + week.before).max().coerceAtLeast(1)
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val summary = week.days.zip(week.before).mapIndexed { i, (now, then) ->
        val name = week.from.plusDays(i.toLong()).dayOfWeek.getDisplayName(TextStyle.FULL, locale)
        stringResource(R.string.both_weeks_chart_day, name, duration(now), duration(then))
    }.joinToString(", ")
    val description = stringResource(R.string.both_weeks_chart_desc, summary)
    Row(
        Modifier.padding(top = 28.dp).widthIn(max = 420.dp).fillMaxWidth().clearAndSetSemantics {
            contentDescription = description
        },
        Arrangement.spacedBy(10.dp), Alignment.Bottom,
    ) {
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
