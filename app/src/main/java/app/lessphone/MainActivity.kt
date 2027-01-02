package app.lessphone

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.SearchManager
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.lessphone.core.Act
import app.lessphone.core.AppEntry
import app.lessphone.core.Prefs
import app.lessphone.core.Prompt
import app.lessphone.core.Rules
import app.lessphone.core.Trigger
import app.lessphone.data.BackupRestore
import app.lessphone.service.Held
import app.lessphone.service.LessPhoneService
import app.lessphone.service.QuietService
import app.lessphone.service.ShortsService
import app.lessphone.service.SiteService
import app.lessphone.ui.GOOGLE_APP
import app.lessphone.ui.LauncherHost
import app.lessphone.ui.LauncherRoot
import app.lessphone.ui.PRIVACY_URL
import app.lessphone.ui.SUPPORT_EMAIL
import app.lessphone.ui.SystemPage
import app.lessphone.ui.rememberHomeInfo
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.DayOfWeek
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
        onSaveBackupResult(uri)
    }

    internal fun hasPendingBackupCallback(): Boolean = backupDone != null

    internal fun onSaveBackupResult(uri: Uri?) {
        val done = backupDone
        backupDone = null
        if (uri != null && done != null) lifecycleScope.launch {
            val text = model.export()
            done(onDisk { contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.encodeToByteArray()) } != null } == true)
        }
    }
    private var restoreDone: ((BackupRestore?) -> Unit)? = null
    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val done = restoreDone
        restoreDone = null
        if (uri != null && done != null) lifecycleScope.launch {
            // A backup is a few kilobytes; anything much larger is some other file.
            val text = onDisk { contentResolver.openInputStream(uri)?.use { it.readNBytesCompat(MAX_BACKUP) } }
            done(text?.let { runCatching { model.prepareImport(it.decodeToString()) }.getOrNull() })
        }
    }

    /** The file can be in an online folder, and waiting for one must not freeze home. Null if anything goes wrong. */
    private suspend fun <T> onDisk(work: () -> T?): T? = withContext(Dispatchers.IO) { runCatching(work).getOrNull() }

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
            prefs.map { Triple(it.statusBar, it.keepHome, it.setupStep != null) }.distinctUntilChanged().collect { dress() }
        }
        lifecycleScope.launch {
            // Listening to the light wakes the camera service, so only for those who have it on a gesture.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                prefs.map { p -> Trigger.entries.any { p.action(it).act == Act.Torch } }.distinctUntilChanged().collectLatest { used ->
                    if (used) followTorch()
                }
            }
        }
        setContent {
            val info = rememberHomeInfo()
            // The overview can stay open across a block expiry or the start of a new usage day.
            LaunchedEffect(info.date, info.time) {
                model.catchUp()
                if (usageDay.value.date != today().toString()) model.settleUsage()
            }
            LauncherRoot(this, homePresses, info)
        }
    }

    /**
     * Beside another home screen this is an app like any other with a status bar.
     * Keep LessPhone visible in Recents whenever setup is still running or it is not yet the default home screen,
     * so switching to Android Settings to allow restricted settings or accessibility never hides it.
     */
    private fun dress() {
        val defaultHome = isDefaultHome()
        val app = prefs.value.keepHome && !defaultHome
        val inRecents = shouldShowInRecents(prefs.value, defaultHome)
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        if (app || prefs.value.statusBar) bars.show(WindowInsetsCompat.Type.statusBars())
        else bars.hide(WindowInsetsCompat.Type.statusBars())
        runCatching {
            getSystemService(ActivityManager::class.java).appTasks
                .filter { it.taskInfo?.baseIntent?.component == componentName }.forEach { it.setExcludeFromRecents(!inRecents) }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Folding and unfolding changes which rule applies.
        keepUprightOnPhones()
    }

    override fun onResume() {
        super.onResume()
        // The home screen may have been changed in Android's settings.
        dress()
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
    override fun loosensActiveBlock(change: (Rules) -> Rules) = model.loosensActiveBlock(change)
    override fun hasActiveDailyLimit() = model.hasActiveDailyLimit()
    override fun promptBefore(pkg: String): Prompt? = model.promptBefore(pkg)
    override fun standing(pkg: String) = model.standing(pkg)
    override fun useToday(pkg: String) = model.useToday(pkg)
    override fun leftToday(pkg: String) = model.leftToday(pkg)
    override fun shareLeft(pkg: String) = model.shareLeft(pkg)
    override fun today() = model.day()
    override fun spent(pkg: String) = model.spent(pkg)
    override fun sessionLeft(pkg: String) = model.sessions.remaining(pkg, SystemClock.elapsedRealtime())
    override fun startSession(pkg: String, seconds: Int, extra: Boolean) = model.startSession(pkg, seconds, extra)
    override fun declined(pkg: String) = model.declined(pkg)
    override fun review() = model.review()
    override fun sundayLook() = if (model.day().dayOfWeek == DayOfWeek.SUNDAY) model.weekBack() else null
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
    private var torchCamera: String? = null
    private var torchCameraChecked = false
    private val torch = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchCamera) torchOn = enabled
        }
    }

    private fun findTorchCamera(): String? = runCatching {
        val cameras = getSystemService(CameraManager::class.java) ?: return null
        val withFlash = cameras.cameraIdList.filter {
            cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        withFlash.firstOrNull {
            cameras.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: withFlash.firstOrNull()
    }.getOrNull()

    private suspend fun followTorch() {
        val cameras = getSystemService(CameraManager::class.java) ?: return
        if (!torchCameraChecked) {
            torchCamera = withContext(Dispatchers.Default) { findTorchCamera() }
            torchCameraChecked = true
        }
        try {
            runCatching { cameras.registerTorchCallback(torch, null) }
            awaitCancellation()
        } finally {
            runCatching { cameras.unregisterTorchCallback(torch) }
        }
    }

    override fun toggleTorch() {
        if (!torchCameraChecked) {
            torchCamera = findTorchCamera()
            torchCameraChecked = true
        }
        val camera = torchCamera ?: return
        // The camera app may be using the light.
        runCatching { getSystemService(CameraManager::class.java)?.setTorchMode(camera, !torchOn) }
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
    override fun defaultBrowser() = model.defaultBrowser()

    override fun openNotifications() {
        if (!LessPhoneService.openNotifications()) expandShade("expandNotificationsPanel")
    }

    override fun openQuickSettings() {
        if (!LessPhoneService.openQuickSettings()) expandShade("expandSettingsPanel")
    }

    override fun showRecents() = LessPhoneService.showRecents()

    /** Not public API, but the long-standing way for launchers; harmless if it ever goes away. */
    @SuppressLint("WrongConstant", "PrivateApi")
    private fun expandShade(method: String) {
        runCatching { Class.forName("android.app.StatusBarManager").getMethod(method).invoke(getSystemService("statusbar")) }
    }

    override fun lockScreen() = LessPhoneService.lockScreen()

    override fun isDefaultHome(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 29) getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_HOME) == true
        else packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName == packageName
    }.getOrDefault(false)

    override fun requestDefaultHome() {
        if (Build.VERSION.SDK_INT < 29) return openHomeSettings()
        runCatching {
            askForRole.launch(getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_HOME))
        }.onFailure { openHomeSettings() }
    }

    override fun openHomeSettings() { model.open(Intent(Settings.ACTION_HOME_SETTINGS)) }
    override fun isAccessEnabled() = LessPhoneService.isEnabled(this)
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
        runCatching { saveFile.launch("lessphone-backup.json") }.onFailure {
            backupDone = null
            done(false)
        }
    }

    override fun restoreBackup(done: (BackupRestore?) -> Unit) {
        restoreDone = done
        runCatching { openFile.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }.onFailure {
            restoreDone = null
            done(null)
        }
    }

    override fun openPrivacy() {
        model.open(Intent(Intent.ACTION_VIEW, PRIVACY_URL.toUri()))
    }

    override fun contactSupport() {
        model.open(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", SUPPORT_EMAIL, null)))
    }

    override fun report() = CrashLog.report(this, defaultHome = isDefaultHome(), keepHome = prefs.value.keepHome)

    internal fun buildShareReportIntent(text: String): Intent = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
        .putExtra(Intent.EXTRA_SUBJECT, "LessPhone ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) problem report")
        .putExtra(Intent.EXTRA_TEXT, text)

    override fun shareReport(report: String) {
        model.open(Intent.createChooser(buildShareReportIntent(report), null))
    }

    override fun copyReport(report: String): Boolean = runCatching {
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("LessPhone report", report))
        true
    }.getOrDefault(false)

    private companion object {
        const val MAX_BACKUP = 1_000_000
    }
}

/** Keep LessPhone visible in Recents while first-run setup is open or until it is the default home screen. */
internal fun shouldShowInRecents(prefs: Prefs, isDefaultHome: Boolean): Boolean =
    prefs.setupStep != null || !isDefaultHome

/** Phones stay upright; tablets and unfolded phones turn freely. */
@SuppressLint("SourceLockedOrientationActivity")
fun Activity.keepUprightOnPhones() {
    val wanted = if (resources.configuration.smallestScreenWidthDp < 600) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    if (requestedOrientation != wanted) requestedOrientation = wanted
}
