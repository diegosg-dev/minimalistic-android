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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plain.BuildConfig
import app.plain.R
import app.plain.core.Act
import app.plain.core.Action
import app.plain.core.ActiveMode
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
    mode: ActiveMode?,
    quietAllowed: Boolean,
    update: Update,
    open: (SettingsTarget) -> Unit,
    onBack: () -> Unit,
) = ScrollPage(stringResource(R.string.settings), onBack) {
    Section(stringResource(R.string.section_home))
    NavRow(stringResource(R.string.gestures)) { open(SettingsTarget.Gestures) }
    NavRow(
        stringResource(R.string.home_apps), stringResource(R.string.count_of, prefs.favourites.count { catalog.find(it) != null }, Prefs.MAX_FAVOURITES),
    ) { open(SettingsTarget.HomeApps) }
    SwitchRow(stringResource(R.string.status_bar), prefs.statusBar) { on -> update { it.copy(statusBar = on) } }

    Section(stringResource(R.string.section_time))
    val limited = (prefs.chosen.timed + prefs.chosen.budgets.keys).size
    if (limited > 0 && !accessEnabled) NavRow(stringResource(R.string.limits_off), note = stringResource(R.string.limits_off_hint)) { open(SettingsTarget.Access) }
    NavRow(stringResource(R.string.limits), countOrNone(limited)) { open(SettingsTarget.Limits) }
    NavRow(stringResource(R.string.modes), mode?.let { modeUntil(it) } ) { open(SettingsTarget.Modes) }
    NavRow(stringResource(R.string.today)) { open(SettingsTarget.Today) }
    val strict = prefs.chosen.slowToLoosen || prefs.chosen.pauseSeconds > 0
    NavRow(stringResource(R.string.strictness), stringResource(if (strict) R.string.on else R.string.off)) { open(SettingsTarget.Strictness) }

    Section(stringResource(R.string.section_notifications))
    NavRow(
        stringResource(R.string.quiet),
        if (prefs.quiet.on && quietAllowed) pluralStringResource(R.plurals.deliveries_a_day, prefs.quiet.times.size, prefs.quiet.times.size)
        else stringResource(R.string.off),
    ) { open(SettingsTarget.Quiet) }

    Section(stringResource(R.string.section_phone))
    NavRow(stringResource(R.string.hidden_apps), countOrNone(catalog.hidden.size)) { open(SettingsTarget.Hidden) }
    NavRow(stringResource(R.string.permissions), note = if (accessEnabled) null else stringResource(R.string.access_needed)) {
        open(SettingsTarget.Permissions)
    }
    NavRow(stringResource(R.string.phone_settings)) { open(SettingsTarget.Phone) }
    NavRow(stringResource(R.string.backup)) { open(SettingsTarget.Backup) }
    SwitchRow(stringResource(R.string.vibration), prefs.haptics) { on -> update { it.copy(haptics = on) } }
    NavRow(stringResource(R.string.report)) { open(SettingsTarget.Report) }
    NavRow(stringResource(R.string.about), BuildConfig.VERSION_NAME) { open(SettingsTarget.About) }
}

enum class SettingsTarget { Gestures, HomeApps, Limits, Modes, Today, Strictness, Quiet, QuietApps, Inbox, Hidden, DefaultHome, Access, Permissions, Phone, Backup, Report, About }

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
    Act.Lock -> stringResource(if (PlainService.canLock) R.string.act_lock else R.string.act_none)
    Act.Recents -> stringResource(R.string.act_recents)
    Act.Settings -> stringResource(R.string.act_settings)
    Act.Clock -> stringResource(R.string.act_clock)
    Act.Calendar -> stringResource(R.string.act_calendar)
    Act.Phone -> stringResource(R.string.phone)
    Act.Camera -> stringResource(R.string.camera)
    Act.Torch -> stringResource(R.string.act_torch)
    Act.Modes -> stringResource(R.string.modes)
    Act.Inbox -> stringResource(R.string.held_now)
    Act.Today -> stringResource(R.string.today)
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
        (Act.entries.filter { it != Act.Lock || PlainService.canLock } - Act.None + Act.None).forEach { act ->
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
fun ListPage(title: String, onBack: () -> Unit, note: String? = null, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(Modifier.fillMaxSize().background(Ink.back).sidePadding().readable()) {
        PageTop(title, onBack)
        if (note != null) Label(note, Modifier.padding(horizontal = Grid.edge).padding(top = 16.dp, bottom = 8.dp), size = 15.sp, color = Ink.dim, maxLines = 6, lineHeight = 22.sp)
        LazyColumn(Modifier.fillMaxSize().fadingEdges(12.dp), contentPadding = PaddingValues(top = 8.dp, bottom = bottom + 40.dp), content = content)
    }
}

@Composable
fun PickAppPage(trigger: Trigger, apps: List<AppItem>, chosen: String?, onPick: (AppItem) -> Unit, onBack: () -> Unit) =
    ListPage(triggerName(trigger), onBack) {
        items(apps, key = { it.id }) { app -> PickRow(app.name, app.id == chosen) { onPick(app) } }
    }

@Composable
fun HomeAppsPage(prefs: Prefs, catalog: Catalog, onToggle: (AppItem) -> Unit, onBack: () -> Unit) {
    // Not what home shows now: a mode may be showing its own apps.
    val chosen = prefs.favourites.filter { catalog.find(it) != null }.toSet()
    // Yours first. Decided once, so rows never move under the finger.
    val first = remember { chosen }
    val apps = remember(catalog) { catalog.apps.sortedBy { it.id !in first } }
    val full = chosen.size >= Prefs.MAX_FAVOURITES
    ListPage(
        stringResource(R.string.home_apps), onBack,
        "${stringResource(R.string.count_of, chosen.size, Prefs.MAX_FAVOURITES)}. ${stringResource(R.string.reorder_hint)}",
    ) {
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
}
