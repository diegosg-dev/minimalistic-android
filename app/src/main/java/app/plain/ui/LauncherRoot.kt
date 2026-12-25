package app.plain.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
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
import app.plain.core.Day
import java.time.LocalDate
import app.plain.core.Action
import app.plain.core.AppDay
import app.plain.core.AppEntry
import app.plain.core.AppItem
import app.plain.core.Arrival
import app.plain.core.Catalog
import app.plain.core.Feed
import app.plain.core.Folder
import app.plain.core.Hours
import app.plain.core.Prefs
import app.plain.core.Prompt
import app.plain.core.Quiet
import app.plain.core.Review
import app.plain.core.Rules
import app.plain.core.Spent
import app.plain.core.Trigger
import app.plain.core.WeekBack
import app.plain.core.distracting
import app.plain.core.ownerOf
import app.plain.core.pastLimit
import app.plain.core.waitFor
import app.plain.service.Held
import app.plain.service.PlainService
import kotlinx.coroutines.flow.StateFlow

/** Everything the screens need from Android, so they can be tested without a device. */
interface LauncherHost {
    val prefs: StateFlow<Prefs>
    val catalog: StateFlow<Catalog>
    /** Packages with something new in the notification shade. */
    val usageDay: StateFlow<Day>
    val waiting: StateFlow<Set<String>>
    /** Packages that no limit may touch. */
    val exempt: Set<String>

    fun update(transform: (Prefs) -> Prefs)
    fun changeRules(change: (Rules) -> Rules)
    fun launch(app: AppEntry)

    /** What stands in the way of opening [pkg] right now. */
    fun promptBefore(pkg: String): Prompt?
    fun useToday(pkg: String): AppDay
    fun spent(pkg: String): Spent?
    fun sessionLeft(pkg: String): Long?
    fun startSession(pkg: String, seconds: Int, extra: Boolean = false)
    fun declined(pkg: String)
    fun review(): Review
    /** The week compared with the one before, on Sundays only. */
    fun sundayLook(): WeekBack?
    fun clearUsage()

    fun shortcuts(app: AppEntry): List<AppEntry>
    fun unpin(app: AppEntry)
    fun showInfo(app: AppEntry)
    fun uninstall(app: AppEntry)
    fun openClock()
    fun openCalendar()
    fun openPhone()
    fun openCamera()
    fun toggleTorch()
    fun openNotifications()
    fun openQuickSettings()
    fun showRecents(): Boolean
    fun searchWeb(query: String)
    /** Google's own search box, ready to type in. */
    fun openGoogle()
    /** Packages of the web browsers on this phone. */
    fun browsers(): Set<String>
    fun lockScreen(): Boolean
    fun openSystem(page: SystemPage)
    fun openBatterySettings()

    fun isDefaultHome(): Boolean
    fun requestDefaultHome()
    fun openHomeSettings()
    fun isAccessEnabled(): Boolean
    /** The separate access that notices short videos inside other apps. */
    fun isShortsEnabled(): Boolean
    fun openAccessSettings()
    fun isQuietAllowed(): Boolean
    fun openPip()
    fun openQuietAccess()
    fun held(): List<Held>
    fun openHeld(item: Held)
    fun dotsChanged()
    /** Android's Advanced Protection can switch accessibility access off for apps like this one. */
    fun isProtected(): Boolean
    fun showOwnInfo()

    /** Both report back with a message once the user has picked a file. */
    fun saveBackup(done: (Boolean) -> Unit)
    fun restoreBackup(done: (Boolean) -> Unit)
    fun report(): String
    fun shareReport()
}

/** What is stacked on top of home and the app list. [depth] decides which way pages slide. */
private sealed interface Layer {
    sealed interface Page : Layer { val depth: Int }
    sealed interface Panel : Layer

    data object Home : Page { override val depth = 0 }
    data object Settings : Page { override val depth = 1 }
    data class Sub(val target: SettingsTarget) : Page {
        override val depth = when (target) {
            SettingsTarget.Gestures, SettingsTarget.HomeApps, SettingsTarget.More -> 2
            SettingsTarget.SlowApps, SettingsTarget.QuietApps, SettingsTarget.Inbox, SettingsTarget.Week -> 4
            else -> 3
        }
    }
    data class ActionFor(val trigger: Trigger) : Page { override val depth = 3 }
    data class PickApp(val trigger: Trigger) : Page { override val depth = 4 }
    data class FolderApps(val id: String) : Page { override val depth = 4 }
    data class HoursEdit(val key: String) : Page { override val depth = 4 }
    data class HoursApps(val key: String) : Page { override val depth = 5 }
    data object ShortsAccess : Page { override val depth = 6 }
    data object Access : Page { override val depth = 6 }
    data object QuietAccess : Page { override val depth = 5 }
    /** Not a data class: asking again is always a new prompt, with a new wait. */
    class Ask(val app: AppItem, val prompt: Prompt, val use: AppDay) : Panel
    data class Menu(val app: AppItem, val shortcuts: List<AppEntry>) : Panel
    data class Rename(val app: AppItem) : Panel
    data class OpenFolder(val id: String) : Panel
    data class FolderOptions(val id: String) : Panel
    /** Without an [id] this is a new folder. */
    data class FolderName(val id: String?) : Panel
    data class LimitsOf(val app: AppItem) : Panel
    data class HoursTime(val key: String, val start: Boolean) : Panel
    data class Delivery(val index: Int) : Panel
    data class ArrivalOf(val app: AppItem) : Panel
    data class HeldItem(val item: Held) : Panel
}

@Composable
fun LauncherRoot(
    host: LauncherHost,
    homePresses: Int,
    info: HomeInfo = rememberHomeInfo(),
) {
    val prefs by host.prefs.collectAsStateWithLifecycle()
    val catalog by host.catalog.collectAsStateWithLifecycle()
    val usageDay by host.usageDay.collectAsStateWithLifecycle()
    val waiting by host.waiting.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val panes = remember { PaneState(scope) }
    val layers = remember { mutableStateListOf<Layer>() }
    var isDefaultHome by remember { mutableStateOf(host.isDefaultHome()) }
    var accessEnabled by remember { mutableStateOf(host.isAccessEnabled()) }
    var shortsEnabled by remember { mutableStateOf(host.isShortsEnabled()) }
    var quietAllowed by remember { mutableStateOf(host.isQuietAllowed()) }
    /** What the user wanted when they were sent to allow notification access. */
    var afterQuiet by remember { mutableStateOf<(() -> Unit)?>(null) }
    var backupMessage by remember { mutableStateOf<Int?>(null) }
    /** Goes up whenever something outside the flows may have changed. */
    var visits by remember { mutableIntStateOf(0) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        visits++
        isDefaultHome = host.isDefaultHome()
        accessEnabled = host.isAccessEnabled()
        quietAllowed = host.isQuietAllowed()
        shortsEnabled = host.isShortsEnabled()
        if (accessEnabled) layers.remove(Layer.Access)
        if (shortsEnabled) layers.remove(Layer.ShortsAccess)
        if (quietAllowed) {
            layers.remove(Layer.QuietAccess)
            afterQuiet?.invoke()
            afterQuiet = null
        }
    }
    // Reset while out of sight, so coming back is always instantly home.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        panes.snapHome()
        layers.removeAll { it is Layer.Panel }
    }
    LaunchedEffect(homePresses) {
        if (homePresses > 0) {
            layers.clear()
            panes.animateTo(false)
        }
    }
    BackHandler(enabled = layers.isEmpty()) { panes.animateTo(false) }

    fun back() {
        val left = layers.removeLastOrNull()
        if (left == Layer.QuietAccess) afterQuiet = null
        if (left is Layer.Ask && left.prompt !is Prompt.TimeUp) host.declined(left.app.entry.pkg)
    }

    fun open(app: AppItem) {
        if (app.inside != null) { layers.add(Layer.OpenFolder(app.id)); return }
        val prompt = host.promptBefore(app.entry.pkg)
        if (prompt == null) host.launch(app.entry) else layers.add(Layer.Ask(app, prompt, host.useToday(app.entry.pkg)))
    }

    fun needAccess() {
        accessEnabled = host.isAccessEnabled()
        if (!accessEnabled && Layer.Access !in layers) layers.add(Layer.Access)
    }

    fun needShorts() {
        shortsEnabled = host.isShortsEnabled()
        if (!shortsEnabled && Layer.ShortsAccess !in layers) layers.add(Layer.ShortsAccess)
    }

    /** Runs [then] at once if Plain may see notifications, otherwise after the user has allowed it. */
    fun withQuiet(then: () -> Unit) {
        quietAllowed = host.isQuietAllowed()
        if (quietAllowed) return then()
        afterQuiet = then
        if (Layer.QuietAccess !in layers) layers.add(Layer.QuietAccess)
    }

    fun go(target: SettingsTarget) {
        when (target) {
            SettingsTarget.DefaultHome -> host.openHomeSettings()
            SettingsTarget.Access -> if (accessEnabled) host.openAccessSettings() else needAccess()
            else -> {
                backupMessage = null
                layers.add(Layer.Sub(target))
            }
        }
    }

    fun options(app: AppItem) { layers.add(if (app.inside != null) Layer.FolderOptions(app.id) else Layer.Menu(app, host.shortcuts(app.entry))) }

    fun perform(trigger: Trigger) {
        val action = prefs.action(trigger)
        when (action.act) {
            Act.None -> Unit
            Act.Search -> panes.openWith(keyboard = true)
            Act.Apps -> panes.openWith(keyboard = prefs.listKeyboard)
            // An app that was uninstalled: offer to choose another instead of doing nothing.
            Act.App -> catalog.find(action.app)?.let(::open) ?: layers.add(Layer.PickApp(trigger)).let { }
            Act.Notifications -> host.openNotifications()
            Act.QuickSettings -> host.openQuickSettings()
            Act.Lock -> if (!host.lockScreen() && PlainService.canLock) needAccess()
            Act.Recents -> if (!host.showRecents()) needAccess()
            Act.Settings -> layers.add(Layer.Settings).let { }
            Act.Clock -> host.openClock()
            Act.Calendar -> host.openCalendar()
            Act.Phone -> host.openPhone()
            Act.Camera -> host.openCamera()
            Act.Torch -> host.toggleTorch()
            Act.Inbox -> withQuiet { go(SettingsTarget.Inbox) }
            Act.Today -> go(SettingsTarget.Today)
            Act.Battery -> host.openSystem(SystemPage.Battery)
            Act.Google -> host.openGoogle()
        }
    }

    /** The launcher can ask by itself, but only the service can tell when time is up. */
    val changeLimits: ChangeRules = { change ->
        val before = host.prefs.value.chosen.limited
        host.changeRules(change)
        val added = host.prefs.value.chosen.limited - before
        // The first access goes on top, so it is asked for first and the second only after it.
        if (added.any { Feed.of(it) != null }) needShorts()
        if (added.isNotEmpty()) needAccess()
    }

    val slowable = remember(catalog) { catalog.packages.map { it.entry.pkg }.toSet() - host.exempt }

    /** One tap for all of them. Which apps they were is kept for the next time. */
    fun switchSlow(on: Boolean) {
        if (!on) {
            host.update { it.copy(picked = it.chosen.timed) }
            return changeLimits { it.copy(timed = emptySet()) }
        }
        val apps = host.prefs.value.slowed(slowable).ifEmpty { distracting intersect slowable }
        if (apps.isEmpty()) go(SettingsTarget.SlowApps) else changeLimits { it.copy(timed = apps) }
    }

    fun toggleSlow(pkg: String) {
        val now = host.prefs.value
        val next = now.slowed(slowable).let { if (pkg in it) it - pkg else it + pkg }
        host.update { it.withPicked(next) }
        if (now.chosen.timed.isNotEmpty()) changeLimits { it.copy(timed = next) }
    }

    fun changeQuiet(change: (Quiet) -> Quiet) = host.update { it.copy(quiet = change(it.quiet)) }

    fun setAction(trigger: Trigger, action: Action) {
        host.update { it.withAction(trigger, action) }
        layers.removeAll { it is Layer.PickApp || it is Layer.ActionFor }
    }

    val keepStrict = { host.update { it.withoutWanted() } }
    val homeActions = HomeActions(
        launch = ::open,
        options = ::options,
        reorder = { order -> host.update { it.reordered(order) } },
        trigger = ::perform,
        editShortcut = { layers.add(Layer.ActionFor(it)) },
        settings = { layers.add(Layer.Settings) },
        chooseApps = { layers.add(Layer.Sub(SettingsTarget.HomeApps)) },
        openList = { panes.openWith(keyboard = prefs.listKeyboard) },
    )
    val limitsOff = !accessEnabled && prefs.rules.limited.isNotEmpty()
    val notice = when {
        !isDefaultHome -> Notice(stringResource(R.string.make_default), host::requestDefaultHome)
        limitsOff -> Notice(stringResource(R.string.limits_off), ::needAccess)
        else -> null
    }

    PlainTheme(prefs) {
        // TalkBack must not wander into what is underneath an open page or menu.
        val asking = layers.lastOrNull() as? Layer.Ask
        val soft by animateDpAsState(if (asking == null) 0.dp else SOFT, tween(260), label = "soft")
        val focus = if (soft > 0.dp) Modifier.blur(soft) else Modifier
        val underneath = if (layers.isEmpty()) Modifier else Modifier.clearAndSetSemantics { }
        Box(Modifier.fillMaxSize().background(Ink.back)) {
            // Minutes left only need to be right to the minute, so the clock's own tick is enough.
            val left = remember(info.time, visits, catalog.favourites) {
                catalog.favourites.mapNotNull { app -> host.sessionLeft(app.entry.pkg)?.let { app.entry.pkg to it } }.toMap()
            }
            val leftText = left.mapValues { stringResource(R.string.left_short, ((it.value + 59_999) / 60_000).toInt()) }
            val today = if (accessEnabled) remember(usageDay, visits, info.time, info.date) {
                if (usageDay.date == LocalDate.now().toString()) usageDay else Day()
            } else null
            HomePane(
                info, prefs, catalog.favourites, catalog::nameOf, notice,
                panes, homeActions,
                focus.pane({ panes.progress < 1f }) {
                    val p = panes.progress
                    alpha = 1f - 0.75f * p
                    scaleX = 1f - 0.06f * p
                    scaleY = scaleX
                }.then(if (panes.open) Modifier.clearAndSetSemantics { } else underneath),
                screenTime = remember(today) { today?.ms },
                week = remember(visits, info.date, accessEnabled) { if (accessEnabled) host.sundayLook() else null }
                    ?.let { Notice(weekLine(it)) { go(SettingsTarget.Week) } },
                status = { leftText[it.entry.pkg] },
                waiting = if (prefs.dots) waiting else emptySet(),
            )
            DrawerPane(
                catalog,
                panes, covered = layers.isNotEmpty(),
                onLaunch = ::open,
                onOptions = ::options,
                onSettings = homeActions.settings,
                onSearchWeb = host::searchWeb,
                onSystem = host::openSystem,
                focus.pane({ panes.progress > 0f }) {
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
                }.background(Ink.back).sheetEdge(panes, Ink.line).then(if (panes.open) underneath else Modifier.clearAndSetSemantics { }),
            )

            val page: Layer.Page = layers.lastOrNull { it is Layer.Page } as Layer.Page? ?: Layer.Home
            // Pages fade into each other. Without something solid behind them, home shines through halfway.
            val behind by animateFloatAsState(if (page == Layer.Home) 0f else 1f, tween(130), label = "behind")
            val back = Ink.back
            Spacer(Modifier.fillMaxSize().drawBehind { if (behind > 0f) drawRect(back, alpha = behind) })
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
                        prefs, catalog, accessEnabled, host::update,
                        open = ::go, onBack = ::back,
                    )
                    is Layer.Sub -> when (shown.target) {
                        SettingsTarget.Gestures -> GesturesPage(prefs, catalog, host::update, { layers.add(Layer.ActionFor(it)) }, ::back)
                        SettingsTarget.HomeApps -> HomeAppsPage(
                            prefs, catalog,
                            { app -> host.update { if (app.id in it.favourites) it.withoutFavourite(app.id) else it.withFavourite(app.id) } },
                            onFolder = { layers.add(Layer.FolderApps(it.id)) }, onNewFolder = { layers.add(Layer.FolderName(null)) }, ::back,
                        )
                        SettingsTarget.Limits -> LimitsPage(prefs, catalog, host.exempt, shortsEnabled, { layers.add(Layer.LimitsOf(it)) }, ::needShorts, keepStrict, ::back)
                        SettingsTarget.Hours -> HoursPage(
                            prefs, { layers.add(Layer.HoursEdit(it.key)) },
                            onAdd = {
                                val hours = Hours("h${System.currentTimeMillis()}")
                                changeLimits { it.copy(hours = it.hours + hours) }
                                layers.add(Layer.HoursEdit(hours.key))
                            },
                            keepStrict, ::back,
                        )
                        SettingsTarget.More -> MoreSettingsPage(prefs, catalog, accessEnabled, quietAllowed, ::go, ::back)
                        SettingsTarget.Slow -> SlowPage(
                            prefs, catalog, slowable, shortsEnabled, quietAllowed, changeLimits, ::switchSlow, ::toggleSlow,
                            onAdd = { go(SettingsTarget.SlowApps) }, onShorts = ::needShorts, onQuiet = { withQuiet { } }, onPip = host::openPip, keepStrict, ::back,
                        )
                        SettingsTarget.SlowApps -> {
                            val first = remember { prefs.slowed(slowable) }
                            val apps = remember(catalog) { catalog.packages.filter { it.entry.pkg !in host.exempt }.sortedBy { it.entry.pkg !in first } }
                            PickAppsPage(
                                stringResource(R.string.add_app), null, apps, { it.entry.pkg in prefs.slowed(slowable) }, true, { toggleSlow(it.entry.pkg) }, ::back,
                            )
                        }
                        SettingsTarget.Today -> TodayPage(
                            remember(visits, info.time) { host.review() }, catalog, accessEnabled, prefs.slowToLoosen && prefs.budgets.isNotEmpty(), ::needAccess,
                            onClear = { host.clearUsage(); visits++ }, onWeek = { go(SettingsTarget.Week) }, ::back,
                        )
                        SettingsTarget.Week -> remember(visits) { host.review().week }?.let { WeekPage(it, catalog, ::back) }
                        SettingsTarget.Quiet -> QuietPage(
                            prefs.quiet, prefs.dots, quietAllowed, remember(visits, info.time) { host.held().size }, catalog,
                            onSwitch = { on -> if (on) withQuiet { changeQuiet { it.copy(on = true) } } else changeQuiet { it.copy(on = false) } },
                            onDots = { on ->
                                if (on) withQuiet { host.update { it.copy(dots = true) }; host.dotsChanged() }
                                else { host.update { it.copy(dots = false) }; host.dotsChanged() }
                            },
                            onTime = { layers.add(Layer.Delivery(prefs.quiet.times.indexOf(it))) },
                            onAddTime = {
                                val time = (0 until 24).map { (12 + it) % 24 * 60 }.first { it !in prefs.quiet.times }
                                changeQuiet { it.copy(times = (it.times + time).sorted()) }
                                layers.add(Layer.Delivery(host.prefs.value.quiet.times.indexOf(time)))
                            },
                            onOthers = { arrival -> changeQuiet { it.copy(others = arrival, apps = it.apps.filterValues { a -> a != arrival }) } },
                            onApps = { go(SettingsTarget.QuietApps) }, onInbox = { go(SettingsTarget.Inbox) },
                            onForget = { who -> changeQuiet { it.copy(people = it.people - who) } },
                            onAccess = { withQuiet { } }, ::back,
                        )
                        SettingsTarget.QuietApps -> QuietAppsPage(prefs.quiet, catalog, host.exempt, { layers.add(Layer.ArrivalOf(it)) }, ::back)
                        SettingsTarget.Inbox -> InboxPage(remember(visits, info.time) { host.held() }, catalog, { layers.add(Layer.HeldItem(it)) }, ::back)
                        SettingsTarget.Hidden -> HiddenPage(catalog.hidden, ::options, ::back)
                        SettingsTarget.Permissions -> PermissionsPage(
                            isDefaultHome, accessEnabled, shortsEnabled, quietAllowed, remember { host.isProtected() },
                            host::openHomeSettings, { go(SettingsTarget.Access) },
                            { if (shortsEnabled) host.openAccessSettings() else needShorts() },
                            { if (quietAllowed) host.openQuietAccess() else withQuiet { } }, host::openBatterySettings, ::back,
                        )
                        SettingsTarget.Phone -> PhonePage(host::openSystem, ::back)
                        SettingsTarget.Backup -> BackupPage(
                            backupMessage?.let { stringResource(it) },
                            { host.saveBackup { ok -> backupMessage = if (ok) R.string.backup_saved else R.string.backup_failed } },
                            { host.restoreBackup { ok -> backupMessage = if (ok) R.string.backup_restored else R.string.backup_unreadable } }, ::back,
                        )
                        SettingsTarget.Report -> ReportPage(remember { host.report() }, host::shareReport, ::back)
                        SettingsTarget.About -> AboutPage(::back)
                        SettingsTarget.DefaultHome, SettingsTarget.Access -> Unit
                    }
                    is Layer.FolderApps -> prefs.folder(shown.id)?.let { folder ->
                        PickAppsPage(
                            folder.name, null, catalog.apps, { it.id in folder.apps }, folder.apps.size < Prefs.MAX_IN_FOLDER,
                            { app -> host.update { it.toggledInFolder(folder.id, app.id) } }, ::back,
                        )
                    }
                    is Layer.HoursEdit -> prefs.chosen.hours.firstOrNull { it.key == shown.key }?.let { hours ->
                        HoursEditPage(
                            hours, prefs, onChange = { next -> changeLimits { it.withHours(next) } },
                            onApps = { layers.add(Layer.HoursApps(hours.key)) }, onTime = { layers.add(Layer.HoursTime(hours.key, it)) },
                            onRemove = { layers.remove(shown); changeLimits { r -> r.copy(hours = r.hours.filterNot { it.key == hours.key }) } },
                            keepStrict, ::back,
                        )
                    }
                    is Layer.HoursApps -> prefs.chosen.hours.firstOrNull { it.key == shown.key }?.let { hours ->
                        // Yours first. Decided once, so rows never move under the finger.
                        val first = remember { hours.apps }
                        val apps = remember(catalog) {
                            (catalog.feeds + catalog.packages.filter { it.entry.pkg !in host.exempt }).sortedBy { it.entry.pkg !in first }
                        }
                        PickAppsPage(
                            stringResource(R.string.closed_apps), null, apps, { it.entry.pkg in hours.apps }, true,
                            { app ->
                                val pkg = app.entry.pkg
                                changeLimits { it.withHours(hours.copy(apps = if (pkg in hours.apps) hours.apps - pkg else hours.apps + pkg)) }
                            }, ::back,
                        )
                    }
                    is Layer.ActionFor -> ActionPage(
                        shown.trigger, prefs, catalog, remember { host.browsers() }, { setAction(shown.trigger, it) }, { layers.add(Layer.PickApp(shown.trigger)) }, ::back,
                    )
                    is Layer.PickApp -> PickAppPage(
                        shown.trigger, catalog.apps, prefs.action(shown.trigger).app,
                        { setAction(shown.trigger, Action(Act.App, it.id)) }, ::back,
                    )
                    Layer.Access -> AccessPage(remember { host.isProtected() }, host::openAccessSettings, host::showOwnInfo, ::back)
                    Layer.ShortsAccess -> ShortsAccessPage(host::openAccessSettings, host::showOwnInfo, ::back)
                    Layer.QuietAccess -> QuietAccessPage(host::openQuietAccess, host::showOwnInfo, ::back)
                }
            }

            Question(asking, onDismiss = ::back) { ask ->
                val pkg = ask.app.entry.pkg
                PromptCard(
                    ask.app.name, ask.prompt, waitFor(ask.prompt, ask.use.extended), ask.use,
                    prefs.lastMinutes[pkg], prefs.budgets[pkg]?.let { it - ask.use.minutes },
                    onPick = { seconds ->
                        if (ask.prompt is Prompt.Ask) host.update { it.copy(lastMinutes = it.lastMinutes + (pkg to seconds / 60)) }
                        host.startSession(pkg, seconds, extra = ask.prompt.pastLimit)
                        host.launch(ask.app.entry)
                    },
                    onClose = ::back,
                )
            }
            Sheet(layers.lastOrNull().takeIf { it !is Layer.Ask } as? Layer.Panel, onDismiss = ::back) { panel ->
                when (panel) {
                    is Layer.Ask -> Unit
                    is Layer.Menu -> Menu(
                        panel, prefs, catalog, host,
                        onShortcut = { layers.remove(panel); open(AppItem(it, it.label)) },
                        onTimed = {
                            changeLimits { it.toggledTimed(panel.app.entry.pkg) }
                            // On its own page the permission takes over; there is no menu to come back to.
                            if (layers.lastOrNull() != panel) layers.remove(panel)
                        },
                        onLimit = { layers.add(Layer.LimitsOf(it)) },
                        onRename = { layers.add(Layer.Rename(panel.app)) },
                        close = { layers.remove(panel) },
                    )
                    is Layer.Rename -> RenameForm(stringResource(R.string.rename), panel.app.name, panel.app.entry.label) { name ->
                        host.update { it.renamed(panel.app.id, name, panel.app.entry.label) }
                        layers.remove(panel)
                    }
                    is Layer.OpenFolder -> catalog.find(panel.id)?.let { folder ->
                        FolderCard(folder, ::open, ::options, onChoose = { layers.remove(panel); layers.add(Layer.FolderApps(panel.id)) })
                    }
                    is Layer.FolderOptions -> catalog.find(panel.id)?.let { folder ->
                        FolderMenu(
                            folder,
                            onChoose = { layers.remove(panel); layers.add(Layer.FolderApps(panel.id)) },
                            onRename = { layers.remove(panel); layers.add(Layer.FolderName(panel.id)) },
                            onRemove = { layers.remove(panel); host.update { it.withoutFolder(panel.id) } },
                        )
                    }
                    is Layer.FolderName -> {
                        val name = panel.id?.let { prefs.folder(it)?.name }.orEmpty()
                        RenameForm(stringResource(if (panel.id == null) R.string.new_folder else R.string.rename), name, name) { typed ->
                            layers.remove(panel)
                            val chosen = typed.trim()
                            if (chosen.isEmpty()) return@RenameForm
                            if (panel.id != null) host.update { p -> p.changedFolder(panel.id) { it.copy(name = chosen) } }
                            else {
                                val folder = Folder("f${System.currentTimeMillis()}", chosen)
                                host.update { it.withFolder(folder) }
                                layers.add(Layer.FolderApps(folder.id))
                            }
                        }
                    }
                    is Layer.LimitsOf -> LimitForm(panel.app, prefs, changeLimits)
                    is Layer.HoursTime -> prefs.chosen.hours.firstOrNull { it.key == panel.key }?.let { hours ->
                        TimeForm(
                            stringResource(if (panel.start) R.string.closes else R.string.opens), if (panel.start) hours.start else hours.end,
                            onChange = { m -> changeLimits { it.withHours(if (panel.start) hours.copy(start = m) else hours.copy(end = m)) } },
                        )
                    }
                    is Layer.Delivery -> prefs.quiet.times.getOrNull(panel.index)?.let { time ->
                        TimeForm(
                            stringResource(R.string.deliveries), time,
                            onChange = { m ->
                                if (m !in prefs.quiet.times) {
                                    val times = prefs.quiet.times.toMutableList().apply { set(panel.index, m) }.sorted()
                                    changeQuiet { it.copy(times = times) }
                                    // Times stay in order, so this one may have moved.
                                    layers.remove(panel)
                                    layers.add(Layer.Delivery(times.indexOf(m)))
                                }
                            },
                            onRemove = if (prefs.quiet.times.size < 2) null else {
                                { layers.remove(panel); changeQuiet { it.copy(times = it.times - time) } }
                            },
                        )
                    }
                    is Layer.ArrivalOf -> ArrivalForm(panel.app, prefs.quiet) { arrival -> changeQuiet { it.withArrival(panel.app.entry.pkg, arrival) } }
                    is Layer.HeldItem -> HeldMenu(
                        panel.item, catalog.forPackage(panel.item.pkg)?.name ?: panel.item.pkg,
                        onOpen = { layers.remove(panel); host.openHeld(panel.item) },
                        onPerson = { layers.remove(panel); changeQuiet { it.copy(people = it.people + panel.item.who) } },
                        onApp = { layers.remove(panel); changeQuiet { it.withArrival(panel.item.pkg, Arrival.Now) } },
                    )
                }
            }
        }
    }
    // Declared last so it wins over the handler above.
    BackHandler(enabled = layers.isNotEmpty()) { back() }
}

@Composable
private fun Menu(
    menu: Layer.Menu,
    prefs: Prefs,
    catalog: Catalog,
    host: LauncherHost,
    onShortcut: (AppEntry) -> Unit,
    onTimed: () -> Unit,
    onLimit: (AppItem) -> Unit,
    onRename: () -> Unit,
    close: () -> Unit,
) {
    val app = menu.app
    val pkg = app.entry.pkg

    @Composable
    fun choice(label: Int, enabled: Boolean = true, value: String? = null, action: () -> Unit) =
        MenuChoice(stringResource(label), enabled, value) { close(); action() }

    val hidden = app.id in prefs.hidden
    val limitable = pkg !in host.exempt
    AppMenu(
        app,
        spent = remember { host.spent(pkg) },
        shortcuts = menu.shortcuts.map { MenuChoice(it.label) { onShortcut(it) } },
        home = when {
            hidden -> null
            app.id in prefs.favourites -> choice(R.string.remove_home) { host.update { it.withoutFavourite(app.id) } }
            prefs.favourites.count { catalog.find(it) != null } >= Prefs.MAX_FAVOURITES -> choice(R.string.home_full, enabled = false) { }
            else -> choice(R.string.add_home) { host.update { it.withFavourite(app.id) } }
        },
        timed = if (limitable) pkg in prefs.chosen.timed else null,
        onTimed = onTimed,
        choices = listOfNotNull(
            if (limitable) choice(R.string.time_a_day, value = prefs.chosen.budgets[pkg]?.let { duration(it * 60_000L) } ?: stringResource(R.string.no_limit)) { onLimit(app) } else null,
            catalog.feeds.firstOrNull { limitable && ownerOf(it.entry.pkg) == pkg }?.let { feed ->
                val some = feed.entry.pkg in prefs.chosen.limited
                MenuChoice(feed.name, value = stringResource(if (some) R.string.limited else R.string.no_limit)) { close(); onLimit(feed) }
            },
            choice(R.string.rename, action = onRename),
            choice(if (hidden) R.string.unhide else R.string.hide) { host.update { it.toggledHidden(app.id) } },
        ),
        system = buildList {
            add(choice(R.string.app_info) { host.showInfo(app.entry) })
            if (app.entry.shortcut != null) add(choice(R.string.remove) { host.unpin(app.entry) })
            else if (!app.entry.system) add(choice(R.string.uninstall) { host.uninstall(app.entry) })
        },
    )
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
