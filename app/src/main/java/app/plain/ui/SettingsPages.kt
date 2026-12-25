package app.plain.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plain.BuildConfig
import app.plain.R
import app.plain.core.Act
import app.plain.core.Action
import app.plain.core.Align
import app.plain.core.AppItem
import app.plain.core.Catalog
import app.plain.core.ClockStyle
import app.plain.core.Face
import app.plain.core.Place
import app.plain.core.Prefs
import app.plain.core.Theme
import app.plain.core.Trigger
import app.plain.core.Weight
import kotlin.math.roundToInt

typealias Update = ((Prefs) -> Prefs) -> Unit

@Composable
fun SettingsPage(
    prefs: Prefs,
    catalog: Catalog,
    isDefaultHome: Boolean,
    accessEnabled: Boolean,
    update: Update,
    open: (SettingsTarget) -> Unit,
    onBack: () -> Unit,
) = ScrollPage(stringResource(R.string.settings), onBack) {
    Section(stringResource(R.string.section_home))
    NavRow(stringResource(R.string.look), stringResource(R.string.look_hint)) { open(SettingsTarget.Look) }
    NavRow(stringResource(R.string.gestures), stringResource(R.string.gestures_hint)) { open(SettingsTarget.Gestures) }
    NavRow(
        stringResource(R.string.home_apps), stringResource(R.string.count_of, catalog.favourites.size, Prefs.MAX_FAVOURITES),
    ) { open(SettingsTarget.HomeApps) }

    Section(stringResource(R.string.section_time))
    NavRow(stringResource(R.string.timed_apps), countOrNone(prefs.timed.size)) { open(SettingsTarget.Timed) }
    Choices(
        stringResource(R.string.pause_first),
        listOf(0, 3, 5, 15).map { it to if (it == 0) stringResource(R.string.off) else stringResource(R.string.seconds_short, it) },
        prefs.pauseSeconds,
    ) { s -> update { it.copy(pauseSeconds = s) } }

    Section(stringResource(R.string.section_phone))
    NavRow(stringResource(R.string.hidden_apps), countOrNone(catalog.hidden.size)) { open(SettingsTarget.Hidden) }
    NavRow(stringResource(R.string.default_home), stringResource(if (isDefaultHome) R.string.default_yes else R.string.default_no)) {
        open(SettingsTarget.DefaultHome)
    }
    NavRow(stringResource(R.string.accessibility), stringResource(if (accessEnabled) R.string.access_on else R.string.access_off)) {
        open(SettingsTarget.Access)
    }
    SwitchRow(stringResource(R.string.vibration), prefs.haptics) { on -> update { it.copy(haptics = on) } }
    NavRow(stringResource(R.string.licences), "${stringResource(R.string.version)} ${BuildConfig.VERSION_NAME}") { open(SettingsTarget.Licences) }
}

enum class SettingsTarget { Look, Gestures, HomeApps, Timed, Hidden, DefaultHome, Access, Licences }

@Composable
private fun countOrNone(n: Int) =
    if (n == 0) stringResource(R.string.none) else pluralStringResource(R.plurals.apps, n, n)

// ---- Look ----

/** Every change shows at once in a true, scaled-down copy of the real home screen. */
@Composable
fun LookPage(prefs: Prefs, catalog: Catalog, info: HomeInfo, update: Update, onBack: () -> Unit, frozenSnow: Long? = null) {
    Column(Modifier.fillMaxSize().background(Ink.back)) {
        Box(Modifier.fillMaxWidth().padding(top = 36.dp)) {
            Box(Modifier.padding(start = 10.dp)) { BackArrow(onBack) }
            HomePreview(
                prefs, catalog, info,
                Modifier.align(Alignment.TopCenter).padding(top = 4.dp).height(300.dp), frozenSnow,
            )
        }
        Column(
            Modifier.fillMaxSize().padding(top = 12.dp).fadingEdges(16.dp).verticalScroll(rememberScrollState()).navigationBarsPadding(),
        ) {
            Spacer(Modifier.height(10.dp))
            Choices(
                stringResource(R.string.theme),
                listOf(
                    Theme.Black to stringResource(R.string.theme_black), Theme.Graphite to stringResource(R.string.theme_graphite),
                    Theme.Paper to stringResource(R.string.theme_paper), Theme.Auto to stringResource(R.string.theme_auto),
                ), prefs.theme,
            ) { v -> update { it.copy(theme = v) } }
            Choices(
                stringResource(R.string.font),
                listOf(
                    Face.System to stringResource(R.string.font_system), Face.Figtree to "Figtree", Face.Jost to "Jost",
                    Face.Lora to "Lora", Face.Mono to "Mono",
                ), prefs.face, family = ::familyFor,
            ) { v -> update { it.copy(face = v) } }
            Choices(
                stringResource(R.string.weight),
                listOf(
                    Weight.Light to stringResource(R.string.weight_light), Weight.Regular to stringResource(R.string.weight_regular),
                    Weight.Medium to stringResource(R.string.weight_medium),
                ), prefs.weight,
            ) { v -> update { it.copy(weight = v) } }
            SliderRow(stringResource(R.string.text_size), prefs.textSp, Prefs.TEXT_RANGE) { v -> update { it.copy(textSp = v) } }
            SliderRow(stringResource(R.string.spacing), prefs.spacing, Prefs.SPACING_RANGE) { v -> update { it.copy(spacing = v) } }
            Choices(
                stringResource(R.string.align),
                listOf(
                    Align.Left to stringResource(R.string.left), Align.Center to stringResource(R.string.center),
                    Align.Right to stringResource(R.string.right),
                ), prefs.align,
            ) { v -> update { it.copy(align = v) } }
            Choices(
                stringResource(R.string.place),
                listOf(
                    Place.Top to stringResource(R.string.top), Place.Middle to stringResource(R.string.middle),
                    Place.Bottom to stringResource(R.string.bottom),
                ), prefs.place,
            ) { v -> update { it.copy(place = v) } }
            Choices(
                stringResource(R.string.clock),
                listOf(
                    ClockStyle.Ring to stringResource(R.string.clock_ring), ClockStyle.Large to stringResource(R.string.clock_large),
                    ClockStyle.Small to stringResource(R.string.clock_small), ClockStyle.Off to stringResource(R.string.off),
                ), prefs.clock,
            ) { v -> update { it.copy(clock = v) } }
            Choices(
                stringResource(R.string.snow),
                listOf(
                    app.plain.core.Snow.Off to stringResource(R.string.off),
                    app.plain.core.Snow.December to stringResource(R.string.snow_december),
                    app.plain.core.Snow.Always to stringResource(R.string.always),
                ), prefs.snow,
            ) { v -> update { it.copy(snow = v) } }
            Spacer(Modifier.height(8.dp))
            if (prefs.clock != ClockStyle.Off) {
                SwitchRow(stringResource(R.string.show_date), prefs.showDate) { v -> update { it.copy(showDate = v) } }
                SwitchRow(stringResource(R.string.show_battery), prefs.showBattery) { v -> update { it.copy(showBattery = v) } }
            }
            SwitchRow(stringResource(R.string.lowercase), prefs.lowercase) { v -> update { it.copy(lowercase = v) } }
            SwitchRow(stringResource(R.string.letter_index), prefs.letterIndex) { v -> update { it.copy(letterIndex = v) } }
            SwitchRow(stringResource(R.string.status_bar), prefs.statusBar) { v -> update { it.copy(statusBar = v) } }
            NavRow(stringResource(R.string.reset_look)) { update { it.withDefaultLook() } }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun HomePreview(prefs: Prefs, catalog: Catalog, info: HomeInfo, modifier: Modifier, frozenSnow: Long?) {
    val window = LocalWindowInfo.current.containerSize
    val scope = rememberCoroutineScope()
    val panes = remember { PaneState(scope) }
    val shape = RoundedCornerShape(20.dp)
    val items = catalog.favourites.ifEmpty { catalog.apps.take(5) }
    Box(
        modifier.clip(shape).border(1.dp, Ink.line, shape).layout { measurable, limits ->
            val scale = limits.maxHeight / window.height.toFloat()
            val child = measurable.measure(Constraints.fixed(window.width, window.height))
            layout((window.width * scale).roundToInt(), limits.maxHeight) {
                child.placeWithLayer(0, 0) {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            }
        }.clearAndSetSemantics { },
    ) {
        HomePane(info, prefs, items, catalog::nameOf, isDefaultHome = true, { false }, panes, HomeActions(), Modifier.background(Ink.back), frozenSnow)
        Box(Modifier.matchParentSize().pointerInput(Unit) { })
    }
}

// ---- Gestures ----

@Composable
private fun triggerName(trigger: Trigger) = stringResource(
    when (trigger) {
        Trigger.SwipeUp -> R.string.swipe_up
        Trigger.SwipeDown -> R.string.swipe_down
        Trigger.SwipeLeft -> R.string.swipe_left
        Trigger.SwipeRight -> R.string.swipe_right
        Trigger.DoubleTap -> R.string.double_tap
        Trigger.TapClock -> R.string.tap_clock
        Trigger.TapDate -> R.string.tap_date
        Trigger.LeftCorner -> R.string.left_corner
        Trigger.RightCorner -> R.string.right_corner
    },
)

@Composable
fun actionName(action: Action, appName: (String) -> String?): String = when (action.act) {
    Act.None -> stringResource(R.string.act_none)
    Act.Search -> stringResource(R.string.act_search)
    Act.Apps -> stringResource(R.string.act_apps)
    Act.App -> action.app?.let(appName) ?: stringResource(R.string.act_missing)
    Act.Notifications -> stringResource(R.string.act_notifications)
    Act.QuickSettings -> stringResource(R.string.act_quick)
    Act.Lock -> stringResource(R.string.act_lock)
    Act.Recents -> stringResource(R.string.act_recents)
    Act.Settings -> stringResource(R.string.act_settings)
    Act.Clock -> stringResource(R.string.act_clock)
    Act.Calendar -> stringResource(R.string.act_calendar)
    Act.Phone -> stringResource(R.string.phone)
    Act.Camera -> stringResource(R.string.camera)
}

@Composable
fun GesturesPage(prefs: Prefs, catalog: Catalog, onPick: (Trigger) -> Unit, onBack: () -> Unit) =
    ScrollPage(stringResource(R.string.gestures), onBack) {
        @Composable
        fun rows(vararg triggers: Trigger) = triggers.forEach { t ->
            NavRow(triggerName(t), actionName(prefs.action(t), catalog::nameOf)) { onPick(t) }
        }
        Section(stringResource(R.string.section_swipes))
        rows(Trigger.SwipeUp, Trigger.SwipeDown, Trigger.SwipeLeft, Trigger.SwipeRight)
        Section(stringResource(R.string.section_taps))
        rows(Trigger.DoubleTap, Trigger.TapClock, Trigger.TapDate)
        Section(stringResource(R.string.section_corners))
        rows(Trigger.LeftCorner, Trigger.RightCorner)
        Label(
            stringResource(R.string.hold_hint), Modifier.padding(horizontal = Grid.edge, vertical = 20.dp),
            size = 14.sp, color = Ink.dim, maxLines = 4, lineHeight = 21.sp,
        )
    }

@Composable
fun ActionPage(trigger: Trigger, prefs: Prefs, catalog: Catalog, onSet: (Action) -> Unit, onPickApp: () -> Unit, onBack: () -> Unit) =
    ScrollPage(triggerName(trigger), onBack) {
        val now = prefs.action(trigger)
        (Act.entries - Act.None + Act.None).forEach { act ->
            when (act) {
                Act.App -> PickRow(
                    stringResource(R.string.act_app), now.act == Act.App,
                    detail = if (now.act == Act.App) actionName(now, catalog::nameOf) else null, onClick = onPickApp,
                )
                else -> PickRow(actionName(Action(act), catalog::nameOf), now.act == act) { onSet(Action(act)) }
            }
        }
    }

// ---- Lists of apps ----

@Composable
private fun ListPage(title: String, onBack: () -> Unit, note: String? = null, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(Modifier.fillMaxSize().background(Ink.back)) {
        PageTop(title, onBack)
        if (note != null) Label(note, Modifier.padding(horizontal = Grid.edge).padding(bottom = 10.dp), size = 15.sp, color = Ink.dim, maxLines = 3, lineHeight = 22.sp)
        LazyColumn(Modifier.fillMaxSize().fadingEdges(12.dp), contentPadding = PaddingValues(top = 8.dp, bottom = bottom + 40.dp), content = content)
    }
}

@Composable
fun PickAppPage(trigger: Trigger, apps: List<AppItem>, chosen: String?, onPick: (AppItem) -> Unit, onBack: () -> Unit) =
    ListPage(triggerName(trigger), onBack) {
        items(apps, key = { it.id }) { app -> PickRow(app.name, app.id == chosen) { onPick(app) } }
    }

@Composable
fun HomeAppsPage(catalog: Catalog, onToggle: (AppItem) -> Unit, onBack: () -> Unit) {
    val chosen = catalog.favourites.map { it.id }.toSet()
    val full = chosen.size >= Prefs.MAX_FAVOURITES
    ListPage(
        stringResource(R.string.home_apps), onBack,
        "${stringResource(R.string.count_of, chosen.size, Prefs.MAX_FAVOURITES)}. ${stringResource(R.string.reorder_hint)}",
    ) {
        items(catalog.apps, key = { it.id }) { app ->
            val on = app.id in chosen
            PickRow(app.name, on, enabled = on || !full) { onToggle(app) }
        }
    }
}

@Composable
fun TimedPage(apps: List<AppItem>, timed: Set<String>, onToggle: (AppItem) -> Unit, onBack: () -> Unit) =
    ListPage(stringResource(R.string.timed_apps), onBack, stringResource(R.string.timed_note)) {
        items(apps, key = { it.id }) { app -> PickRow(app.name, app.entry.pkg in timed) { onToggle(app) } }
    }

@Composable
fun HiddenPage(apps: List<AppItem>, onOptions: (AppItem) -> Unit, onBack: () -> Unit) = ListPage(
    stringResource(R.string.hidden_apps), onBack, if (apps.isEmpty()) stringResource(R.string.none_hidden) else null,
) {
    items(apps, key = { it.id }) { app -> NavRow(app.name) { onOptions(app) } }
}

/** Shown before Android's own screen, so it is clear what is being granted and why. */
@Composable
fun AccessPage(onOpen: () -> Unit, onAppInfo: () -> Unit, onBack: () -> Unit) =
    ScrollPage(stringResource(R.string.access_title), onBack) {
        Label(
            stringResource(R.string.access_body), Modifier.padding(horizontal = Grid.edge, vertical = 8.dp),
            maxLines = 40, lineHeight = 26.sp,
        )
        PillButton(stringResource(R.string.access_open), Modifier.fillMaxWidth().padding(horizontal = Grid.edge, vertical = 20.dp), onClick = onOpen)
        Label(
            stringResource(R.string.access_restricted), Modifier.padding(horizontal = Grid.edge),
            size = 14.sp, color = Ink.dim, maxLines = 12, lineHeight = 21.sp,
        )
        NavRow(stringResource(R.string.app_info), onClick = onAppInfo)
    }

@Composable
fun LicencesPage(onBack: () -> Unit) = ScrollPage(stringResource(R.string.licences), onBack) {
    val assets = LocalContext.current.assets
    val texts = remember {
        listOf("figtree", "jost", "lora", "mono").map { name ->
            assets.open("licenses/$name-OFL.txt").bufferedReader().use { it.readText() }
        }
    }
    texts.forEach {
        Label(it, Modifier.padding(horizontal = Grid.edge, vertical = 16.dp), size = 12.sp, color = Ink.dim, maxLines = Int.MAX_VALUE, lineHeight = 17.sp)
    }
}
