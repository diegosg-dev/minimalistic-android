package app.lessphone.ui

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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lessphone.R
import app.lessphone.core.Act
import app.lessphone.core.Day
import java.time.LocalDate
import app.lessphone.core.Action
import app.lessphone.core.AppDay
import app.lessphone.core.AppEntry
import app.lessphone.core.AppItem
import app.lessphone.core.Arrival
import app.lessphone.core.Browser
import app.lessphone.core.Catalog
import app.lessphone.core.Feed
import app.lessphone.core.Folder
import app.lessphone.core.Hours
import app.lessphone.core.Hint
import app.lessphone.core.Level
import app.lessphone.core.Prefs
import app.lessphone.core.Prompt
import app.lessphone.core.Quiet
import app.lessphone.core.Review
import app.lessphone.core.Rules
import app.lessphone.core.SetupStep
import app.lessphone.core.Site
import app.lessphone.core.Spent
import app.lessphone.core.Trigger
import app.lessphone.core.WeekBack
import app.lessphone.core.distracting
import app.lessphone.core.ownerOf
import app.lessphone.core.pastLimit
import app.lessphone.core.waitFor
import app.lessphone.data.BackupRestore
import app.lessphone.service.Held
import app.lessphone.service.LessPhoneService
import kotlinx.coroutines.flow.StateFlow

const val GOOGLE_APP = "com.google.android.googlequicksearchbox"

/** Everything the screens need from Android, so they can be tested without a device. */
interface LauncherHost {
    val prefs: StateFlow<Prefs>
    val catalog: StateFlow<Catalog>
    /** Packages with something new in the notification shade. */
    val usageDay: StateFlow<Day>
    val waiting: StateFlow<Set<String>>
    /** Packages that no limit may touch. */
    val exempt: Set<String>

    /** Wall-clock time. */
    fun now(): Long
    fun update(transform: (Prefs) -> Prefs)
    fun changeRules(change: (Rules) -> Rules)
    /** Whether [change] lifts or weakens a limit that is blocking an app right now. */
    fun loosensActiveBlock(change: (Rules) -> Rules): Boolean
    /** Whether clearing today's usage would lift an active daily limit. */
    fun hasActiveDailyLimit(): Boolean
    fun launch(app: AppEntry)

    /** What stands in the way of opening [pkg] right now. */
    fun promptBefore(pkg: String): Prompt?
    /** Like [promptBefore], but only to show where things stand. */
    fun standing(pkg: String): Prompt?
    fun useToday(pkg: String): AppDay
    /** Minutes left today before a limit by the day is reached. */
    fun leftToday(pkg: String): Int?
    /** How much of today's time is left before such a limit, from 1 down to 0. */
    fun shareLeft(pkg: String): Float?
    /** The day that counts, which can begin later than the calendar's. */
    fun today(): LocalDate
    fun spent(pkg: String): Spent?
    fun sessionLeft(pkg: String): Long?
    fun startSession(pkg: String, seconds: Int, extra: Boolean = false): Boolean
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
    /** The address bar of [browser], ready to type in. False if it has no way to start there. */
    fun searchIn(browser: AppEntry): Boolean
    /** Packages of the web browsers on this phone. */
    fun browsers(): Set<String>
    /** Package of the default web browser, or null if none is set. */
    fun defaultBrowser(): String? = null
    fun lockScreen(): Boolean
    fun openSystem(page: SystemPage)
    fun openBatterySettings()

    fun isDefaultHome(): Boolean
    fun requestDefaultHome()
    fun openHomeSettings()
    fun isAccessEnabled(): Boolean
    /** The separate access that notices short videos inside other apps. */
    fun isShortsEnabled(): Boolean
    /** The separate access that notices limited websites in browser tabs. */
    fun isSitesEnabled(): Boolean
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
    fun restoreBackup(done: (BackupRestore?) -> Unit)
    fun openPrivacy()
    fun contactSupport()
    fun report(): String
    fun shareReport(report: String)
    fun copyReport(report: String): Boolean
}

/** What is stacked on top of home and the app list. [depth] decides which way pages slide. */
private sealed interface Layer {
    sealed interface Page : Layer { val depth: Int }
    sealed interface Panel : Layer

    data object Home : Page { override val depth = 0 }
    data object Settings : Page { override val depth = 1 }
    /** Trying the swipes, on top of the last step of the guide. */
    data object Practice : Page { override val depth = 2 }
    /** Never among the layers: it stands in for home until the first start is over. */
    data class Setup(val step: SetupStep) : Page { override val depth = step.ordinal - SetupStep.entries.size }
    data class Sub(val target: SettingsTarget) : Page {
        override val depth = when (target) {
            SettingsTarget.Gestures, SettingsTarget.HomeApps, SettingsTarget.More -> 2
            SettingsTarget.SlowApps, SettingsTarget.Tune, SettingsTarget.MoreLimits, SettingsTarget.QuietApps, SettingsTarget.Inbox, SettingsTarget.Week -> 4
            else -> 3
        }
    }
    data class ActionFor(val trigger: Trigger) : Page { override val depth = 3 }
    data class PickApp(val trigger: Trigger) : Page { override val depth = 4 }
    data class FolderApps(val id: String) : Page { override val depth = 4 }
    data class HoursEdit(val key: String) : Page { override val depth = 4 }
    data class HoursApps(val key: String) : Page { override val depth = 5 }
    data object ShortsAccess : Page { override val depth = 6 }
    data object SitesAccess : Page { override val depth = 6 }
    data object Access : Page { override val depth = 6 }
    data object QuietAccess : Page { override val depth = 5 }
    /** Not a data class: asking again is always a new prompt, with a new wait. */
    class Ask(val app: AppItem, val prompt: Prompt, val use: AppDay) : Panel
    data class Menu(val app: AppItem, val shortcuts: List<AppEntry>) : Panel
    data class Rename(val app: AppItem) : Panel
    data class FolderOptions(val id: String) : Panel
    /** Without an [id] this is a new folder. */
    data class FolderName(val id: String?) : Panel
    data class LimitsOf(val app: AppItem) : Panel
    /** Everything in [places] at once: an app, what is in a folder or, without a [name], all distracting apps. */
    data class Block(val name: String?, val places: Set<String>) : Panel
    data class HoursName(val key: String) : Panel
    /** Over the card or page that offered it. */
    class CustomTime(val custom: Custom) : Panel
    data class AddSite(val use: SiteUse) : Panel
    data class TypeSite(val use: SiteUse) : Panel
    data class HoursTime(val key: String, val start: Boolean) : Panel
    /** Not a data class: keeps TimeForm mounted when a delivery time crosses another in sorted order. */
    class Delivery(initial: Int) : Panel {
        var minute by mutableIntStateOf(initial)
    }
    data class ArrivalOf(val app: AppItem) : Panel
    data class HeldItem(val item: Held) : Panel
    /** Not a data class: each attempt to loosen an active limit starts a fresh wait. */
    class WaitLoosen(val replacesSetup: Boolean = false, val apply: () -> Unit) : Panel
    /** Confirms replacing the current setup before applying a backup that needs no wait. */
    class ConfirmRestore(val apply: () -> Unit) : Panel
}

/** What a website is being added for. */
private sealed interface SiteUse {
    data object Slow : SiteUse
    data object Limit : SiteUse
    data class In(val hours: String) : SiteUse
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
    var sitesEnabled by remember { mutableStateOf(host.isSitesEnabled()) }
    var quietAllowed by remember { mutableStateOf(host.isQuietAllowed()) }
    var defaultBrowser by remember { mutableStateOf(host.defaultBrowser()) }
    val unsupportedBrowser = Browser.isUnsupported(defaultBrowser)
    /** Whether LessPhone stands beside another home screen. Once it is the home screen itself, it has to be one. */
    val beside = prefs.keepHome && !isDefaultHome
    /** What the user wanted when they were sent to allow notification access. */
    var afterQuiet by remember { mutableStateOf<(() -> Unit)?>(null) }
    /** Slowing down was asked for before there was any app to slow. It starts once some were picked. */
    var slowOnceChosen by remember { mutableStateOf(false) }
    var backupMessage by remember { mutableStateOf<Int?>(null) }
    /** Goes up whenever something outside the flows may have changed. */
    var visits by remember { mutableIntStateOf(0) }
    var heldRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(prefs.quiet) {
        kotlinx.coroutines.delay(600)
        heldRevision++
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        visits++
        isDefaultHome = host.isDefaultHome()
        accessEnabled = host.isAccessEnabled()
        quietAllowed = host.isQuietAllowed()
        shortsEnabled = host.isShortsEnabled()
        sitesEnabled = host.isSitesEnabled()
        defaultBrowser = host.defaultBrowser()
        if (accessEnabled) layers.remove(Layer.Access)
        if (shortsEnabled) layers.remove(Layer.ShortsAccess)
        if (sitesEnabled) layers.remove(Layer.SitesAccess)
        if (quietAllowed) {
            layers.remove(Layer.QuietAccess)
            afterQuiet?.invoke()
            afterQuiet = null
        }
    }
    // The folder that is open on home, one at a time.
    var unfolded by remember { mutableStateOf<String?>(null) }
    // Reset while out of sight, so coming back is always instantly home.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        panes.snapHome()
        unfolded = null
        layers.removeAll { it is Layer.Panel }
    }
    LaunchedEffect(homePresses) {
        if (homePresses > 0) {
            layers.clear()
            unfolded = null
            // Pressing home is as good as going back. What is still missing for it is said on home.
            if (slowOnceChosen) host.prefs.value.picked?.let { apps -> host.changeRules { it.copy(timed = apps) } }
            slowOnceChosen = false
            panes.animateTo(false)
        }
    }
    fun back() {
        val left = layers.removeLastOrNull()
        if (left == Layer.QuietAccess) afterQuiet = null
        if (left is Layer.Ask && left.prompt !is Prompt.TimeUp) host.declined(left.app.entry.place)
    }

    fun open(app: AppItem) {
        if (app.inside != null) { unfolded = app.id.takeIf { it != unfolded }; return }
        val prompt = host.promptBefore(app.entry.place)
        if (prompt == null) host.launch(app.entry) else layers.add(Layer.Ask(app, prompt, host.useToday(app.entry.place)))
    }

    /** Swiping up is for searching, so Google or a browser opens there ready to type in. Not past a question that is due. */
    fun searchIn(app: AppItem): Boolean = app.entry.run {
        when {
            work || twin || shortcut != null || host.promptBefore(place) != null -> false
            pkg == GOOGLE_APP -> { host.openGoogle(); true }
            else -> pkg in host.browsers() && host.searchIn(this)
        }
    }

    fun needAccess() {
        accessEnabled = host.isAccessEnabled()
        if (!accessEnabled && Layer.Access !in layers) layers.add(Layer.Access)
    }

    fun needShorts() {
        shortsEnabled = host.isShortsEnabled()
        if (!shortsEnabled && Layer.ShortsAccess !in layers) layers.add(Layer.ShortsAccess)
    }

    fun needSites() {
        sitesEnabled = host.isSitesEnabled()
        if (!sitesEnabled && Layer.SitesAccess !in layers) layers.add(Layer.SitesAccess)
    }

    /** Runs [then] at once if LessPhone may see notifications, otherwise after the user has allowed it. */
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

    fun options(app: AppItem) { host.update { it.learned(Hint.HoldApp) }; layers.add(if (app.inside != null) Layer.FolderOptions(app.id) else Layer.Menu(app, host.shortcuts(app.entry))) }

    fun perform(trigger: Trigger) {
        val action = prefs.action(trigger)
        when (action.act) {
            Act.None -> Unit
            Act.Search -> panes.openWith(keyboard = true)
            Act.Apps -> panes.openWith(keyboard = prefs.listKeyboard)
            // An app that was uninstalled: offer to choose another instead of doing nothing.
            Act.App -> catalog.find(action.app)?.let { if (trigger != Trigger.SwipeUp || !searchIn(it)) open(it) } ?: layers.add(Layer.PickApp(trigger)).let { }
            Act.Notifications -> host.openNotifications()
            Act.QuickSettings -> host.openQuickSettings()
            Act.Lock -> if (!host.lockScreen() && LessPhoneService.canLock) needAccess()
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
    fun applyLimits(change: (Rules) -> Rules, after: () -> Unit = {}) {
        val before = host.prefs.value.chosen.limited
        host.changeRules(change)
        val added = host.prefs.value.chosen.limited - before
        // The first start has a page of its own for that.
        // The last step is for changing things, so there it is asked like anywhere else.
        if (host.prefs.value.setupStep.let { it != null && it != SetupStep.Finish }) return after()
        // The first access goes on top, so it is asked for first and the second only after it.
        if (added.any { Feed.of(it) != null }) needShorts()
        // One that is installed as an app is noticed without looking into the browser.
        if (catalog.sites(added).isNotEmpty()) needSites()
        if (added.isNotEmpty()) needAccess()
        after()
    }

    /** Applies [change] right away, or after a short wait if it loosens a limit that is blocking right now. */
    fun changeLimitsWith(after: () -> Unit = {}, change: (Rules) -> Rules) {
        if (host.loosensActiveBlock(change)) layers.add(Layer.WaitLoosen { applyLimits(change, after) })
        else applyLimits(change, after)
    }

    val changeLimits: ChangeRules = { change -> changeLimitsWith(change = change) }

    // Only settings need this, so home does not work it out.
    val slowable by remember(catalog) { lazy { catalog.packages.map { it.entry.place }.toSet() - host.exempt } }
    // Home has nothing to go back to, but an app beside another home screen is left that way.
    BackHandler(enabled = layers.isEmpty() && !(beside && (prefs.setupStep == null || prefs.setupStep == SetupStep.Welcome))) {
        when (val step = prefs.setupStep) {
            null, SetupStep.Welcome -> if (panes.open) panes.animateTo(false) else unfolded = null
            else -> {
                if (step == SetupStep.Distracting && beside && prefs.hints != null) host.update { it.finishSetup() }
                else host.update { it.atSetup(it.setupBefore(step, it.slowed(slowable).isNotEmpty())) }
            }
        }
    }
    // Settings are the first page now, not one on top of home.
    LaunchedEffect(beside) { if (beside) layers.remove(Layer.Settings) }

    /** Whether [rules] limit something that cannot be noticed, because the access for it is off. */
    fun missesShorts(rules: Rules) = !shortsEnabled && catalog.feeds.any { it.entry.pkg in rules.limited }
    fun missesSites(rules: Rules) = !sitesEnabled && catalog.sites(rules.limited).isNotEmpty()

    @Composable
    fun off() = listOfNotNull(
        if (missesShorts(prefs.chosen)) Notice(stringResource(R.string.shorts_off), ::needShorts) else null,
        if (missesSites(prefs.chosen)) Notice(stringResource(R.string.sites_off), ::needSites) else null,
    )

    /** Which apps they were is kept for the next time. */
    fun stopSlowing() {
        val current = host.prefs.value.chosen.timed
        if (current.isEmpty()) return
        changeLimitsWith(after = { host.update { it.copy(picked = current) } }) { it.copy(timed = emptySet()) }
    }

    fun custom(custom: Custom) { layers.add(Layer.CustomTime(custom)) }

    /** One tap for all of them. Without a [level] the numbers stay as the user tuned them. */
    fun slowTo(level: Level?) {
        val apps = host.prefs.value.slowed(slowable).ifEmpty { distracting intersect slowable }
        changeLimits { it.copy(timed = apps).run { if (level == null) this else at(level) } }
        if (apps.isEmpty()) {
            slowOnceChosen = true
            go(SettingsTarget.SlowApps)
        }
    }

    /** Back from choosing apps: what was switched on before there were any starts now. */
    fun slowIfWaiting() {
        if (!slowOnceChosen) return
        slowOnceChosen = false
        val now = host.prefs.value
        if (now.chosen.timed.isEmpty() && now.slowed(slowable).isNotEmpty()) slowTo(null)
    }

    fun toggleSlow(pkg: String) {
        val now = host.prefs.value
        val next = now.slowed(slowable).let { if (pkg in it) it - pkg else it + pkg }
        if (now.chosen.timed.isNotEmpty()) changeLimitsWith(after = { host.update { it.withPicked(next) } }) { it.copy(timed = next) }
        else host.update { it.withPicked(next) }
    }

    fun use(site: String, use: SiteUse) {
        layers.removeAll { it is Layer.AddSite || it is Layer.TypeSite }
        fun card() = layers.add(Layer.LimitsOf((catalog.packages + catalog.sites(setOf(site))).first { it.entry.place == site }))
        when (use) {
            // It pauses from now on, also when nothing else does. The card comes first, under the page that may ask for access.
            SiteUse.Slow -> {
                slowIfWaiting()
                card()
                if (site !in host.prefs.value.chosen.timed) changeLimits { it.toggledTimed(site) }
            }
            SiteUse.Limit -> card()
            is SiteUse.In -> changeLimits { r -> r.copy(hours = r.hours.map { if (it.key == use.hours) it.copy(apps = it.apps + site) else it }) }
        }
    }

    /** What can be blocked among [apps]: the phone itself always opens. */
    fun blockable(apps: List<AppItem>) = apps.filter { it.entry.pkg !in host.exempt }.mapTo(LinkedHashSet()) { it.entry.place }

    fun changeQuiet(change: (Quiet) -> Quiet) = host.update { it.copy(quiet = change(it.quiet)) }

    fun setAction(trigger: Trigger, action: Action) {
        host.update { it.withAction(trigger, action) }
        layers.removeAll { it is Layer.PickApp || it is Layer.ActionFor }
    }

    val keepStrict = remember(host) { { host.update { it.withoutWanted() } } }
    class ActionBridge {
        var open: (AppItem) -> Unit = {}
        var options: (AppItem) -> Unit = {}
        var perform: (Trigger) -> Unit = {}
        var toggleSlow: (String) -> Unit = {}
        var custom: (Custom) -> Unit = {}
        var setup: (SetupStep) -> Unit = {}
        var finish: () -> Unit = {}
        var go: (SettingsTarget) -> Unit = {}
        var strict: (((Rules) -> Rules)?) -> Unit = {}
    }
    val bridge = remember { ActionBridge() }
    fun setup(step: SetupStep) {
        val before = host.prefs.value
        if (step == SetupStep.Welcome && before.keepHome && before.hints != null) {
            host.update { it.finishSetup() }
            return
        }
        host.update { it.atSetup(step) }
        // On the way into the last step the swipes are tried, if there is a home screen to use them on.
        val arrives = step == SetupStep.Finish && before.setupStep != step
        if (arrives && !before.keepHome && before.practice().isNotEmpty()) layers.add(Layer.Practice)
    }
    fun finishSetup() = host.update { it.finishSetup() }
    SideEffect {
        bridge.open = ::open
        bridge.options = ::options
        bridge.perform = ::perform
        bridge.toggleSlow = ::toggleSlow
        bridge.custom = ::custom
        bridge.go = ::go
        bridge.setup = ::setup
        bridge.finish = ::finishSetup
        bridge.strict = { strict ->
            val apps = host.prefs.value.slowed(slowable)
            changeLimitsWith(after = {
                if (strict == null) host.update { it.copy(picked = apps) }
                val next = if (strict == null) {
                    if (host.prefs.value.keepHome) SetupStep.Finish else SetupStep.DefaultHome
                } else SetupStep.Access
                setup(next)
            }) { if (strict == null) it.copy(timed = emptySet()) else strict(it.copy(timed = apps)) }
        }
    }
    val homeActions = remember(host, panes, bridge) {
        HomeActions(
            launch = { bridge.open(it) },
            options = { bridge.options(it) },
            reorder = { order -> host.update { it.reordered(order) } },
            trigger = { bridge.perform(it) },
            editShortcut = { layers.add(Layer.ActionFor(it)) },
            // Reached by holding an empty spot, so that needs no telling any more.
            settings = { host.update { it.learned(Hint.HoldEmpty) }; layers.add(Layer.Settings) },
            chooseApps = { layers.add(Layer.Sub(SettingsTarget.HomeApps)) },
            openList = { panes.openWith(keyboard = host.prefs.value.listKeyboard) },
            fillFolder = { layers.add(Layer.FolderApps(it.id)) },
            closeFolder = { unfolded = null },
        )
    }
    val setupActions = remember(host, bridge) {
        SetupActions(
            go = { bridge.setup(it) }, finish = { bridge.finish() },
            begin = { keep -> host.update { p -> p.copy(keepHome = keep).run { atSetup(setupSteps[1]) } } },
            toggleHome = { app -> host.update { if (app.id in it.favourites) it.withoutFavourite(app.id) else it.withFavourite(app.id) } },
            openFolder = { layers.add(Layer.FolderApps(it.id)) }, newFolder = { layers.add(Layer.FolderName(null)) },
            toggleSlow = { bridge.toggleSlow(it.entry.place) },
            custom = { bridge.custom(it) },
            strict = { bridge.strict(it) },
            openAccess = host::openAccessSettings, appInfo = host::showOwnInfo,
            makeHome = host::requestDefaultHome, homeSettings = host::openHomeSettings,
            edit = { layers.add(Layer.ActionFor(it)) }, open = { bridge.go(it) }, practice = { layers.add(Layer.Practice) },
        )
    }
    val limitsOff = !accessEnabled && prefs.rules.limited.isNotEmpty()
    val limitNotice = when {
        limitsOff -> Notice(stringResource(R.string.limits_off), ::needAccess)
        // One at a time: once the first is fixed, the next one shows.
        missesShorts(prefs.rules) -> Notice(stringResource(R.string.home_shorts_off), ::needShorts)
        missesSites(prefs.rules) -> Notice(stringResource(R.string.home_sites_off), ::needSites)
        else -> null
    }
    val notice = limitNotice ?: if (!isDefaultHome) Notice(stringResource(R.string.make_default), host::requestDefaultHome) else null

    // One at a time. Shown even before becoming default home unless a limit warning needs attention,
    // and omitted on an empty home which already shows its own settings hint.
    val next = if (limitNotice == null && catalog.favourites.isNotEmpty()) {
        Hint.entries.firstOrNull { prefs.hints?.contains(it) == true }
    } else null
    val hint = next?.let { shown ->
        Notice(stringResource(if (shown == Hint.HoldApp) R.string.hint_hold_app else R.string.hint_hold_empty)) { host.update { it.learned(shown) } }
    }

    LessPhoneTheme(prefs) {
        // TalkBack must not wander into what is underneath an open page or menu.
        val asking = layers.lastOrNull() as? Layer.Ask
        val soft = animateDpAsState(if (asking == null) 0.dp else SOFT, tween(260), label = "soft")
        val focus = Modifier.softened(soft)
        val underneath = if (layers.isEmpty() && prefs.setupStep == null) Modifier else Modifier.clearAndSetSemantics { }
        Box(Modifier.fillMaxSize().background(Ink.back)) {
            // Minutes left only need to be right to the minute, so the clock's own tick is enough.
            val left = remember(info.time, visits, catalog.favourites, prefs.blockedUntil) {
                catalog.favourites.flatMap { it.inside ?: listOf(it) }.mapNotNull { app -> host.sessionLeft(app.entry.place)?.let { app.entry.place to it } }.toMap()
            }
            val leftText = left.mapValues { stringResource(R.string.left_short, ((it.value + 59_999) / 60_000).toInt()) }
            val today = if (accessEnabled) remember(usageDay, visits, info.time, info.date) {
                if (usageDay.date == host.today().toString()) usageDay else Day()
            } else null
            // A name on home is lit as far as there is time left for it today.
            val shares = remember(today, info.date, prefs.rules, catalog.favourites) {
                if (today == null) emptyMap() else catalog.favourites.flatMap { it.inside ?: listOf(it) }
                    .mapNotNull { app -> host.timeLeft(app)?.let { app.entry.place to it } }.toMap()
            }
            if (!beside) HomePane(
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
                status = { leftText[it.entry.place] },
                waiting = if (prefs.dots) waiting else emptySet(),
                timeLeft = { shares[it.entry.place] },
                unfolded = unfolded,
                visits = visits,
                hint = hint,
            )
            if (!beside) DrawerPane(
                catalog,
                panes, covered = layers.isNotEmpty() || prefs.setupStep != null,
                onLaunch = ::open,
                onOptions = ::options,
                onSettings = { layers.add(Layer.Settings) },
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

            val page: Layer.Page = layers.lastOrNull { it is Layer.Page } as Layer.Page? ?: prefs.setupStep?.let(Layer::Setup) ?: if (beside) Layer.Settings else Layer.Home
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
                        (fadeOut(tween(130)) + slideOutHorizontally(move) { -way * it / 9 }) using null
                },
                label = "page",
            ) { shown ->
                when (shown) {
                    // As big as any page. An empty home would have pages grow out of its corner.
                    Layer.Home -> Spacer(Modifier.fillMaxSize())
                    Layer.Settings -> SettingsPage(
                        prefs, catalog, accessEnabled, quietAllowed, today?.ms,
                        open = ::go, change = changeLimits, onKeep = keepStrict, onBack = if (beside) null else ::back,
                        // Without a home screen of its own, this page is where the limits are seen and reached.
                        overview = if (!beside) null else ({
                            val picks = prefs.slowed(slowable)
                            BesideOverview(
                                apps = remember(prefs.rules, catalog, host.exempt, info.time) { limitedApps(prefs.rules.current(host.now()), catalog, host.exempt) },
                                state = { pkg -> remember(pkg, prefs.rules, usageDay, visits, info.time, info.date) { LimitState.of(host, prefs.rules, pkg) } },
                                problems = listOfNotNull(
                                    if (accessEnabled) null else Notice(stringResource(R.string.limits_off), ::needAccess),
                                ) + off(),
                                blockedAll = prefs.rules.blockEnd(picks, host.now())?.let { stringResource(R.string.until, momentText(it, host.now())) },
                                onBlockAll = if (picks.isEmpty()) null else ({ layers.add(Layer.Block(null, picks)) }),
                                onApp = { layers.add(Layer.LimitsOf(it)) },
                                onAdd = { go(SettingsTarget.Limits) },
                                dayStart = prefs.dayStart,
                            )
                        }),
                    )
                    Layer.Practice -> PracticePage(prefs, catalog::nameOf, ::back)
                    is Layer.Setup -> SetupPage(
                        shown.step, prefs, catalog, slowable, accessEnabled, isDefaultHome, remember(visits) { host.isProtected() }, setupActions,
                    )
                    is Layer.Sub -> when (shown.target) {
                        SettingsTarget.Gestures -> GesturesPage(prefs, catalog, host::update, { layers.add(Layer.ActionFor(it)) }, ::back)
                        SettingsTarget.HomeApps -> HomeAppsPage(
                            prefs, catalog,
                            { app -> host.update { if (app.id in it.favourites) it.withoutFavourite(app.id) else it.withFavourite(app.id) } },
                            onFolder = { layers.add(Layer.FolderApps(it.id)) }, onNewFolder = { layers.add(Layer.FolderName(null)) }, ::back,
                        )
                        SettingsTarget.Limits -> LimitsPage(
                            prefs, catalog, host.exempt, off(), unsupportedBrowser, changeLimits, { layers.add(Layer.LimitsOf(it)) }, { layers.add(Layer.AddSite(SiteUse.Limit)) }, keepStrict, ::back,
                        )
                        SettingsTarget.Hours -> HoursPage(
                            prefs, off(),
                            blocked = remember(prefs.blockedUntil, catalog, info.time) {
                                val now = host.now()
                                prefs.blockedUntil.filterValues { it > now }.toList().sortedBy { it.second }.map { (place, end) ->
                                    val name = catalog.nameFor(place)
                                    AppItem(AppEntry(place, "", 0, name), name) to end
                                }
                            }.map { (app, end) -> app to momentText(end, host.now()) },
                            onBlocked = { layers.add(Layer.Block(it.name, setOf(it.entry.pkg))) },
                            onEdit = { layers.add(Layer.HoursEdit(it.key)) },
                            onAdd = { idea ->
                                val key = "h${host.now()}"
                                // An idea comes with the apps that are slowed down, or would be.
                                val hours = idea?.copy(key = key, apps = prefs.slowed(slowable)) ?: Hours(key)
                                changeLimits { it.copy(hours = it.hours + hours) }
                                layers.add(Layer.HoursEdit(hours.key))
                            },
                            keepStrict, ::back,
                        )
                        SettingsTarget.More -> MoreSettingsPage(
                            prefs, isDefaultHome, accessEnabled, host::update, ::go,
                            // The welcome would ask again which of the two it should be.
                            onSetup = { layers.clear(); setup(if (prefs.keepHome) SetupStep.Distracting else SetupStep.Welcome) },
                            onKeepHome = { keep ->
                                host.update { it.copy(keepHome = keep) }
                                if (keep && isDefaultHome) host.openHomeSettings()
                            }, ::back,
                        )
                        SettingsTarget.Slow -> SlowPage(
                            prefs, catalog, slowable, off(), quietAllowed, unsupportedBrowser, onQuiet = { withQuiet { } },
                            onSwitch = { on -> if (on) slowTo(null) else stopSlowing() }, onLevel = ::slowTo,
                            // Like any level it is on once it is tapped. What still needs an answer goes over the page with the numbers.
                            onTune = { go(SettingsTarget.Tune); if (prefs.chosen.timed.isEmpty()) slowTo(null) }, onMore = { go(SettingsTarget.MoreLimits) }, onApp = ::toggleSlow,
                            onAdd = { go(SettingsTarget.SlowApps) }, onSite = { layers.add(Layer.AddSite(SiteUse.Slow)) },
                            onOpen = { layers.add(Layer.LimitsOf(it)) }, onBlockAll = { layers.add(Layer.Block(null, it)) }, now = host::now, keepStrict, ::back,
                        )
                        SettingsTarget.Tune -> TunePage(prefs, changeLimits, ::custom, onLine = { on -> host.update { it.copy(timeLine = on) } }, onPip = host::openPip, keepStrict, ::back)
                        SettingsTarget.MoreLimits -> MoreLimitsPage(prefs, changeLimits, ::custom, keepStrict, ::back)
                        SettingsTarget.SlowApps -> {
                            val first = remember { prefs.slowed(slowable) }
                            val slowedNow = prefs.slowed(slowable)
                            val sites = remember(catalog, slowedNow, first) { catalog.sites(slowedNow + first) }
                            val apps = remember(catalog, sites, first) {
                                (sites + catalog.feeds + catalog.packages.filter { it.entry.pkg !in host.exempt })
                                    .sortedBy { it.entry.place !in first }
                            }
                            PickAppsPage(
                                stringResource(R.string.add_app), null, apps, { it.entry.place in slowedNow }, true, { toggleSlow(it.entry.place) }, { back(); slowIfWaiting() },
                                extra = stringResource(R.string.add_site) to { layers.add(Layer.AddSite(SiteUse.Slow)) },
                            )
                        }
                        SettingsTarget.Today -> TodayPage(
                            remember(visits, info.time) { host.review() }, catalog, accessEnabled, prefs.slowToLoosen && prefs.rules.hasBudgets, ::needAccess,
                            onClear = {
                                val clear: () -> Unit = { host.clearUsage(); visits++ }
                                if (host.hasActiveDailyLimit()) layers.add(Layer.WaitLoosen(apply = clear)) else clear()
                            },
                            onWeek = { go(SettingsTarget.Week) }, ::back,
                        )
                        SettingsTarget.Week -> {
                            val week = remember(visits) { host.review().week }
                            if (week != null) WeekPage(week, catalog, ::back)
                            else LaunchedEffect(shown) { layers.remove(shown) }
                        }
                        SettingsTarget.Quiet -> QuietPage(
                            prefs.quiet, prefs.dots, quietAllowed, remember(visits, info.time, heldRevision) { host.held().size }, catalog, home = !beside,
                            onSwitch = { on -> if (on) withQuiet { changeQuiet { it.copy(on = true) } } else changeQuiet { it.copy(on = false) } },
                            onDots = { on ->
                                if (on) withQuiet { host.update { it.copy(dots = true) }; host.dotsChanged() }
                                else { host.update { it.copy(dots = false) }; host.dotsChanged() }
                            },
                            onTime = { layers.add(Layer.Delivery(it)) },
                            onAddTime = {
                                val time = (0 until 24).map { (12 + it) % 24 * 60 }.first { it !in prefs.quiet.times }
                                changeQuiet { it.copy(times = (it.times + time).sorted()) }
                                layers.add(Layer.Delivery(time))
                            },
                            onOthers = { arrival -> changeQuiet { it.copy(others = arrival, apps = it.apps.filterValues { a -> a != arrival }) } },
                            onApps = { go(SettingsTarget.QuietApps) }, onInbox = { go(SettingsTarget.Inbox) },
                            onForget = { who -> changeQuiet { it.copy(people = it.people - who) } },
                            onAccess = { withQuiet { } }, ::back,
                        )
                        SettingsTarget.QuietApps -> QuietAppsPage(prefs.quiet, catalog, host.exempt, { layers.add(Layer.ArrivalOf(it)) }, ::back)
                        SettingsTarget.Inbox -> InboxPage(remember(visits, info.time, heldRevision) { host.held() }, catalog, { layers.add(Layer.HeldItem(it)) }, ::back)
                        SettingsTarget.Hidden -> HiddenPage(catalog.hidden, ::options, ::back)
                        SettingsTarget.Permissions -> PermissionsPage(
                            isDefaultHome, accessEnabled, shortsEnabled, sitesEnabled, quietAllowed, remember(visits) { host.isProtected() },
                            host::openHomeSettings, { go(SettingsTarget.Access) },
                            { if (shortsEnabled) host.openAccessSettings() else needShorts() },
                            { if (sitesEnabled) host.openAccessSettings() else needSites() },
                            { if (quietAllowed) host.openQuietAccess() else withQuiet { } }, host::openBatterySettings, ::back,
                        )
                        SettingsTarget.Phone -> PhonePage(host::openSystem, ::back)
                        SettingsTarget.Backup -> BackupPage(
                            backupMessage?.let { stringResource(it) },
                            { host.saveBackup { ok -> backupMessage = if (ok) R.string.backup_saved else R.string.backup_failed } },
                            {
                                backupMessage = null
                                host.restoreBackup { restore ->
                                    if (restore == null) backupMessage = R.string.backup_unreadable
                                    else {
                                        val apply = { restore.apply(); backupMessage = R.string.backup_restored }
                                        if (restore.needsWait) layers.add(Layer.WaitLoosen(replacesSetup = true, apply = apply))
                                        else layers.add(Layer.ConfirmRestore(apply))
                                    }
                                }
                            }, ::back,
                        )
                        SettingsTarget.Report -> {
                            val snapshot = remember(visits) { host.report() }
                            ReportPage(snapshot, { host.shareReport(snapshot) }, { host.copyReport(snapshot) }, ::back)
                        }
                        SettingsTarget.About -> AboutPage(host::openPrivacy, host::contactSupport, ::back)
                        SettingsTarget.DefaultHome, SettingsTarget.Access -> Unit
                    }
                    is Layer.FolderApps -> {
                        val folder = prefs.folder(shown.id)
                        if (folder != null) PickAppsPage(
                            folder.name, null, catalog.apps, { it.id in folder.apps }, folder.apps.size < Prefs.MAX_IN_FOLDER,
                            { app -> host.update { it.toggledInFolder(folder.id, app.id) } }, ::back,
                            extra = stringResource(R.string.remove_folder) to { layers.remove(shown); host.update { it.withoutFolder(folder.id) } }, onDone = ::back,
                        ) else LaunchedEffect(shown) { layers.remove(shown) }
                    }
                    is Layer.HoursEdit -> {
                        val hours = prefs.chosen.hours.firstOrNull { it.key == shown.key }
                        if (hours != null) HoursEditPage(
                            hours, prefs, catalog, onChange = { next -> changeLimits { it.withHours(next) } },
                            onName = { layers.add(Layer.HoursName(hours.key)) },
                            onApps = { layers.add(Layer.HoursApps(hours.key)) }, onTime = { layers.add(Layer.HoursTime(hours.key, it)) },
                            onRemove = { changeLimitsWith(after = { layers.remove(shown) }) { r -> r.copy(hours = r.hours.filterNot { it.key == hours.key }) } },
                            keepStrict, ::back,
                        ) else LaunchedEffect(shown) { layers.remove(shown) }
                    }
                    is Layer.HoursApps -> {
                        val hours = prefs.chosen.hours.firstOrNull { it.key == shown.key }
                        if (hours != null) {
                            // Yours first. Decided once, so rows never move under the finger.
                            val first = remember(shown.key) { hours.apps }
                            val siteKeys = prefs.chosen.limited + prefs.picked.orEmpty()
                            val sites = remember(catalog, siteKeys) { catalog.sites(siteKeys) }
                            val apps = remember(catalog, sites, first) {
                                (sites + catalog.feeds + catalog.packages.filter { it.entry.pkg !in host.exempt }).sortedBy { it.entry.place !in first }
                            }
                            PickAppsPage(
                                stringResource(R.string.closed_apps), null, apps, { it.entry.place in hours.apps }, true,
                                { app ->
                                    val pkg = app.entry.place
                                    changeLimits { it.withHours(hours.copy(apps = if (pkg in hours.apps) hours.apps - pkg else hours.apps + pkg)) }
                                }, ::back, extra = stringResource(R.string.add_site) to { layers.add(Layer.AddSite(SiteUse.In(hours.key))) },
                            )
                        } else LaunchedEffect(shown) { layers.remove(shown) }
                    }
                    is Layer.ActionFor -> ActionPage(
                        shown.trigger, prefs, catalog, remember(catalog, visits) { host.browsers() }, { setAction(shown.trigger, it) }, { layers.add(Layer.PickApp(shown.trigger)) }, ::back,
                    )
                    is Layer.PickApp -> PickAppPage(
                        shown.trigger, catalog.apps, prefs.action(shown.trigger).app,
                        { setAction(shown.trigger, Action(Act.App, it.id)) }, ::back,
                    )
                    Layer.Access -> AccessPage(remember(visits) { host.isProtected() }, host::openAccessSettings, host::showOwnInfo, ::back)
                    Layer.ShortsAccess -> ShortsAccessPage(host::openAccessSettings, host::showOwnInfo, ::back)
                    Layer.SitesAccess -> SitesAccessPage(host::openAccessSettings, host::showOwnInfo, ::back)
                    Layer.QuietAccess -> QuietAccessPage(host::openQuietAccess, host::showOwnInfo, ::back)
                }
            }

            CenterCard(asking, onDismiss = ::back) { ask ->
                val pkg = ask.app.entry.place
                PromptCard(
                    ask.app.name, ask.prompt, waitFor(ask.prompt, ask.use, prefs.rules), ask.use,
                    prefs.lastMinutes[pkg], remember(ask) { host.leftToday(pkg) }, prefs.friction.longest,
                    onPick = { seconds ->
                        // A long wait can outlast the reopening window. Honor the extension
                        // they waited for, but recheck any new limit or closure.
                        val current = host.promptBefore(pkg)
                        val valid = current == ask.prompt || ask.prompt is Prompt.TimeUp && current is Prompt.Ask
                        if (valid && host.startSession(pkg, seconds, extra = ask.prompt.pastLimit)) {
                            if (ask.prompt is Prompt.Ask) host.update { it.copy(lastMinutes = it.lastMinutes + (pkg to seconds / 60)) }
                            layers.remove(ask)
                            host.launch(ask.app.entry)
                        } else {
                            layers.remove(ask)
                            open(ask.app)
                        }
                    },
                    onClose = ::back,
                    dayStart = prefs.dayStart,
                    extensions = prefs.extensions,
                )
            }
            CenterCard(layers.lastOrNull().takeIf { it !is Layer.Ask } as? Layer.Panel, onDismiss = ::back) { panel ->
                when (panel) {
                    is Layer.Ask -> Unit
                    is Layer.Menu -> Menu(
                        panel, prefs, catalog, host,
                        onShortcut = { layers.remove(panel); open(AppItem(it, it.label)) },
                        onTimed = {
                            changeLimitsWith(after = {
                                // On its own page the permission takes over; there is no menu to come back to.
                                if (layers.lastOrNull() != panel) layers.remove(panel)
                            }) { it.toggledTimed(panel.app.entry.place) }
                        },
                        onLimit = { layers.add(Layer.LimitsOf(it)) },
                        onBlock = { layers.add(Layer.Block(panel.app.name, setOf(panel.app.entry.place))) },
                        onRename = { layers.add(Layer.Rename(panel.app)) },
                        close = { layers.remove(panel) },
                    )
                    is Layer.Rename -> RenameForm(stringResource(R.string.rename), panel.app.name, panel.app.entry.label) { name ->
                        host.update { it.renamed(panel.app.id, name, panel.app.entry.label) }
                        layers.remove(panel)
                    }
                    is Layer.FolderOptions -> {
                        val folder = catalog.find(panel.id)
                        if (folder != null) {
                            val places = blockable(folder.inside.orEmpty())
                            FolderMenu(
                                folder,
                                onChoose = { layers.remove(panel); layers.add(Layer.FolderApps(panel.id)) },
                                onBlock = if (places.isEmpty()) null else {
                                    { layers.remove(panel); layers.add(Layer.Block(folder.name, places)) }
                                },
                                onRename = { layers.remove(panel); layers.add(Layer.FolderName(panel.id)) },
                                onRemove = { layers.remove(panel); host.update { it.withoutFolder(panel.id) } },
                            )
                        } else LaunchedEffect(panel) { layers.remove(panel) }
                    }
                    is Layer.FolderName -> {
                        val name = panel.id?.let { prefs.folder(it)?.name }.orEmpty()
                        RenameForm(stringResource(if (panel.id == null) R.string.new_folder else R.string.rename), name, name, requireText = true) { typed ->
                            val chosen = typed.trim()
                            if (chosen.isEmpty()) return@RenameForm
                            layers.remove(panel)
                            if (panel.id != null) host.update { p -> p.changedFolder(panel.id) { it.copy(name = chosen) } }
                            else {
                                val folder = Folder("f${host.now()}", chosen)
                                host.update { it.withFolder(folder) }
                                layers.add(Layer.FolderApps(folder.id))
                            }
                        }
                    }
                    is Layer.LimitsOf -> {
                        val places = setOf(panel.app.entry.place)
                        LimitForm(
                            panel.app, prefs, prefs.rules.blockEnd(places, host.now())?.let { stringResource(R.string.until, momentText(it, host.now())) }, unsupportedBrowser, changeLimits, ::custom,
                            onBlock = { layers.remove(panel); layers.add(Layer.Block(panel.app.name, places)) },
                        )
                    }
                    is Layer.Block -> BlockForm(
                        panel.name, panel.places, prefs, remember { host.now() }, ::custom,
                        onBlock = { ms -> layers.remove(panel); applyLimits({ it.withBlock(panel.places, host.now() + ms) }) },
                        // BlockForm already waited UNBLOCK_WAIT seconds before offering Unblock.
                        onUnblock = { layers.remove(panel); applyLimits({ it.withoutBlock(panel.places) }) },
                        onClose = ::back,
                    )
                    is Layer.CustomTime -> CustomForm(panel.custom) { value -> layers.remove(panel); panel.custom.onSet(value) }
                    is Layer.HoursName -> {
                        val hours = prefs.chosen.hours.firstOrNull { it.key == panel.key }
                        if (hours != null) RenameForm(stringResource(R.string.name), hours.name, hoursTitle(hours.copy(name = ""))) { typed ->
                            layers.remove(panel)
                            changeLimits { it.withHours(hours.copy(name = typed.trim())) }
                        } else LaunchedEffect(panel) { layers.remove(panel) }
                    }
                    is Layer.AddSite -> SiteForm(
                        when (val use = panel.use) {
                            SiteUse.Slow -> prefs.slowed(slowable)
                            SiteUse.Limit -> prefs.chosen.limited
                            is SiteUse.In -> prefs.chosen.hours.firstOrNull { it.key == use.hours }?.apps.orEmpty()
                        },
                        unsupportedBrowser = unsupportedBrowser,
                        onPick = { use(it, panel.use) }, onOther = { layers.remove(panel); layers.add(Layer.TypeSite(panel.use)) },
                    )
                    is Layer.TypeSite -> {
                        val invalid = stringResource(R.string.site_invalid)
                        RenameForm(
                            stringResource(R.string.add_site), "", stringResource(R.string.site_example),
                            stringResource(R.string.add), KeyboardType.Uri,
                            validate = { typed -> if (Site.typed(typed) == null) invalid else null },
                        ) { typed ->
                            Site.typed(typed)?.let { use(Site.key(it), panel.use) }
                        }
                    }
                    is Layer.HoursTime -> {
                        val hours = prefs.chosen.hours.firstOrNull { it.key == panel.key }
                        if (hours != null) TimeForm(
                            stringResource(if (panel.start) R.string.closes else R.string.opens), if (panel.start) hours.start else hours.end,
                            onChange = { m -> changeLimits { it.withHours(if (panel.start) hours.copy(start = m) else hours.copy(end = m)) } },
                        ) else LaunchedEffect(panel) { layers.remove(panel) }
                    }
                    is Layer.Delivery -> {
                        val time = panel.minute
                        if (time in prefs.quiet.times) TimeForm(
                            stringResource(R.string.deliveries), time,
                            onChange = { m ->
                                val others = prefs.quiet.times - time
                                val day = Hours.DAY
                                val delta = (m - time + day) % day
                                val step = if (delta <= day / 2) delta else delta - day
                                var target = m
                                var guard = 0
                                while (target in others && guard < day) {
                                    target = (target + step + day) % day
                                    guard++
                                }
                                if (target !in others) {
                                    changeQuiet { it.copy(times = (others + target).sorted()) }
                                    panel.minute = target
                                }
                            },
                            onRemove = if (prefs.quiet.times.size < 2) null else {
                                { layers.remove(panel); changeQuiet { it.copy(times = it.times - time) } }
                            },
                        ) else LaunchedEffect(panel) { layers.remove(panel) }
                    }
                    is Layer.ArrivalOf -> ArrivalForm(panel.app, prefs.quiet) { arrival -> changeQuiet { it.withArrival(panel.app.entry.pkg, arrival) } }
                    is Layer.HeldItem -> HeldMenu(
                        panel.item, catalog.forPackage(panel.item.pkg)?.name ?: panel.item.pkg,
                        onOpen = { layers.remove(panel); host.openHeld(panel.item) },
                        onPerson = { layers.remove(panel); changeQuiet { it.copy(people = it.people + panel.item.who) } },
                        onApp = { layers.remove(panel); changeQuiet { it.withArrival(panel.item.pkg, Arrival.Now) } },
                    )
                    is Layer.WaitLoosen -> LoosenForm(
                        replacesSetup = panel.replacesSetup,
                        onAllow = { layers.remove(panel); panel.apply() },
                        onKeep = ::back,
                    )
                    is Layer.ConfirmRestore -> ConfirmRestoreForm(
                        onRestore = { layers.remove(panel); panel.apply() },
                        onCancel = ::back,
                    )
                }
            }
        }
    }
    // Declared last so it wins over the handler above.
    BackHandler(enabled = layers.isNotEmpty()) {
        val picked = layers.last() == Layer.Sub(SettingsTarget.SlowApps)
        back()
        if (picked) slowIfWaiting()
    }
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
    onBlock: () -> Unit,
    onRename: () -> Unit,
    close: () -> Unit,
) {
    val app = menu.app
    val pkg = app.entry.place

    @Composable
    fun choice(label: Int, enabled: Boolean = true, value: String? = null, action: () -> Unit) =
        MenuChoice(stringResource(label), enabled, value) { close(); action() }

    val hidden = app.id in prefs.hidden
    val limitable = app.entry.pkg !in host.exempt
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
            if (limitable) choice(R.string.time_a_day, value = prefs.chosen.on(host.today()).budget(pkg)?.let { duration(it * 60_000L) } ?: stringResource(R.string.no_limit)) { onLimit(app) } else null,
            if (limitable) choice(
                R.string.block_for, value = prefs.rules.blockEnd(setOf(pkg), host.now())?.let { stringResource(R.string.until, momentText(it, host.now())) }, action = onBlock,
            ) else null,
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

/** Out of focus by [radius]. That is only read while drawing, so a moving one does not build everything behind it again each frame. */
@Composable
private fun Modifier.softened(radius: State<Dp>): Modifier {
    val any by remember(radius) { derivedStateOf { radius.value > 0.dp } }
    return if (!any) this else graphicsLayer {
        val r = radius.value.toPx()
        renderEffect = if (r > 0f) BlurEffect(r, r, TileMode.Clamp) else null
        clip = true
    }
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

private fun LauncherHost.timeLeft(app: AppItem): TimeLeft? =
    shareLeft(app.entry.place)?.let { TimeLeft(it, (leftToday(app.entry.place) ?: 0).coerceAtLeast(0)) }
