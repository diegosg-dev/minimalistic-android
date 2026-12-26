package app.plain

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.app.SearchManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.security.advancedprotection.AdvancedProtectionManager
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.plain.core.Act
import app.plain.core.AppEntry
import app.plain.core.Prefs
import app.plain.core.Prompt
import app.plain.core.Rules
import app.plain.core.Trigger
import app.plain.service.Held
import app.plain.service.PlainService
import app.plain.service.QuietService
import app.plain.service.ShortsService
import app.plain.service.SiteService
import app.plain.ui.GOOGLE_APP
import app.plain.ui.LauncherHost
import app.plain.ui.LauncherRoot
import app.plain.ui.SystemPage
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity(), LauncherHost {
    private var homePresses by mutableIntStateOf(0)
    private val askForRole = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    override val prefs get() = model.prefs
    override val catalog get() = model.catalog
    override val usageDay get() = model.usageDay
    override val waiting get() = model.waiting
    override val exempt get() = model.exempt

    private var backupDone: ((Boolean) -> Unit)? = null
    private val saveFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) lifecycleScope.launch {
            val text = model.export()
            finished(onDisk { contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.encodeToByteArray()) } != null } == true)
        }
    }
    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) lifecycleScope.launch {
            // A backup is a few kilobytes; anything much larger is some other file.
            val text = onDisk { contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(MAX_BACKUP) } }
            finished(text != null && runCatching { model.import(text.decodeToString()) }.getOrDefault(false))
        }
    }

    /** The file can be in an online folder, and waiting for one must not freeze home. Null if anything goes wrong. */
    private suspend fun <T> onDisk(work: () -> T?): T? = withContext(Dispatchers.IO) { runCatching(work).getOrNull() }

    private fun finished(ok: Boolean) {
        backupDone?.invoke(ok)
        backupDone = null
    }

    private fun InputStream.readNBytesCompat(max: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > max) return null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        keepUprightOnPhones()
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
        lifecycleScope.launch {
            // Listening to the light wakes the camera service, so only for those who have it on a gesture.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                prefs.map { p -> Trigger.entries.any { p.action(it).act == Act.Torch } }.distinctUntilChanged().collectLatest { used ->
                    if (used) followTorch()
                }
            }
        }
        setContent { LauncherRoot(this, homePresses) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Folding and unfolding changes which rule applies.
        keepUprightOnPhones()
    }

    override fun onResume() {
        super.onResume()
        model.catchUp()
        QuietService.reconnect(this)
        // Shortcuts are only visible to the home app, so becoming it can add entries.
        model.refreshIfStale()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) homePresses++
    }

    override fun now() = System.currentTimeMillis()
    override fun update(transform: (Prefs) -> Prefs) = model.update(transform)
    override fun launch(app: AppEntry) { model.launch(app) }
    override fun showInfo(app: AppEntry) { model.showInfo(app) }
    override fun uninstall(app: AppEntry) { model.uninstall(app) }

    override fun changeRules(change: (Rules) -> Rules) = model.changeRules(change)
    override fun promptBefore(pkg: String): Prompt? = model.promptBefore(pkg)
    override fun useToday(pkg: String) = model.useToday(pkg)
    override fun spent(pkg: String) = model.spent(pkg)
    override fun sessionLeft(pkg: String) = model.sessions.remaining(pkg, SystemClock.elapsedRealtime())
    override fun startSession(pkg: String, seconds: Int, extra: Boolean) = model.startSession(pkg, seconds, extra)
    override fun declined(pkg: String) = model.declined(pkg)
    override fun review() = model.review()
    override fun sundayLook() = if (LocalDate.now().dayOfWeek == DayOfWeek.SUNDAY) model.review().week else null
    override fun clearUsage() = model.clearUsage()
    override fun shortcuts(app: AppEntry) = model.shortcutsOf(app)
    override fun unpin(app: AppEntry) = model.unpin(app)

    override fun openClock() { model.open(Intent(AlarmClock.ACTION_SHOW_ALARMS)) }
    override fun openPhone() { model.open(Intent(Intent.ACTION_DIAL)) }
    override fun openCamera() { model.open(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
    override fun openCalendar() {
        model.open(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR))
    }

    private var torchOn = false
    private val torch = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { if (cameraId == torchCamera) torchOn = enabled }
    }
    private val torchCamera by lazy {
        runCatching {
            val cameras = getSystemService(CameraManager::class.java)
            cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        }.getOrNull()
    }

    private suspend fun followTorch() {
        val cameras = getSystemService(CameraManager::class.java) ?: return
        try {
            runCatching { cameras.registerTorchCallback(torch, null) }
            awaitCancellation()
        } finally {
            runCatching { cameras.unregisterTorchCallback(torch) }
        }
    }

    override fun toggleTorch() {
        val camera = torchCamera ?: return
        // The camera app may be using the light.
        runCatching { getSystemService(CameraManager::class.java).setTorchMode(camera, !torchOn) }
    }

    override fun openSystem(page: SystemPage) {
        if (!model.open(Intent(page.action))) model.open(Intent(Settings.ACTION_SETTINGS))
    }

    override fun openBatterySettings() {
        if (!model.open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) showOwnInfo()
    }

    override fun searchWeb(query: String) {
        model.open(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query))
    }

    override fun openGoogle() {
        val search = SearchManager.INTENT_ACTION_GLOBAL_SEARCH
        // Always a new search. Google would otherwise come back with whatever page was left open in it.
        if (model.open(Intent(search).setPackage(GOOGLE_APP).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK))) return
        // Without the Google app, whatever else searches on this phone, and at the very least a browser.
        if (model.open(Intent(search))) return
        model.open(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER))
    }

    /** Chrome and its relatives have a page of its own for this, the one behind their search widget. Others only open. */
    override fun searchIn(browser: AppEntry) =
        model.open(Intent(Intent.ACTION_WEB_SEARCH).setClassName(browser.pkg, SiteService.SEARCH_PAGE))

    override fun browsers() = model.browsers()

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

    override fun isDefaultHome(): Boolean =
        if (Build.VERSION.SDK_INT >= 29) getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
        else packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName == packageName

    override fun requestDefaultHome() {
        if (Build.VERSION.SDK_INT < 29) return openHomeSettings()
        runCatching {
            askForRole.launch(getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME))
        }.onFailure { openHomeSettings() }
    }

    override fun openHomeSettings() { model.open(Intent(Settings.ACTION_HOME_SETTINGS)) }
    override fun isAccessEnabled() = PlainService.isEnabled(this)
    override fun isSitesEnabled() = SiteService.isEnabled(this)
    override fun isShortsEnabled() = ShortsService.isEnabled(this)
    override fun openAccessSettings() { model.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }

    override fun showOwnInfo() {
        model.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    override fun isQuietAllowed() = QuietService.isEnabled(this)

    override fun openPip() {
        if (!model.open(Intent("android.settings.PICTURE_IN_PICTURE_SETTINGS"))) model.open(Intent(Settings.ACTION_APPLICATION_SETTINGS))
    }

    override fun openQuietAccess() {
        val mine = ComponentName(this, QuietService::class.java).flattenToString()
        val direct = Build.VERSION.SDK_INT >= 30 && model.open(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, mine),
        )
        if (!direct) model.open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    override fun held() = QuietService.heldNow()

    override fun openHeld(item: Held) {
        val options = if (Build.VERSION.SDK_INT >= 34) ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle() else null
        runCatching { item.open?.send(this, 0, null, null, null, null, options) }
    }

    override fun dotsChanged() = QuietService.dotsChanged()

    override fun isProtected(): Boolean = Build.VERSION.SDK_INT >= 36 && runCatching {
        getSystemService(AdvancedProtectionManager::class.java).isAdvancedProtectionEnabled
    }.getOrDefault(false)

    override fun saveBackup(done: (Boolean) -> Unit) {
        backupDone = done
        runCatching { saveFile.launch("plain-backup.json") }.onFailure { finished(false) }
    }

    override fun restoreBackup(done: (Boolean) -> Unit) {
        backupDone = done
        runCatching { openFile.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }.onFailure { finished(false) }
    }

    override fun report() = CrashLog.report(this)

    override fun shareReport() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report())
        model.open(Intent.createChooser(send, null))
    }

    private companion object {
        const val MAX_BACKUP = 1_000_000
    }
}

/** Phones stay upright; tablets and unfolded phones turn freely. */
@SuppressLint("SourceLockedOrientationActivity")
fun Activity.keepUprightOnPhones() {
    val wanted = if (resources.configuration.smallestScreenWidthDp < 600) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    if (requestedOrientation != wanted) requestedOrientation = wanted
}
