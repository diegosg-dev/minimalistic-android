package app.plain

import android.content.pm.LauncherApps
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plain.ui.Grid
import app.plain.ui.Ink
import app.plain.ui.Label
import app.plain.ui.PillButton
import app.plain.ui.PlainTheme
import app.plain.ui.OutlineButton
import app.plain.ui.readable

/** "Add to home screen" from browsers and other apps, which Android only sends to the home app. */
class PinActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Any app can open this page with anything in it, so what cannot be read is as good as nothing.
        val request = runCatching {
            getSystemService(LauncherApps::class.java).getPinItemRequest(intent)
                ?.takeIf { it.isValid && it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT }
        }.getOrNull()
        val info = request?.shortcutInfo ?: return finish()
        // Nor may another app draw over it to have its shortcut added by a misled tap.
        window.decorView.filterTouchesWhenObscured = true
        keepUprightOnPhones()
        enableEdgeToEdge()
        setContent {
            val prefs by model.prefs.collectAsState()
            PlainTheme(prefs) {
                Column(
                    Modifier.fillMaxSize().background(Ink.back).safeDrawingPadding().readable().padding(horizontal = Grid.edge, vertical = 16.dp),
                    Arrangement.spacedBy(10.dp, androidx.compose.ui.Alignment.CenterVertically),
                ) {
                    Label((info.shortLabel ?: info.id).toString(), size = 32.sp, maxLines = 3, lineHeight = 40.sp)
                    model.catalog.collectAsState().value.forPackage(info.`package`)?.let {
                        Label(it.name, Modifier.padding(bottom = 24.dp), color = Ink.dim)
                    }
                    OutlineButton(stringResource(R.string.not_now), Modifier.fillMaxWidth()) { finish() }
                    PillButton(stringResource(R.string.add_home), Modifier.fillMaxWidth()) {
                        if (runCatching { request.accept() }.getOrDefault(false)) model.pinned(info)
                        finish()
                    }
                }
            }
        }
    }
}
