package app.plain.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import app.plain.core.AppEntry
import app.plain.core.Catalog
import app.plain.core.Prefs
import app.plain.core.SavedSessions
import app.plain.core.SessionTracker
import app.plain.core.buildCatalog
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer

/**
 * Everything the launcher knows. Lives as long as the process; main thread only.
 *
 * The app list is cached on disk so the first frame after a cold start is already complete, then
 * refreshed from Android in the background.
 */
class LauncherModel(
    private val context: Context,
    private val scope: CoroutineScope,
    io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)

    private val prefsFile = JsonFile(File(context.filesDir, "prefs.json"), Prefs.serializer(), scope, io)
    private val appsFile =
        JsonFile(File(context.noBackupFilesDir, "apps.json"), ListSerializer(AppEntry.serializer()), scope, io)
    private val sessionsFile =
        JsonFile(File(context.noBackupFilesDir, "sessions.json"), SavedSessions.serializer(), scope, io)

    private var entries: List<AppEntry> = appsFile.read().orEmpty()

    private val _prefs = MutableStateFlow(prefsFile.read() ?: Prefs())
    val prefs: StateFlow<Prefs> = _prefs.asStateFlow()

    private val _catalog = MutableStateFlow(buildCatalog(entries, _prefs.value))
    val catalog: StateFlow<Catalog> = _catalog.asStateFlow()

    private val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
    val sessions = SessionTracker(sessionsFile.read()?.takeIf { it.boot == boot }?.endsAt.orEmpty())

    private val refreshes = Channel<Unit>(Channel.CONFLATED)

    fun start() {
        launcherApps.registerCallback(
            object : LauncherApps.Callback() {
                override fun onPackageRemoved(pkg: String, user: UserHandle) = refresh()
                override fun onPackageAdded(pkg: String, user: UserHandle) = refresh()
                override fun onPackageChanged(pkg: String, user: UserHandle) = refresh()
                override fun onPackagesAvailable(pkgs: Array<String>, user: UserHandle, replacing: Boolean) = refresh()
                override fun onPackagesUnavailable(pkgs: Array<String>, user: UserHandle, replacing: Boolean) = refresh()
            },
            Handler(Looper.getMainLooper()),
        )
        scope.launch {
            for (request in refreshes) {
                val fresh = withContext(Dispatchers.Default) { queryApps() } ?: continue
                if (fresh == entries) continue
                entries = fresh
                appsFile.save(fresh)
                _catalog.value = buildCatalog(fresh, _prefs.value)
            }
        }
        refresh()
    }

    /** Cheap to call often: requests are merged, and nothing changes if the list is the same. */
    fun refresh() {
        refreshes.trySend(Unit)
    }

    fun rebuildForLocale() {
        _catalog.value = buildCatalog(entries, _prefs.value)
        refresh()
    }

    fun update(transform: (Prefs) -> Prefs) {
        val old = _prefs.value
        val new = transform(old)
        if (new == old) return
        _prefs.value = new
        prefsFile.save(new)
        if (new.favourites != old.favourites || new.renamed != old.renamed || new.hidden != old.hidden) {
            _catalog.value = buildCatalog(entries, new)
        }
    }

    private fun queryApps(): List<AppEntry>? = try {
        val me = Process.myUserHandle()
        launcherApps.profiles.flatMap { profile ->
            val serial = userManager.getSerialNumberForUser(profile)
            launcherApps.getActivityList(null, profile)
                .filter { it.componentName.packageName != context.packageName }
                .map {
                    AppEntry(
                        pkg = it.componentName.packageName,
                        cls = it.componentName.className,
                        user = serial,
                        label = it.label?.toString()?.trim().orEmpty().ifEmpty { it.componentName.packageName },
                        system = it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                        work = profile != me,
                    )
                }
        }.distinctBy { it.id }
    } catch (e: RuntimeException) {
        // The system server can be busy or a profile can vanish mid-query. Keep the last good list.
        Log.w("Plain", "Could not list apps", e)
        null
    }

    fun launch(app: AppEntry, bounds: Rect? = null): Boolean = attempt {
        launcherApps.startMainActivity(ComponentName(app.pkg, app.cls), app.handle(), bounds, null)
    }

    fun showInfo(app: AppEntry): Boolean = attempt {
        launcherApps.startAppDetailsActivity(ComponentName(app.pkg, app.cls), app.handle(), null, null)
    }

    fun uninstall(app: AppEntry): Boolean = open(
        Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.pkg, null))
            .putExtra(Intent.EXTRA_USER, app.handle()),
    )

    fun open(intent: Intent): Boolean = attempt {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun startSession(pkg: String, minutes: Int) {
        sessions.start(pkg, SystemClock.elapsedRealtime(), minutes)
        sessionsFile.save(SavedSessions(boot, sessions.snapshot))
    }

    private fun AppEntry.handle(): UserHandle =
        userManager.getUserForSerialNumber(user) ?: throw IllegalStateException("Profile $user is gone")

    private inline fun attempt(block: () -> Unit): Boolean = try {
        block()
        true
    } catch (e: RuntimeException) {
        // Uninstalled a moment ago, disabled, or a paused work profile: refresh rather than crash.
        Log.w("Plain", "Could not open", e)
        refresh()
        false
    }
}
