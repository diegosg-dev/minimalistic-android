package app.plain.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plain.BuildConfig
import app.plain.R
import app.plain.core.Act
import app.plain.core.Action
import app.plain.core.AppItem
import app.plain.core.Catalog
import app.plain.core.Prefs
import app.plain.core.Trigger
import app.plain.service.PlainService

typealias Update = ((Prefs) -> Prefs) -> Unit

@Composable
fun SettingsPage(
    prefs: Prefs,
    catalog: Catalog,
    accessEnabled: Boolean,
    quietAllowed: Boolean,
    /** Milliseconds today, or null while nothing is counted. */
    screenTime: Long?,
    open: (SettingsTarget) -> Unit,
    onBack: () -> Unit,
) = ScrollPage(stringResource(R.string.settings), onBack) {
    val rules = prefs.chosen
    if (rules.limited.isNotEmpty() && !accessEnabled) NavRow(stringResource(R.string.limits_off), note = stringResource(R.string.limits_off_hint)) { open(SettingsTarget.Access) }

    Section(stringResource(R.string.section_time))
    NavRow(stringResource(R.string.screen_time), screenTime?.let { stringResource(R.string.time_today, duration(it)) }, stringResource(R.string.screen_time_note)) { open(SettingsTarget.Today) }
    NavRow(
        stringResource(R.string.slow_down),
        if (rules.timed.isEmpty()) stringResource(R.string.off) else levelName(rules.level),
        stringResource(R.string.slow_row_note),
    ) { open(SettingsTarget.Slow) }
    NavRow(
        stringResource(R.string.daily_limits),
        // Those that come with a level count too: they hold just the same.
        countOrNone((rules.budgets.keys + rules.timed).count { rules.budget(it) != null }), stringResource(R.string.daily_limits_row),
    ) { open(SettingsTarget.Limits) }
    NavRow(stringResource(R.string.closed_hours), when {
        rules.hours.isNotEmpty() -> rules.hours.size.toString()
        prefs.blockedUntil.isNotEmpty() -> countOrNone(prefs.blockedUntil.size)
        else -> stringResource(R.string.off)
    }, stringResource(R.string.closed_hours_row)) { open(SettingsTarget.Hours) }
    NavRow(
        stringResource(R.string.quiet),
        if (prefs.quiet.on && quietAllowed) pluralStringResource(R.plurals.deliveries_a_day, prefs.quiet.times.size, prefs.quiet.times.size)
        else stringResource(R.string.off),
        stringResource(R.string.quiet_row_note),
    ) { open(SettingsTarget.Quiet) }

    Section(stringResource(R.string.section_home))
    NavRow(
        stringResource(R.string.home_apps), stringResource(R.string.count_of, prefs.favourites.count { catalog.find(it) != null }, Prefs.MAX_FAVOURITES),
    ) { open(SettingsTarget.HomeApps) }
    NavRow(stringResource(R.string.gestures)) { open(SettingsTarget.Gestures) }
    NavRow(stringResource(R.string.hidden_apps), countOrNone(catalog.hidden.size)) { open(SettingsTarget.Hidden) }

    Hairline(Modifier.padding(horizontal = Grid.edge, vertical = 10.dp))
    NavRow(stringResource(R.string.more_settings)) { open(SettingsTarget.More) }
}

@Composable
fun MoreSettingsPage(
    prefs: Prefs,
    accessEnabled: Boolean,
    update: Update,
    open: (SettingsTarget) -> Unit,
    onBack: () -> Unit,
) = ScrollPage(stringResource(R.string.more_settings), onBack) {
    SwitchRow(stringResource(R.string.status_bar), prefs.statusBar) { on -> update { it.copy(statusBar = on) } }
    SwitchRow(stringResource(R.string.vibration), prefs.haptics) { on -> update { it.copy(haptics = on) } }

    Section(stringResource(R.string.section_phone))
    NavRow(stringResource(R.string.permissions), note = if (accessEnabled) null else stringResource(R.string.access_needed)) {
        open(SettingsTarget.Permissions)
    }
    NavRow(stringResource(R.string.phone_settings)) { open(SettingsTarget.Phone) }
    NavRow(stringResource(R.string.backup)) { open(SettingsTarget.Backup) }
    NavRow(stringResource(R.string.report)) { open(SettingsTarget.Report) }
    NavRow(stringResource(R.string.about), BuildConfig.VERSION_NAME) { open(SettingsTarget.About) }
}

enum class SettingsTarget { Gestures, HomeApps, Slow, SlowApps, Tune, Limits, Hours, More, Today, Week, Quiet, QuietApps, Inbox, Hidden, DefaultHome, Access, Permissions, Phone, Backup, Report, About }

@Composable
private fun countOrNone(n: Int) =
    if (n == 0) stringResource(R.string.none) else pluralStringResource(R.plurals.apps, n, n)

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
        Trigger.TapBattery -> R.string.tap_battery
        Trigger.LeftCorner -> R.string.left_corner
        Trigger.BottomCenter -> R.string.bottom_center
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
    Act.Lock -> stringResource(if (PlainService.canLock) R.string.act_lock else R.string.act_none)
    Act.Recents -> stringResource(R.string.act_recents)
    Act.Settings -> stringResource(R.string.act_settings)
    Act.Clock -> stringResource(R.string.act_clock)
    Act.Calendar -> stringResource(R.string.act_calendar)
    Act.Phone -> stringResource(R.string.phone)
    Act.Camera -> stringResource(R.string.camera)
    Act.Torch -> stringResource(R.string.act_torch)
    Act.Inbox -> stringResource(R.string.held_now)
    Act.Today -> stringResource(R.string.screen_time)
    Act.Battery -> stringResource(R.string.sys_battery)
    Act.Google -> stringResource(R.string.act_google)
}

@Composable
fun GesturesPage(prefs: Prefs, catalog: Catalog, update: Update, onPick: (Trigger) -> Unit, onBack: () -> Unit) =
    ScrollPage(stringResource(R.string.gestures), onBack) {
        @Composable
        fun rows(vararg triggers: Trigger) = triggers.forEach { t ->
            NavRow(triggerName(t), actionName(prefs.action(t), catalog::nameOf)) { onPick(t) }
        }
        Section(stringResource(R.string.section_swipes))
        rows(Trigger.SwipeUp, Trigger.SwipeDown, Trigger.SwipeLeft, Trigger.SwipeRight)
        SwitchRow(stringResource(R.string.list_keyboard), prefs.listKeyboard) { on -> update { it.copy(listKeyboard = on) } }
        Section(stringResource(R.string.section_taps))
        rows(Trigger.DoubleTap, Trigger.TapClock, Trigger.TapDate, Trigger.TapBattery)
        Section(stringResource(R.string.section_corners))
        rows(Trigger.LeftCorner, Trigger.BottomCenter, Trigger.RightCorner)
        Label(
            stringResource(R.string.hold_hint), Modifier.padding(horizontal = Grid.edge, vertical = 20.dp),
            size = 14.sp, color = Ink.dim, maxLines = 4, lineHeight = 21.sp,
        )
    }

@Composable
fun ActionPage(
    trigger: Trigger, prefs: Prefs, catalog: Catalog, browsers: Set<String>,
    onSet: (Action) -> Unit, onPickApp: () -> Unit, onBack: () -> Unit,
) =
    ScrollPage(triggerName(trigger), onBack) {
        val now = prefs.action(trigger)
        // Everything that searches comes first, browsers by their own names.
        val direct = catalog.apps.filter { it.entry.run { pkg in browsers && shortcut == null && !work && !twin } }
        val first = listOf(Act.Search, Act.Apps, Act.Google, Act.App)
        (first + (Act.entries.filter { it != Act.Lock || PlainService.canLock } - first.toSet() - Act.None) + Act.None).forEach { act ->
            when (act) {
                Act.App -> {
                    direct.forEach { app -> PickRow(app.name, now == Action(Act.App, app.id)) { onSet(Action(Act.App, app.id)) } }
                    val other = now.act == Act.App && direct.none { it.id == now.app }
                    PickRow(
                        stringResource(R.string.act_app), other,
                        detail = if (other) actionName(now, catalog::nameOf) else null, onClick = onPickApp,
                    )
                }
                else -> PickRow(actionName(Action(act), catalog::nameOf), now.act == act) { onSet(Action(act)) }
            }
        }
    }

// ---- Lists of apps ----

@Composable
fun ListPage(title: String, onBack: () -> Unit, note: String? = null, onDone: (() -> Unit)? = null, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(Modifier.fillMaxSize().background(Ink.back).sidePadding().readable()) {
        PageTop(title, onBack)
        if (note != null) Label(note, Modifier.padding(horizontal = Grid.edge).padding(top = 16.dp, bottom = 8.dp), size = 15.sp, color = Ink.dim, maxLines = 6, lineHeight = 22.sp)
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().fadingEdges(12.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = if (onDone == null) bottom + 40.dp else 24.dp), content = content,
        )
        if (onDone != null) PillButton(
            stringResource(R.string.done),
            Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 8.dp, bottom = bottom + 16.dp), onClick = onDone,
        )
    }
}

@Composable
fun PickAppPage(trigger: Trigger, apps: List<AppItem>, chosen: String?, onPick: (AppItem) -> Unit, onBack: () -> Unit) =
    ListPage(triggerName(trigger), onBack) {
        items(apps, key = { it.id }) { app -> PickRow(app.name, app.id == chosen) { onPick(app) } }
    }

@Composable
fun HomeAppsPage(
    prefs: Prefs, catalog: Catalog, onToggle: (AppItem) -> Unit, onFolder: (AppItem) -> Unit, onNewFolder: () -> Unit, onBack: () -> Unit,
) {
    // The first time there is no page to go back to, only a home to arrive at.
    val first = remember { prefs.favourites.isEmpty() }
    val chosen = prefs.favourites.filter { catalog.find(it) != null }.toSet()
    // Yours first. Decided once, so rows never move under the finger.
    val before = remember { chosen }
    val apps = remember(catalog) { catalog.apps.sortedBy { it.id !in before } }
    val full = chosen.size >= Prefs.MAX_FAVOURITES
    ListPage(
        stringResource(R.string.home_apps), onBack,
        "${stringResource(R.string.count_of, chosen.size, Prefs.MAX_FAVOURITES)}. ${stringResource(R.string.reorder_hint)}",
        onDone = if (first) onBack else null,
    ) {
        if (!first) {
            items(catalog.folders, key = { it.id }) { folder ->
                val size = folder.inside.orEmpty().size
                NavRow(folder.name, pluralStringResource(R.plurals.apps, size, size)) { onFolder(folder) }
            }
            if (!full) item(key = "new") { ActionRow(stringResource(R.string.new_folder), onClick = onNewFolder) }
            item(key = "line") { Hairline(Modifier.padding(horizontal = Grid.edge, vertical = 10.dp)) }
        }
        items(apps, key = { it.id }) { app ->
            val on = app.id in chosen
            PickRow(app.name, on, enabled = on || !full) { onToggle(app) }
        }
    }
}

@Composable
fun HiddenPage(apps: List<AppItem>, onOptions: (AppItem) -> Unit, onBack: () -> Unit) = ListPage(
    stringResource(R.string.hidden_apps), onBack, if (apps.isEmpty()) stringResource(R.string.none_hidden) else null,
) {
    items(apps, key = { it.id }) { app -> NavRow(app.name) { onOptions(app) } }
}

/** Shown before Android's own screen, so it is clear what is being granted and why. */
@Composable
fun AccessPage(protected: Boolean, onOpen: () -> Unit, onAppInfo: () -> Unit, onBack: () -> Unit) =
    ScrollPage(stringResource(R.string.access_title), onBack) {
        Label(
            stringResource(R.string.access_body), Modifier.padding(horizontal = Grid.edge, vertical = 8.dp),
            maxLines = 40, lineHeight = 26.sp,
        )
        if (protected) Label(
            stringResource(R.string.protected_note), Modifier.padding(horizontal = Grid.edge, vertical = 8.dp), maxLines = 12, lineHeight = 26.sp,
        )
        PillButton(stringResource(R.string.access_open), Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 20.dp), onClick = onOpen)
        OutlineButton(stringResource(R.string.not_now), Modifier.fillMaxWidth().padding(horizontal = Grid.edge, vertical = 10.dp), onClick = onBack)
        Label(
            stringResource(R.string.access_restricted), Modifier.padding(horizontal = Grid.edge),
            size = 14.sp, color = Ink.dim, maxLines = 12, lineHeight = 21.sp,
        )
        NavRow(stringResource(R.string.app_info), onClick = onAppInfo)
    }

/** For an access that looks inside other apps, so it says exactly which and at what. */
@Composable
fun InsidePage(title: Int, body: Int, onOpen: () -> Unit, onAppInfo: () -> Unit, onBack: () -> Unit) =
    ScrollPage(stringResource(title), onBack) {
        Label(
            stringResource(body), Modifier.padding(horizontal = Grid.edge, vertical = 8.dp), maxLines = 40, lineHeight = 26.sp,
        )
        PillButton(stringResource(R.string.access_open), Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 20.dp), onClick = onOpen)
        OutlineButton(stringResource(R.string.not_now), Modifier.fillMaxWidth().padding(horizontal = Grid.edge, vertical = 10.dp), onClick = onBack)
        Note(stringResource(R.string.access_restricted))
        NavRow(stringResource(R.string.app_info), onClick = onAppInfo)
    }

@Composable
fun ShortsAccessPage(onOpen: () -> Unit, onAppInfo: () -> Unit, onBack: () -> Unit) =
    InsidePage(R.string.shorts_title, R.string.shorts_body, onOpen, onAppInfo, onBack)

@Composable
fun AboutPage(onBack: () -> Unit) = ScrollPage(stringResource(R.string.about), onBack) {
    Label(
        "${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME}",
        Modifier.padding(horizontal = Grid.edge).padding(top = 14.dp), size = Type.title,
    )
    Label(
        stringResource(R.string.about_body), Modifier.padding(horizontal = Grid.edge).padding(top = 10.dp),
        size = Type.note, color = Ink.dim, maxLines = 12, lineHeight = 22.sp,
    )
    Section(stringResource(R.string.typeface))
    var shown by remember { mutableStateOf(false) }
    val assets = LocalContext.current.assets
    NavRow("Figtree", "OFL 1.1") { shown = !shown }
    if (shown) Label(
        remember { unwrap(assets.open("licenses/figtree-OFL.txt").bufferedReader().use { it.readText() }) },
        Modifier.padding(horizontal = Grid.edge, vertical = 8.dp), size = 13.sp, color = Ink.dim, maxLines = Int.MAX_VALUE, lineHeight = 19.sp,
    )
}

/** The licence file is wrapped for a terminal; let the screen decide where lines end. */
private fun unwrap(text: String) = text.replace("\r", "").lines().filterNot { it.isNotEmpty() && it.all { c -> c == '-' } }
    .joinToString("\n").split(Regex("\n\\s*\n")).joinToString("\n\n") { it.trim().replace(Regex("\\s*\n\\s*"), " ") }
