package app.plain.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plain.R

@Composable
fun PhonePage(onOpen: (SystemPage) -> Unit, onBack: () -> Unit) = ScrollPage(stringResource(R.string.phone_settings), onBack) {
    Note(stringResource(R.string.phone_settings_note))
    SystemPage.entries.forEach { page -> NavRow(stringResource(page.label)) { onOpen(page) } }
}

/** Every access in one place: what it is for, and whether it is on. */
@Composable
fun PermissionsPage(
    isDefaultHome: Boolean, accessEnabled: Boolean, shortsEnabled: Boolean, sitesEnabled: Boolean, quietAllowed: Boolean, protected: Boolean,
    onHome: () -> Unit, onAccess: () -> Unit, onShorts: () -> Unit, onSites: () -> Unit, onQuiet: () -> Unit, onBattery: () -> Unit, onBack: () -> Unit,
) = ScrollPage(stringResource(R.string.permissions), onBack) {
    @Composable
    fun row(title: Int, why: Int, on: Boolean, action: () -> Unit) =
        NavRow(stringResource(title), stringResource(if (on) R.string.on else R.string.off), stringResource(why), action)
    Note(stringResource(R.string.permissions_note))
    if (protected) Note(stringResource(R.string.protected_note))
    row(R.string.default_home, R.string.why_home, isDefaultHome, onHome)
    row(R.string.accessibility, R.string.why_access, accessEnabled, onAccess)
    row(R.string.shorts_title, R.string.why_shorts, shortsEnabled, onShorts)
    row(R.string.sites_title, R.string.why_sites, sitesEnabled, onSites)
    row(R.string.notification_access, R.string.why_quiet, quietAllowed, onQuiet)
    NavRow(stringResource(R.string.battery_use), note = stringResource(R.string.why_battery), onClick = onBattery)
}

@Composable
fun BackupPage(message: String?, onSave: () -> Unit, onRestore: () -> Unit, onBack: () -> Unit) = ScrollPage(stringResource(R.string.backup), onBack) {
    Note(stringResource(R.string.backup_note))
    ActionRow(stringResource(R.string.backup_save), onClick = onSave)
    ActionRow(stringResource(R.string.backup_restore), note = stringResource(R.string.backup_restore_hint), onClick = onRestore)
    if (message != null) Label(message, Modifier.padding(horizontal = Grid.edge, vertical = 14.dp), size = 16.sp, maxLines = 4)
}

@Composable
fun ReportPage(report: String, onShare: () -> Unit, onBack: () -> Unit) = ScrollPage(stringResource(R.string.report), onBack) {
    Note(stringResource(R.string.report_note))
    PillButton(stringResource(R.string.report_share), Modifier.fillMaxWidth().padding(horizontal = Grid.edge, vertical = 14.dp), onClick = onShare)
    Label(report, Modifier.padding(horizontal = Grid.edge), size = 12.sp, color = Ink.dim, maxLines = Int.MAX_VALUE, lineHeight = 17.sp)
}
