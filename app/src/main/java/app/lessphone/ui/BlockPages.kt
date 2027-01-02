package app.lessphone.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lessphone.R
import app.lessphone.core.Prefs
import app.lessphone.core.Rules
import app.lessphone.core.Site

private const val HOUR = 60 * 60_000L
private const val DAY = 24 * HOUR
/** In hours. */
private val lengths = listOf(1, 4, 24)

/** Seconds before a block can be taken back. */
const val UNBLOCK_WAIT = 30

/** The time alone while it is near, then with its day, then only the date. */
@Composable
fun momentText(at: Long, now: Long): String = DateUtils.formatDateTime(
    LocalContext.current, at,
    when {
        at - now < 18 * HOUR -> DateUtils.FORMAT_SHOW_TIME
        at - now < 6 * DAY -> DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY
        else -> DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR
    },
)

/** When all of [places] are blocked, the moment the first of them opens again. */
fun Rules.blockEnd(places: Set<String>, now: Long): Long? =
    places.map { blockedUntil[it]?.takeIf { until -> until > now } ?: return null }.minOrNull()

/** Shuts something right now, or takes that back. What is easy to reach is always the block, not the way out of it. */
@Composable
fun BlockForm(
    /** Null stands for all distracting apps. */
    name: String?, places: Set<String>, prefs: Prefs, now: Long, onCustom: (Custom) -> Unit, onBlock: (Long) -> Unit, onUnblock: () -> Unit, onClose: () -> Unit,
) =
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        // Decided once: the card must not change into the other one while it leaves.
        val end = remember { prefs.rules.blockEnd(places, now) }
        val title = if (name == null) stringResource(if (end == null) R.string.block_all_title else R.string.all_blocked)
        else stringResource(if (end == null) R.string.block_title else R.string.is_blocked, name)
        CardTitle(
            title,
            Modifier.padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 4.dp),
        )
        val button = Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 10.dp)
        if (end == null) {
            var length by remember { mutableIntStateOf(lengths.first()) }
            Times(
                null, lengths.map { it to Scale.Hours.name(it) }, length, "",
                onCustom = { onCustom(Custom(title, Scale.Hours, 8, R.string.block_for_time) { onBlock(it * HOUR) }) },
            ) { length = it }
            val extras = prefs.extensions
            if (extras.daily == 0) Note(stringResource(R.string.extensions_off))
            else Note(pluralStringResource(if (name == null) R.plurals.block_all_note else R.plurals.block_note, extras.minutes, extras.minutes))
            PillButton(stringResource(R.string.block_for_time, Scale.Hours.name(length)), button) { onBlock(length * HOUR) }
        } else {
            Note(stringResource(R.string.closed_until, momentText(end, now)))
            if (prefs.slowToLoosen) {
                Note(stringResource(R.string.slow_note))
                SoftButton(stringResource(R.string.unblock), button, onUnblock)
            } else {
                val left = waitLeft(UNBLOCK_WAIT)
                val waiting by remember(left) { derivedStateOf { left.floatValue > 0f } }
                Box(Modifier.fillMaxWidth().padding(horizontal = Grid.edge).heightIn(min = 72.dp), Alignment.Center) {
                    if (waiting) WaitBar(left, UNBLOCK_WAIT) else SoftButton(stringResource(R.string.unblock), Modifier.fillMaxWidth(), onUnblock)
                }
            }
            PillButton(stringResource(if (name == null) R.string.keep_all_blocked else R.string.keep_blocked), button, onClick = onClose)
        }
    }

/** Stands in the way of loosening a limit that is blocking right now. */
@Composable
fun LoosenForm(onAllow: () -> Unit, onKeep: () -> Unit, replacesSetup: Boolean = false) = Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
    CardTitle(
        stringResource(if (replacesSetup) R.string.backup_confirm_title else R.string.active_limit_title),
        Modifier.padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 4.dp),
    )
    Note(stringResource(if (replacesSetup) R.string.backup_wait_note else R.string.active_limit_note))
    val left = waitLeft(UNBLOCK_WAIT)
    val waiting by remember(left) { derivedStateOf { left.floatValue > 0f } }
    Box(Modifier.fillMaxWidth().padding(horizontal = Grid.edge).heightIn(min = 72.dp), Alignment.Center) {
        if (waiting) WaitBar(left, UNBLOCK_WAIT)
        else SoftButton(stringResource(if (replacesSetup) R.string.backup_confirm_replace else R.string.change_limit), Modifier.fillMaxWidth(), onAllow)
    }
    PillButton(
        stringResource(if (replacesSetup) R.string.backup_confirm_cancel else R.string.keep_limit),
        Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 10.dp),
        onClick = onKeep,
    )
}

/** One tap for the usual ones. A name can be typed for any other. */
@Composable
fun SiteForm(taken: Set<String>, unsupportedBrowser: Boolean = false, onPick: (String) -> Unit, onOther: () -> Unit) = Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
    CardTitle(stringResource(R.string.add_site), Modifier.padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 8.dp))
    if (unsupportedBrowser) Note(stringResource(R.string.sites_unsupported_browser))
    Site.ideas.filter { Site.key(it) !in taken }.forEach { host -> MenuRow(host) { onPick(Site.key(host)) } }
    MenuRow(stringResource(R.string.other_site), onClick = onOther)
}

/** Before Android's own screen, so it is clear what is being granted and what is not needed at all. */
@Composable
fun SitesAccessPage(onOpen: () -> Unit, onAppInfo: () -> Unit, onBack: () -> Unit) =
    InsidePage(R.string.sites_title, R.string.sites_body, R.string.sites_service, onOpen, onAppInfo, onBack)
