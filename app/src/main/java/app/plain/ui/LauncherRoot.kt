package app.plain.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plain.R
import app.plain.core.Act
import app.plain.core.Action
import app.plain.core.AppEntry
import app.plain.core.AppItem
import app.plain.core.Catalog
import app.plain.core.Prefs
import app.plain.core.Trigger
import kotlinx.coroutines.flow.StateFlow

/** Everything the screens need from Android, so they can be tested without a device. */
interface LauncherHost {
    val prefs: StateFlow<Prefs>
    val catalog: StateFlow<Catalog>

    fun update(transform: (Prefs) -> Prefs)
    fun launch(app: AppEntry)
    fun startSession(pkg: String, minutes: Int)
    fun sessionRunning(pkg: String): Boolean
    fun showInfo(app: AppEntry)
    fun uninstall(app: AppEntry)
    fun openClock()
    fun openCalendar()
    fun openPhone()
    fun openCamera()
    fun openNotifications()
    fun openQuickSettings()
    fun showRecents(): Boolean
    fun searchWeb(query: String)
    fun lockScreen(): Boolean
    fun isDefaultHome(): Boolean
    fun requestDefaultHome()
    fun openHomeSettings()
    fun isAccessEnabled(): Boolean
    fun openAccessSettings()
    fun showOwnInfo()
}

/** What is stacked on top of home and the app list. [depth] decides which way pages slide. */
private sealed interface Layer {
    sealed interface Page : Layer { val depth: Int }
    sealed interface Panel : Layer

    data object Home : Page { override val depth = 0 }
    data class Ask(val app: AppItem) : Page { override val depth = 1 }
    data object Settings : Page { override val depth = 1 }
    data class Sub(val target: SettingsTarget) : Page { override val depth = 2 }
    data class ActionFor(val trigger: Trigger) : Page { override val depth = 3 }
    data class PickApp(val trigger: Trigger) : Page { override val depth = 4 }
    data object Access : Page { override val depth = 5 }
    data class Menu(val app: AppItem) : Panel
    data class Rename(val app: AppItem) : Panel
}

@Composable
fun LauncherRoot(
    host: LauncherHost,
    homePresses: Int,
    info: HomeInfo = rememberHomeInfo(),
    frozenSnow: Long? = null,
) {
    val prefs by host.prefs.collectAsStateWithLifecycle()
    val catalog by host.catalog.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val panes = remember { PaneState(scope) }
    val layers = remember { mutableStateListOf<Layer>() }
    var isDefaultHome by remember { mutableStateOf(host.isDefaultHome()) }
    var accessEnabled by remember { mutableStateOf(host.isAccessEnabled()) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        isDefaultHome = host.isDefaultHome()
        accessEnabled = host.isAccessEnabled()
        if (accessEnabled) layers.remove(Layer.Access)
    }
    // Reset while out of sight, so coming back is always instantly home.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        panes.snapHome()
        layers.removeAll { it is Layer.Panel || it is Layer.Ask }
    }
    LaunchedEffect(homePresses) {
        if (homePresses > 0) {
            layers.clear()
            panes.animateTo(false)
        }
    }
    BackHandler(enabled = layers.isEmpty()) { panes.animateTo(false) }

    fun back() { layers.removeLastOrNull() }

    fun open(app: AppItem) {
        val pkg = app.entry.pkg
        if (pkg in prefs.timed && !host.sessionRunning(pkg)) layers.add(Layer.Ask(app)) else host.launch(app.entry)
    }

    fun needAccess() {
        accessEnabled = host.isAccessEnabled()
        if (!accessEnabled && Layer.Access !in layers) layers.add(Layer.Access)
    }

    fun perform(trigger: Trigger) {
        val action = prefs.action(trigger)
        when (action.act) {
            Act.None -> Unit
            Act.Search -> panes.openWith(keyboard = true)
            Act.Apps -> panes.openWith(keyboard = false)
            // An app that was uninstalled: offer to choose another instead of doing nothing.
            Act.App -> catalog.find(action.app)?.let(::open) ?: layers.add(Layer.PickApp(trigger)).let { }
            Act.Notifications -> host.openNotifications()
            Act.QuickSettings -> host.openQuickSettings()
            Act.Lock -> if (!host.lockScreen()) needAccess()
            Act.Recents -> if (!host.showRecents()) needAccess()
            Act.Settings -> layers.add(Layer.Settings).let { }
            Act.Clock -> host.openClock()
            Act.Calendar -> host.openCalendar()
            Act.Phone -> host.openPhone()
            Act.Camera -> host.openCamera()
        }
    }

    fun toggleTimed(app: AppItem) {
        val adding = app.entry.pkg !in prefs.timed
        host.update { it.toggledTimed(app.entry.pkg) }
        // The launcher can ask by itself, but only the service can tell when time is up.
        if (adding) needAccess()
    }

    fun setAction(trigger: Trigger, action: Action) {
        host.update { it.withAction(trigger, action) }
        layers.removeAll { it is Layer.PickApp || it is Layer.ActionFor }
    }

    val homeActions = HomeActions(
        launch = ::open,
        options = { layers.add(Layer.Menu(it)) },
        reorder = { order -> host.update { it.reordered(order) } },
        trigger = ::perform,
        settings = { layers.add(Layer.Settings) },
        chooseApps = { layers.add(Layer.Sub(SettingsTarget.HomeApps)) },
        openList = { panes.openWith(keyboard = false) },
        makeDefault = host::requestDefaultHome,
    )

    PlainTheme(prefs) {
        // TalkBack must not wander into what is underneath an open page or menu.
        val underneath = if (layers.isEmpty()) Modifier else Modifier.clearAndSetSemantics { }
        Box(Modifier.fillMaxSize().background(Ink.back)) {
            HomePane(
                info, prefs, catalog.favourites, catalog::nameOf, isDefaultHome,
                covered = { layers.any { it is Layer.Page } },
                panes, homeActions,
                Modifier.pane({ panes.progress < 1f }) {
                    val p = panes.progress
                    alpha = 1f - 0.75f * p
                    scaleX = 1f - 0.06f * p
                    scaleY = scaleX
                }.then(underneath),
                frozenSnow,
            )
            DrawerPane(
                catalog, prefs.letterIndex,
                panes,
                onLaunch = ::open,
                onOptions = { layers.add(Layer.Menu(it)) },
                onSettings = { layers.add(Layer.Settings) },
                onSearchWeb = host::searchWeb,
                Modifier.pane({ panes.progress > 0f }) {
                    // A solid sheet that follows the finger in from the side it was pulled from.
                    val away = 1f - panes.progress
                    when (panes.side) {
                        Side.Bottom -> translationY = away * size.height
                        Side.Top -> translationY = -away * size.height
                        Side.Right -> translationX = away * size.width
                        Side.Left -> translationX = -away * size.width
                    }
                    shape = RoundedCornerShape((away * 200f).coerceAtMost(28f).dp)
                    clip = away > 0f
                }.background(Ink.back).sheetEdge(panes, Ink.line).then(underneath),
            )

            val page: Layer.Page = layers.lastOrNull { it is Layer.Page } as Layer.Page? ?: Layer.Home
            AnimatedContent(
                page,
                transitionSpec = {
                    val way = if (targetState.depth >= initialState.depth) 1 else -1
                    val move = spring<IntOffset>(Spring.DampingRatioNoBouncy, 700f)
                    (fadeIn(tween(170)) + slideInHorizontally(move) { way * it / 9 }) togetherWith
                        (fadeOut(tween(130)) + slideOutHorizontally(move) { -way * it / 9 })
                },
                label = "page",
            ) { shown ->
                when (shown) {
                    Layer.Home -> Unit
                    Layer.Settings -> SettingsPage(
                        prefs, catalog, isDefaultHome, accessEnabled, host::update,
                        open = { target ->
                            when (target) {
                                SettingsTarget.DefaultHome -> host.openHomeSettings()
                                SettingsTarget.Access -> if (accessEnabled) host.openAccessSettings() else needAccess()
                                else -> layers.add(Layer.Sub(target))
                            }
                        },
                        onBack = ::back,
                    )
                    is Layer.Sub -> when (shown.target) {
                        SettingsTarget.Look -> LookPage(prefs, catalog, info, host::update, ::back, frozenSnow)
                        SettingsTarget.Gestures -> GesturesPage(prefs, catalog, { layers.add(Layer.ActionFor(it)) }, ::back)
                        SettingsTarget.HomeApps -> HomeAppsPage(
                            catalog,
                            { app -> host.update { if (app.id in it.favourites) it.withoutFavourite(app.id) else it.withFavourite(app.id) } },
                            ::back,
                        )
                        SettingsTarget.Timed -> TimedPage(catalog.all, prefs.timed, ::toggleTimed, ::back)
                        SettingsTarget.Hidden -> HiddenPage(catalog.hidden, { layers.add(Layer.Menu(it)) }, ::back)
                        SettingsTarget.Licences -> LicencesPage(::back)
                        else -> Unit
                    }
                    is Layer.ActionFor -> ActionPage(
                        shown.trigger, prefs, catalog, { setAction(shown.trigger, it) }, { layers.add(Layer.PickApp(shown.trigger)) }, ::back,
                    )
                    is Layer.PickApp -> PickAppPage(
                        shown.trigger, catalog.apps, prefs.action(shown.trigger).app,
                        { setAction(shown.trigger, Action(Act.App, it.id)) }, ::back,
                    )
                    Layer.Access -> AccessPage(host::openAccessSettings, host::showOwnInfo, ::back)
                    is Layer.Ask -> {
                        val pkg = shown.app.entry.pkg
                        AskTime(
                            shown.app.name, timeUp = false, prefs.pauseSeconds, prefs.lastMinutes[pkg],
                            onPick = { minutes ->
                                host.update { it.copy(lastMinutes = it.lastMinutes + (pkg to minutes)) }
                                host.startSession(pkg, minutes)
                                host.launch(shown.app.entry)
                            },
                            onClose = { layers.remove(shown) },
                        )
                    }
                }
            }

            Sheet(layers.lastOrNull() as? Layer.Panel, onDismiss = ::back) { panel ->
                when (panel) {
                    is Layer.Menu -> AppMenu(
                        panel.app,
                        menuFor(
                            panel.app, prefs, catalog, host,
                            onTimed = ::toggleTimed,
                            onRename = { layers.add(Layer.Rename(panel.app)) },
                            close = { layers.remove(panel) },
                        ),
                    )
                    is Layer.Rename -> RenameForm(panel.app) { name ->
                        host.update { it.renamed(panel.app.id, name, panel.app.entry.label) }
                        layers.remove(panel)
                    }
                }
            }
        }
    }
    // Declared last so it wins over the handler above.
    BackHandler(enabled = layers.isNotEmpty()) { back() }
}

@Composable
private fun menuFor(
    app: AppItem,
    prefs: Prefs,
    catalog: Catalog,
    host: LauncherHost,
    onTimed: (AppItem) -> Unit,
    onRename: () -> Unit,
    close: () -> Unit,
): List<MenuChoice> = buildList {
    @Composable
    fun choice(label: Int, enabled: Boolean = true, action: () -> Unit) {
        add(MenuChoice(stringResource(label), enabled) { close(); action() })
    }

    val hidden = app.id in prefs.hidden
    when {
        hidden -> Unit
        app.id in prefs.favourites -> choice(R.string.remove_home) { host.update { it.withoutFavourite(app.id) } }
        catalog.favourites.size >= Prefs.MAX_FAVOURITES -> choice(R.string.home_full, enabled = false) { }
        else -> choice(R.string.add_home) { host.update { it.withFavourite(app.id) } }
    }
    choice(R.string.rename, action = onRename)
    choice(if (app.entry.pkg in prefs.timed) R.string.ask_time_off else R.string.ask_time_on) { onTimed(app) }
    choice(if (hidden) R.string.unhide else R.string.hide) { host.update { it.toggledHidden(app.id) } }
    choice(R.string.app_info) { host.showInfo(app.entry) }
    if (!app.entry.system) choice(R.string.uninstall) { host.uninstall(app.entry) }
}

/**
 * Keeps a pane composed and measured so it opens without a hitch, but leaves it out of drawing,
 * touch and TalkBack while [shown] is false.
 */
@Composable
private fun Modifier.pane(
    shown: () -> Boolean,
    look: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit,
): Modifier {
    val visible = remember { derivedStateOf(shown) }
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { if (visible.value) placeable.place(0, 0) }
    }.graphicsLayer(look)
}

/** A hairline around the moving sheet, so it reads as one even on pure black. Gone once it is open. */
private fun Modifier.sheetEdge(panes: PaneState, line: Color): Modifier = drawWithContent {
    drawContent()
    val away = 1f - panes.progress
    if (away > 0f) drawRoundRect(
        line, cornerRadius = CornerRadius((away * 200f).coerceAtMost(28f).dp.toPx()),
        style = Stroke(1.5.dp.toPx()), alpha = (away * 12f).coerceAtMost(1f),
    )
}
