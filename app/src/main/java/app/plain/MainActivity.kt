package app.plain

import android.annotation.SuppressLint
import android.app.SearchManager
import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.plain.core.AppEntry
import app.plain.core.Prefs
import app.plain.service.PlainService
import app.plain.ui.LauncherHost
import app.plain.ui.LauncherRoot
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity(), LauncherHost {
    private var homePresses by mutableIntStateOf(0)
    private val askForRole = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    override val prefs get() = model.prefs
    override val catalog get() = model.catalog

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        lifecycleScope.launch {
            prefs.map { it.statusBar }.distinctUntilChanged().collect { show ->
                if (show) bars.show(WindowInsetsCompat.Type.statusBars())
                else bars.hide(WindowInsetsCompat.Type.statusBars())
            }
        }
        setContent { LauncherRoot(this, homePresses) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) homePresses++
    }

    override fun update(transform: (Prefs) -> Prefs) = model.update(transform)
    override fun launch(app: AppEntry) { model.launch(app) }
    override fun showInfo(app: AppEntry) { model.showInfo(app) }
    override fun uninstall(app: AppEntry) { model.uninstall(app) }

    override fun startSession(pkg: String, minutes: Int) {
        model.startSession(pkg, minutes)
        PlainService.sessionChanged()
    }

    override fun sessionRunning(pkg: String) = model.sessions.isRunning(pkg, SystemClock.elapsedRealtime())

    override fun openClock() { model.open(Intent(AlarmClock.ACTION_SHOW_ALARMS)) }
    override fun openPhone() { model.open(Intent(Intent.ACTION_DIAL)) }
    override fun openCamera() { model.open(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
    override fun openCalendar() {
        model.open(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR))
    }

    override fun searchWeb(query: String) {
        model.open(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query))
    }

    override fun openNotifications() {
        if (!PlainService.openNotifications()) expandShade("expandNotificationsPanel")
    }

    override fun openQuickSettings() {
        if (!PlainService.openQuickSettings()) expandShade("expandSettingsPanel")
    }

    override fun showRecents() = PlainService.showRecents()

    /** Not public API, but the long-standing way for launchers; harmless if it ever goes away. */
    @SuppressLint("WrongConstant", "PrivateApi")
    private fun expandShade(method: String) {
        runCatching { Class.forName("android.app.StatusBarManager").getMethod(method).invoke(getSystemService("statusbar")) }
    }

    override fun lockScreen() = PlainService.lockScreen()

    override fun isDefaultHome() = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)

    override fun requestDefaultHome() {
        runCatching {
            askForRole.launch(getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME))
        }.onFailure { openHomeSettings() }
    }

    override fun openHomeSettings() { model.open(Intent(Settings.ACTION_HOME_SETTINGS)) }
    override fun isAccessEnabled() = PlainService.isEnabled(this)
    override fun openAccessSettings() { model.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }

    override fun showOwnInfo() {
        model.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }
}
