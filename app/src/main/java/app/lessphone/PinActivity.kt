package app.lessphone

import android.content.pm.LauncherApps
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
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
import app.lessphone.core.Prefs
import app.lessphone.ui.Grid
import app.lessphone.ui.Ink
import app.lessphone.ui.Label
import app.lessphone.ui.PillButton
import app.lessphone.ui.LessPhoneTheme
import app.lessphone.ui.OutlineButton
import app.lessphone.ui.readable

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
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        val label = (info.shortLabel ?: info.longLabel)?.toString()?.trim().orEmpty().ifEmpty { info.id }
        setContent {
            val prefs by model.prefs.collectAsState()
            LessPhoneTheme(prefs) {
                Column(
                    Modifier.fillMaxSize().background(Ink.back).safeDrawingPadding().readable().padding(horizontal = Grid.edge, vertical = 16.dp),
                    Arrangement.spacedBy(10.dp, androidx.compose.ui.Alignment.CenterVertically),
                ) {
                    Label(label, size = 32.sp, maxLines = 3, lineHeight = 40.sp)
                    model.catalog.collectAsState().value.forPackage(info.`package`)?.let {
                        Label(it.name, Modifier.padding(bottom = 24.dp), color = Ink.dim)
                    }
                    OutlineButton(stringResource(R.string.not_now), Modifier.fillMaxWidth()) { finish() }
                    PillButton(stringResource(R.string.add_home), Modifier.fillMaxWidth()) {
                        if (runCatching { request.accept() }.getOrDefault(false) && !model.pinned(info)) {
                            Toast.makeText(
                                applicationContext,
                                getString(R.string.pin_home_full, Prefs.MAX_FAVOURITES),
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                        finish()
                    }
                }
            }
        }
    }
}
