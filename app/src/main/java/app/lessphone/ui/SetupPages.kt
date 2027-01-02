package app.lessphone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lessphone.R
import app.lessphone.core.Act
import app.lessphone.core.AppItem
import app.lessphone.core.Catalog
import app.lessphone.core.Level
import app.lessphone.core.Prefs
import app.lessphone.core.Rules
import app.lessphone.core.SetupStep
import app.lessphone.core.Trigger
import app.lessphone.core.distracting
import app.lessphone.core.search

/** What the guide needs from outside. Which step is shown is kept in [Prefs], so a trip to Android's settings never loses the place. */
@Immutable
class SetupActions(
    val go: (SetupStep) -> Unit,
    /** Sets up the home screen or, with true, only the pauses and limits beside the one there is. */
    val begin: (keepHome: Boolean) -> Unit,
    val finish: () -> Unit,
    val toggleHome: (AppItem) -> Unit,
    val openFolder: (AppItem) -> Unit,
    val newFolder: () -> Unit,
    val toggleSlow: (AppItem) -> Unit,
    /** How the chosen apps are slowed down from now on. Null leaves them open. */
    val strict: (((Rules) -> Rules)?) -> Unit,
    /** Any number that is not on offer. */
    val custom: (Custom) -> Unit,
    val openAccess: () -> Unit,
    val appInfo: () -> Unit,
    val makeHome: () -> Unit,
    val homeSettings: () -> Unit,
    /** Changes what a gesture or a bottom bar shortcut does. */
    val edit: (Trigger) -> Unit,
    /** Opens a page of settings on top of the guide. */
    val open: (SettingsTarget) -> Unit,
    val practice: () -> Unit,
)

/** The first start, one question a page. Can be taken again from settings. */
@Composable
fun SetupPage(step: SetupStep, prefs: Prefs, catalog: Catalog, slowable: Set<String>, access: Boolean, isHome: Boolean, protected: Boolean, act: SetupActions) {
    val slowed = prefs.slowed(slowable)
    val route = prefs.setupRoute(step, slowed.isNotEmpty())
    val at = Progress(route.indexOf(step), route.size - 1)
    val before = { act.go(prefs.setupBefore(step, slowed.isNotEmpty())) }
    when (step) {
        SetupStep.Welcome -> Frame(
            at, stringResource(R.string.setup_welcome), stringResource(R.string.setup_welcome_note), null,
            stringResource(R.string.setup_begin), { act.begin(false) }, stringResource(R.string.setup_skip) to act.finish,
        ) {
            item { Point(stringResource(R.string.setup_point_home), stringResource(R.string.setup_point_home_note)) }
            item { Point(stringResource(R.string.setup_point_pause), stringResource(R.string.setup_point_pause_note)) }
            item { Point(stringResource(R.string.setup_point_limits), stringResource(R.string.setup_point_limits_note)) }
            item { Point(stringResource(R.string.setup_point_private), stringResource(R.string.setup_point_private_note)) }
            item { NavRow(stringResource(R.string.keep_home), note = stringResource(R.string.keep_home_note)) { act.begin(true) } }
        }

        SetupStep.HomeApps -> {
            val choices = rememberHomeChoices(prefs, catalog)
            val field = rememberTextFieldState()
            val found = remember(choices.catalog.apps, field.wanted) {
                if (field.wanted.isEmpty()) emptyList() else search(choices.catalog.apps, field.wanted)
            }
            Frame(
                at, stringResource(R.string.setup_home), stringResource(R.string.setup_home_note, Prefs.MAX_FAVOURITES), before,
                if (choices.chosen.isEmpty()) stringResource(R.string.setup_without) else stringResource(R.string.setup_next), { act.go(SetupStep.Distracting) },
                search = field, count = stringResource(R.string.count_of, choices.chosen.size, Prefs.MAX_FAVOURITES),
            ) { homeChoices(choices, prefs, field.wanted, act.toggleHome, act.openFolder, act.newFolder, found) }
        }

        SetupStep.Distracting -> {
            val first = remember { slowed }
            val apps = remember(catalog) {
                (catalog.sites(first) + catalog.packages.filter { it.entry.place in slowable })
                    .distinctBy { it.id }.sortedBy { if (it.entry.place in first) 0 else if (it.entry.place in distracting) 1 else 2 }
            }
            val field = rememberTextFieldState()
            val found = remember(apps, field.wanted) { search(apps, field.wanted) }
            Frame(
                at, stringResource(R.string.setup_slow), stringResource(R.string.setup_slow_note), before,
                if (slowed.isEmpty()) stringResource(R.string.setup_without) else stringResource(R.string.setup_next),
                // Without an app there is nothing to be strict with or watch.
                {
                    act.go(
                        if (slowed.isEmpty()) {
                            if (prefs.keepHome) SetupStep.Finish else SetupStep.DefaultHome
                        } else SetupStep.Level,
                    )
                }, search = field,
            ) {
                if (found.isEmpty()) item { Note(stringResource(R.string.no_match)) }
                items(found, key = { it.id }) { app -> PickRow(app.name, app.entry.place in slowed) { act.toggleSlow(app) } }
            }
        }

        SetupStep.Level -> {
            val rules = prefs.chosen
            val tuned = remember { rules.timed.isNotEmpty() && rules.level == null }
            var choice by remember { mutableStateOf(if (tuned) Strictness.Custom else Strictness.of(rules.level.takeIf { rules.timed.isNotEmpty() } ?: Level.Medium)) }
            // Only a draft until "Continue". It starts from what the user has tuned before, or from the middle.
            var friction by remember { mutableStateOf(if (tuned) rules.friction else Level.Medium.friction) }
            var block by remember { mutableStateOf(if (tuned) rules.block else Level.Medium.block) }
            val list = rememberLazyListState()
            var picked by remember { mutableStateOf(false) }
            // Its numbers open below it, so they are brought into view.
            LaunchedEffect(picked, choice) { if (picked && choice == Strictness.Custom) list.animateScrollToItem(HEADER + choice.ordinal) }
            val levelRoute = prefs.setupRoute(step, slowed.isNotEmpty(), asksAccess = choice != Strictness.None)
            val levelAt = Progress(levelRoute.indexOf(step), levelRoute.size - 1)
            Frame(
                levelAt, stringResource(R.string.setup_level), stringResource(R.string.setup_level_note, slowedNames(catalog, slowed)),
                before, stringResource(R.string.setup_next),
                {
                    val level = choice.level
                    act.strict(
                        when {
                            level != null -> { r -> r.at(level) }
                            choice == Strictness.Custom -> { r -> r.copy(friction = friction, block = block) }
                            else -> null
                        },
                    )
                },
                list = list,
            ) {
                Strictness.entries.forEach { option ->
                    item(key = option) {
                        val level = option.level
                        PickRow(
                            if (option == Strictness.None) stringResource(R.string.setup_no_limits) else levelName(level),
                            option == choice,
                            when {
                                level != null -> frictionSummary(level.friction, level.block)
                                option == Strictness.None -> stringResource(R.string.setup_no_limits_note)
                                option == choice -> frictionSummary(friction, block)
                                else -> stringResource(R.string.tune_note)
                            },
                        ) { choice = option; picked = true }
                        if (option == Strictness.Custom && option == choice) Column {
                            FrictionChoices(friction, act.custom) { friction = friction.it() }
                            BlockChoices(block, friction, rules.extensions, act.custom, { block = it }) { friction = friction.it() }
                            Hairline(Modifier.padding(horizontal = Grid.edge, vertical = 10.dp))
                        }
                    }
                }
                item { Section(stringResource(R.string.setup_example)) }
                item { Note(stringResource(R.string.setup_example_note)) }
            }
        }

        SetupStep.Access -> {
            val next = { act.go(if (prefs.keepHome) SetupStep.Finish else SetupStep.DefaultHome) }
            Frame(
                at, stringResource(R.string.setup_access), if (access) stringResource(R.string.setup_access_on) else null,
                before,
                stringResource(if (access) R.string.setup_next else R.string.access_open), if (access) next else act.openAccess,
                if (access) null else stringResource(R.string.not_now) to next,
            ) {
                if (!access) {
                    item { Spacer(Modifier.height(8.dp)) }
                    item { Body(stringResource(R.string.access_body)) }
                    if (prefs.keepHome) item { Body(stringResource(R.string.keep_home_access)) }
                    if (protected) item { Body(stringResource(R.string.protected_note)) }
                    item { AccessSteps(stringResource(R.string.app_name), act.appInfo, restrictedFirst = true) }
                }
            }
        }

        SetupStep.DefaultHome -> Frame(
            at, stringResource(R.string.setup_default), stringResource(if (isHome) R.string.setup_default_on else R.string.setup_default_note),
            before,
            stringResource(if (isHome) R.string.setup_next else R.string.setup_default_choose), if (isHome) ({ act.go(SetupStep.Finish) }) else act.makeHome,
            if (isHome) null else stringResource(R.string.not_now) to { act.go(SetupStep.Finish) },
        ) {
            if (!isHome) {
                // Android stops showing its question once it was turned down twice, without a word.
                item { NavRow(stringResource(R.string.setup_default_settings), note = stringResource(R.string.setup_default_settings_note), onClick = act.homeSettings) }
            }
            item { Note(stringResource(R.string.setup_default_undo)) }
        }

        SetupStep.Finish -> Frame(
            at, stringResource(R.string.setup_done), stringResource(if (prefs.keepHome) R.string.keep_home_done_note else R.string.setup_done_note), before,
            stringResource(if (prefs.keepHome) R.string.done else R.string.setup_finish), act.finish,
        ) {
            if (prefs.rules.limited.isNotEmpty() && !access) item {
                NavRow(stringResource(R.string.limits_off), note = stringResource(R.string.limits_off_hint)) { act.go(SetupStep.Access) }
            }
            if (prefs.keepHome) {
                if (isHome) item { StillHomeRow(act.homeSettings) }
            } else {
                fun rows(vararg triggers: Trigger) = items(triggers.toList(), key = { it }) {
                    NavRow(triggerName(it), actionName(prefs.action(it), catalog::nameOf)) { act.edit(it) }
                }
                item { Section(stringResource(R.string.setup_around)) }
                if (prefs.practice().isNotEmpty()) item { NavRow(stringResource(R.string.practice_again), onClick = act.practice) }
                rows(Trigger.SwipeUp, Trigger.SwipeDown, Trigger.SwipeLeft, Trigger.SwipeRight, Trigger.DoubleTap)
                item { Section(stringResource(R.string.section_corners)) }
                rows(Trigger.LeftCorner, Trigger.BottomCenter, Trigger.RightCorner)
                item { Section(stringResource(R.string.setup_hold)) }
                item { Point(stringResource(R.string.setup_hold_app), stringResource(R.string.setup_hold_app_note)) }
                item { Point(stringResource(R.string.setup_hold_empty), stringResource(R.string.setup_hold_empty_note)) }
            }
            item { Section(stringResource(if (prefs.keepHome) R.string.keep_home_more else R.string.setup_more)) }
            listOf(
                Triple(SettingsTarget.Slow, R.string.slow_down, R.string.setup_more_slow),
                Triple(SettingsTarget.Limits, R.string.daily_limits, R.string.daily_limits_row),
                Triple(SettingsTarget.Hours, R.string.closed_hours, R.string.closed_hours_row),
                Triple(SettingsTarget.Quiet, R.string.quiet, R.string.quiet_row_note),
            ).forEach { (target, title, about) ->
                item { NavRow(stringResource(title), note = stringResource(about)) { act.open(target) } }
            }
        }
    }
}

/** The title and the note come before everything else on a page. */
private const val HEADER = 2

/** The answers to "how strict?". [level] is null where there is none to set. */
private enum class Strictness(val level: Level? = null) {
    Light(Level.Light), Medium(Level.Medium), Strict(Level.Strict), Custom, None;

    companion object {
        fun of(level: Level) = entries.first { it.level == level }
    }
}

/** The names of what is slowed down, as one line of text. */
@Composable
fun slowedNames(catalog: Catalog, places: Set<String>): String = remember(catalog, places) {
    places.map(catalog::nameFor).sortedBy { it.lowercase() }.joinToString(", ")
}

/** Where to find the switch among Android's settings. [service] is the name it has there. */
@Composable
fun AccessSteps(service: String, onAppInfo: () -> Unit, restrictedFirst: Boolean = false) = Column {
    @Composable
    fun restricted() {
        Section(stringResource(R.string.access_blocked))
        NavRow(stringResource(R.string.app_info), note = stringResource(R.string.access_restricted), onClick = onAppInfo)
    }
    @Composable
    fun steps() {
        Section(stringResource(R.string.access_steps))
        listOf(
            stringResource(R.string.access_step_find, service), stringResource(R.string.access_step_on), stringResource(R.string.access_step_back),
        ).forEachIndexed { i, text ->
            Row(Modifier.fillMaxWidth().padding(horizontal = Grid.edge, vertical = 6.dp)) {
                Label("${i + 1}", Modifier.widthIn(min = 26.dp), size = Type.note, color = Ink.dim, lineHeight = 22.sp, tabular = true)
                Label(text, size = Type.note, maxLines = 8, lineHeight = 22.sp)
            }
        }
    }
    if (restrictedFirst) {
        restricted()
        steps()
    } else {
        steps()
        restricted()
    }
}

@Composable
private fun Body(text: String) = Label(text, Modifier.padding(horizontal = Grid.edge, vertical = 8.dp), maxLines = 40, lineHeight = 26.sp)

/** Something to know, with nothing to tap. */
@Composable
private fun Point(title: String, text: String) = Column(Modifier.fillMaxWidth().padding(horizontal = Grid.edge, vertical = 10.dp)) {
    Label(title, maxLines = 2)
    Label(text, Modifier.padding(top = 4.dp), size = Type.note, color = Ink.dim, maxLines = 8, lineHeight = 22.sp)
}

/** How far along the guide is. The welcome is 0 and not a step yet. */
private class Progress(val step: Int, val last: Int)

@Composable
private fun Frame(
    at: Progress, title: String, note: String?, onBack: (() -> Unit)?, button: String, onButton: () -> Unit,
    second: Pair<String, () -> Unit>? = null, search: TextFieldState? = null, count: String? = null,
    list: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit,
) = Column(
    // Swipes on an empty part must not reach home underneath.
    Modifier.fillMaxSize().background(Ink.back).pointerInput(Unit) { }.sidePadding().readable().navigationBarsPadding().imePadding(),
) {
    Column(Modifier.fillMaxWidth().padding(top = topBarClearance(36.dp))) {
        Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 10.dp)) {
            if (onBack != null) Box(Modifier.align(Alignment.CenterStart)) { BackArrow(onBack) }
            if (at.step > 0) Label(
                stringResource(R.string.setup_step, at.step, at.last), Modifier.align(Alignment.Center), size = 14.sp, color = Ink.dim,
            )
        }
        if (at.step > 0) Box(Modifier.padding(horizontal = Grid.edge).fillMaxWidth().height(2.dp).background(Ink.line)) {
            Box(Modifier.fillMaxWidth(at.step / at.last.toFloat()).fillMaxHeight().background(Ink.text))
        }
    }
    // Below the title and its note.
    if (search != null) SearchMoves(search, list, if (note == null) 1 else HEADER)
    // The search box stays at the top, so nothing may fade there.
    LazyColumn(
        Modifier.weight(1f).fillMaxWidth().fadingEdges(if (search == null) 12.dp else 0.dp, 24.dp), list,
        contentPadding = PaddingValues(top = if (search == null) 20.dp else 0.dp, bottom = 28.dp),
    ) {
        item {
            Label(
                title, Modifier.padding(horizontal = Grid.edge).padding(top = if (search == null) 0.dp else 20.dp).semantics { heading() }, size = 28.sp, weight = FontWeight.Light, maxLines = 5, lineHeight = 35.sp,
            )
        }
        if (note != null) item {
            Label(note, Modifier.padding(horizontal = Grid.edge).padding(top = 12.dp, bottom = 10.dp), size = Type.note, color = Ink.dim, maxLines = 14, lineHeight = 22.sp)
        }
        if (search != null) stickyHeader {
            Column(Modifier.fillMaxWidth().background(Ink.back).padding(horizontal = Grid.edge).padding(top = 10.dp, bottom = 6.dp)) {
                SearchField(search)
                if (count != null) Label(count, Modifier.padding(top = 10.dp), size = 13.sp, color = Ink.dim, tabular = true)
            }
        }
        content()
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 8.dp, bottom = 16.dp)) {
        PillButton(button, Modifier.fillMaxWidth(), onClick = onButton)
        if (second != null) OutlineButton(second.first, Modifier.fillMaxWidth().padding(top = 10.dp), onClick = second.second)
    }
}
