package app.lessphone.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lessphone.R
import app.lessphone.core.AppItem
import app.lessphone.core.Arrival
import app.lessphone.core.Catalog
import app.lessphone.core.Quiet
import app.lessphone.core.search
import app.lessphone.service.Held

@Composable
fun QuietPage(
    quiet: Quiet, dots: Boolean, allowed: Boolean, held: Int, catalog: Catalog,
    /** Dots are for names on LessPhone's own home screen. */
    home: Boolean,
    onSwitch: (Boolean) -> Unit, onDots: (Boolean) -> Unit, onTime: (Int) -> Unit, onAddTime: () -> Unit,
    onOthers: (Arrival) -> Unit, onApps: () -> Unit, onInbox: () -> Unit, onForget: (String) -> Unit, onAccess: () -> Unit, onBack: () -> Unit,
) = ScrollPage(stringResource(R.string.quiet), onBack) {
    val on = quiet.on && allowed
    SwitchRow(stringResource(R.string.quiet_switch), on, onChange = onSwitch)
    Note(stringResource(R.string.quiet_note))
    // Switching it on does nothing by itself, and the page should say so.
    if (on && quiet.others == Arrival.Now && Arrival.Later !in quiet.apps.values) Note(stringResource(R.string.quiet_nothing))
    if (allowed) NavRow(
        stringResource(R.string.held_now), if (held == 0) stringResource(R.string.none) else held.toString(), onClick = onInbox,
    )
    if (on) {
        Section(stringResource(R.string.apps_section))
        NavRow(
            stringResource(R.string.apps_with_choice),
            if (quiet.apps.isEmpty()) stringResource(R.string.none) else pluralStringResource(R.plurals.apps, quiet.apps.size, quiet.apps.size),
            onClick = onApps,
        )
        Choices(
            stringResource(R.string.all_others),
            listOf(Arrival.Now to stringResource(R.string.arrive_now), Arrival.Later to stringResource(R.string.arrive_later)), quiet.others,
            onSelect = onOthers,
        )
        Section(stringResource(R.string.deliveries))
        quiet.times.forEach { time -> NavRow(minuteTime(time)) { onTime(time) } }
        if (quiet.times.size < MAX_TIMES) ActionRow(stringResource(R.string.add_time), onClick = onAddTime)
    }
    if (quiet.people.isNotEmpty()) {
        Section(stringResource(R.string.always_through))
        quiet.people.forEach { who ->
            val (pkg, title) = who.split('|', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            ActionRow(title, note = stringResource(R.string.tap_to_remove, catalog.forPackage(pkg)?.name ?: pkg)) { onForget(who) }
        }
    }
    if (home) {
        Section(stringResource(R.string.section_home))
        SwitchRow(stringResource(R.string.dots), dots && allowed, onChange = onDots)
    }
    if (!allowed) NavRow(stringResource(R.string.notification_access), stringResource(R.string.off), onClick = onAccess)
}

const val MAX_TIMES = 6

@Composable
private fun arrivalName(arrival: Arrival) = stringResource(
    when (arrival) {
        Arrival.Now -> R.string.arrive_now
        Arrival.Later -> R.string.arrive_later
        Arrival.Never -> R.string.arrive_never
    },
)

@Composable
fun QuietAppsPage(quiet: Quiet, catalog: Catalog, exempt: Set<String>, onPick: (AppItem) -> Unit, onBack: () -> Unit) {
    // Freeze initial ordering so toggling an app does not make rows jump under the finger.
    val first = remember { quiet.apps.keys }
    val apps = remember(catalog, exempt) {
        catalog.packages.filter { it.entry.pkg !in exempt }.sortedByDescending { it.entry.pkg in first }
    }
    val field = rememberTextFieldState()
    val found = remember(apps, field.wanted) { search(apps, field.wanted) }
    ListPage(stringResource(R.string.apps_with_choice), onBack, stringResource(R.string.quiet_apps_note), search = field) {
        if (found.isEmpty()) item { Note(stringResource(R.string.no_match)) }
        items(found, key = { it.id }) { app -> NavRow(app.name, arrivalName(quiet.arrival(app.entry.pkg))) { onPick(app) } }
    }
}

@Composable
fun ArrivalForm(app: AppItem, quiet: Quiet, onChange: (Arrival) -> Unit) = Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
    CardTitle(app.name, Modifier.padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 8.dp))
    Choices(
        stringResource(R.string.its_notifications), Arrival.entries.map { it to arrivalName(it) }, quiet.arrival(app.entry.pkg), onSelect = onChange,
    )
}

@Composable
fun InboxPage(held: List<Held>, catalog: Catalog, onPick: (Held) -> Unit, onBack: () -> Unit) = ListPage(
    stringResource(R.string.held_now), onBack, stringResource(if (held.isEmpty()) R.string.inbox_empty else R.string.inbox_note),
) {
    items(held, key = { it.key }) { item ->
        val app = catalog.forPackage(item.pkg)?.name ?: item.pkg
        Column(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).quietClick { onPick(item) }.padding(horizontal = Grid.edge, vertical = 10.dp),
        ) {
            Label("$app · ${clockTime(item.at)}", size = 13.sp, color = Ink.dim)
            Label(item.title.ifEmpty { app }, Modifier.padding(top = 2.dp), size = 18.sp)
            if (item.text.isNotEmpty()) Label(item.text, Modifier.padding(top = 2.dp), size = 15.sp, color = Ink.dim, maxLines = 3, lineHeight = 21.sp)
        }
    }
}

@Composable
fun HeldMenu(item: Held, appName: String, onOpen: () -> Unit, onPerson: () -> Unit, onApp: () -> Unit) = Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
    CardTitle(item.title.ifEmpty { appName }, Modifier.padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 8.dp))
    if (item.open != null) MenuRow(stringResource(R.string.open_it), onClick = onOpen)
    if (item.title.isNotEmpty()) MenuRow(stringResource(R.string.let_through, item.title), onClick = onPerson)
    MenuRow(stringResource(R.string.let_app_through, appName), onClick = onApp)
}

/** Shown before Android's own screen, like [AccessPage]. */
@Composable
fun QuietAccessPage(onOpen: () -> Unit, onAppInfo: () -> Unit, onBack: () -> Unit) = ScrollPage(stringResource(R.string.notification_access), onBack) {
    Label(
        stringResource(R.string.quiet_access_body), Modifier.padding(horizontal = Grid.edge, vertical = 8.dp), maxLines = 40, lineHeight = 26.sp,
    )
    PillButton(stringResource(R.string.quiet_access_open), Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 20.dp), onClick = onOpen)
    OutlineButton(stringResource(R.string.not_now), Modifier.fillMaxWidth().padding(horizontal = Grid.edge, vertical = 10.dp), onClick = onBack)
    Note(stringResource(R.string.access_restricted))
    NavRow(stringResource(R.string.app_info), onClick = onAppInfo)
}
