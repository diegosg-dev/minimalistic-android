package app.plain.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.LauncherApps.ShortcutQuery
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.telecom.TelecomManager
import android.util.Log
import app.plain.core.ActiveMode
import app.plain.core.AppEntry
import app.plain.core.Catalog
import app.plain.core.Day
import app.plain.core.Limits
import app.plain.core.ModeRun
import app.plain.core.Prefs
import app.plain.core.Prompt
import app.plain.core.Review
import app.plain.core.Rules
import app.plain.core.SavedSessions
import app.plain.core.SessionTracker
import app.plain.core.Spent
import app.plain.core.UsageLog
import app.plain.core.activeMode
import app.plain.core.buildCatalog
import app.plain.core.isFixed
import app.plain.core.nextModeChange
import app.plain.core.review
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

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

    private val todayFile = JsonFile(File(context.noBackupFilesDir, "today.json"), Day.serializer(), scope, io)
    private val pastFile =
        JsonFile(File(context.noBackupFilesDir, "past.json"), ListSerializer(Day.serializer()), scope, io)

    private var entries: List<AppEntry> = appsFile.read().orEmpty()

    private val _prefs = MutableStateFlow((prefsFile.read() ?: Prefs()).settled(wallNow()))
    val prefs: StateFlow<Prefs> = _prefs.asStateFlow()

    private val _mode = MutableStateFlow(activeMode(_prefs.value.modes, _prefs.value.run, wallNow()))
    val mode: StateFlow<ActiveMode?> = _mode.asStateFlow()

    private val _catalog = MutableStateFlow(build())
    val catalog: StateFlow<Catalog> = _catalog.asStateFlow()

    /** Packages with something new, while the user has allowed Plain to see notifications. */
    val waiting = MutableStateFlow<Set<String>>(emptySet())

    private val heldFile = JsonFile(File(context.noBackupFilesDir, "held.json"), SetSerializer(Int.serializer()), scope, io)

    /**
     * Hashes of the notifications Plain holds, to tell them from those the user snoozed. Kept across
     * restarts, or what was held before one would only come back when its time is over.
     */
    var held: Set<Int> = heldFile.read().orEmpty()
        set(value) {
            if (value == field) return
            field = value
            heldFile.save(value)
        }

    val usage = UsageLog(todayFile.read() ?: Day(), pastFile.read().orEmpty())

    /** Always open, whatever the limits say: without these a phone could not be used or put right. */
    val exempt: Set<String> by lazy { findExempt() }

    /** Told whenever limits, modes or sessions change, so that the app in front is looked at again. */
    var onLimitsChanged: () -> Unit = {}

    private val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
    val sessions = SessionTracker(sessionsFile.read()?.takeIf { it.boot == boot }?.endsAt.orEmpty())

    private val refreshes = Channel<Unit>(Channel.CONFLATED)

    fun start() {
        scheduleModeChange()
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
                _catalog.value = build()
            }
        }
        refresh()
    }

    /** Cheap to call often: requests are merged, and nothing changes if the list is the same. */
    fun refresh() {
        refreshes.trySend(Unit)
    }

    fun rebuildForLocale() {
        _catalog.value = build()
        refresh()
    }

    private fun build() = buildCatalog(entries, _prefs.value, _mode.value.homeOr(_prefs.value.favourites))

    private fun ActiveMode?.homeOr(usual: List<String>) = this?.mode?.home?.ifEmpty { null } ?: usual

    fun update(transform: (Prefs) -> Prefs) {
        val old = _prefs.value
        val new = transform(old)
        if (new == old) return
        _prefs.value = new
        prefsFile.save(new)
        val modeBefore = _mode.value
        if (new.modes != old.modes || new.run != old.run) {
            _mode.value = activeMode(new.modes, new.run, wallNow())
            scheduleModeChange()
        }
        if (new.favourites != old.favourites || new.folders != old.folders || new.renamed != old.renamed || new.hidden != old.hidden ||
            _mode.value?.mode?.home != modeBefore?.mode?.home
        ) {
            _catalog.value = build()
        }
        if (new.rules != old.rules || _mode.value != modeBefore) onLimitsChanged()
    }

    fun changeRules(change: (Rules) -> Rules) = update { it.withRules(wallNow(), change) }

    /** Applies whatever has come due: looser limits, and modes that started or ended. */
    fun catchUp() {
        update { it.settled(wallNow()) }
        val now = activeMode(_prefs.value.modes, _prefs.value.run, wallNow())
        if (now == _mode.value) return
        val homeChanged = now?.mode?.home != _mode.value?.mode?.home
        _mode.value = now
        if (homeChanged) _catalog.value = build()
        onLimitsChanged()
    }

    private var modeChange: Job? = null

    /**
     * Looks again when the next mode starts or ends. The delay stands still while the phone sleeps,
     * so [catchUp] is also called whenever the screen turns on.
     */
    private fun scheduleModeChange() {
        modeChange?.cancel()
        modeChange = scope.launch {
            while (true) {
                val next = nextModeChange(_prefs.value.modes, _prefs.value.run, wallNow()) ?: break
                delay((next - wallNow()).coerceAtLeast(0) + 50)
                catchUp()
            }
        }
    }

    /** False if a mode that has to run its course is on. */
    fun startMode(id: String, until: Long?): Boolean {
        catchUp()
        if (_mode.value?.isFixed(_prefs.value.rules) == true) return false
        update { it.copy(run = ModeRun(id, until)) }
        return true
    }

    /** Ends the mode that is on. A scheduled one stays off until its hours are over. */
    fun endMode(): Boolean {
        catchUp()
        if (_mode.value?.isFixed(_prefs.value.rules) == true) return false
        val scheduled = activeMode(_prefs.value.modes, null, wallNow())
        update { it.copy(run = scheduled?.let { s -> ModeRun(null, s.until) }) }
        return true
    }

    // ---- Limits ----

    fun limits(): Limits = Limits(_prefs.value.rules, _mode.value, exempt) { usage.of(it).ms }

    /** What stands between the user and [pkg] when it is opened from the launcher. */
    fun promptBefore(pkg: String): Prompt? {
        catchUp()
        settleUsage()
        return sessions.opening(pkg, SystemClock.elapsedRealtime(), limits())
    }

    fun onFront(pkg: String?, paused: Boolean = false) {
        val counted = pkg?.takeIf { it != context.packageName }
        saveUsage(usage.onFront(counted, SystemClock.elapsedRealtime(), today(), paused, sinceMidnight()))
    }

    fun settleUsage() = saveUsage(usage.settle(SystemClock.elapsedRealtime(), today(), sinceMidnight()))

    private fun saveUsage(rolled: Boolean) {
        todayFile.save(usage.today)
        if (rolled) pastFile.save(usage.past)
    }

    fun declined(pkg: String) {
        usage.declined(pkg)
        saveUsage(false)
    }

    fun clearUsage() {
        // Today's count is what daily limits rest on, so clearing it would be a way around them.
        usage.clear(keepToday = _prefs.value.slowToLoosen && _prefs.value.budgets.isNotEmpty())
        saveUsage(true)
    }

    fun review(): Review {
        settleUsage()
        return review(usage.today, usage.past)
    }

    private fun today() = LocalDate.now().toString()

    private fun sinceMidnight() = java.time.LocalTime.now().toNanoOfDay() / 1_000_000
    private fun wallNow() = System.currentTimeMillis()

    private fun findExempt(): Set<String> = buildSet {
        add(context.packageName)
        addAll(listOf("android", "com.android.systemui", "com.android.phone", "com.android.server.telecom", "com.android.emergency"))
        fun handler(intent: Intent) = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName?.let(::add)
        handler(Intent(Settings.ACTION_SETTINGS))
        handler(Intent(Intent.ACTION_DIAL))
        runCatching { context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let(::add) }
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
                } + pinned(profile, serial, work = profile != me)
        }.distinctBy { it.id }
    } catch (e: RuntimeException) {
        // The system server can be busy or a profile can vanish mid-query. Keep the last good list.
        Log.w("Plain", "Could not list apps", e)
        null
    }

    // ---- Shortcuts. Android only shares them with the current home screen app. ----

    private fun shortcuts(user: UserHandle, flags: Int, pkg: String? = null): List<ShortcutInfo> = try {
        if (!launcherApps.hasShortcutHostPermission()) emptyList()
        else launcherApps.getShortcuts(ShortcutQuery().setQueryFlags(flags).setPackage(pkg), user).orEmpty()
    } catch (e: RuntimeException) {
        // Locked profile, or no longer the home app.
        Log.w("Plain", "Could not read shortcuts", e)
        emptyList()
    }

    private fun ShortcutInfo.entry(serial: Long, work: Boolean) = AppEntry(
        pkg = `package`, cls = activity?.className.orEmpty(), user = serial,
        label = (shortLabel ?: longLabel)?.toString()?.trim().orEmpty().ifEmpty { id },
        work = work, shortcut = id,
    )

    /** Web pages and the like that other apps placed on the home screen. */
    private fun pinned(profile: UserHandle, serial: Long, work: Boolean): List<AppEntry> =
        shortcuts(profile, ShortcutQuery.FLAG_MATCH_PINNED).filter { it.isEnabled }.map { it.entry(serial, work) }

    /** What an app offers on a long press, such as "New message". */
    fun shortcutsOf(app: AppEntry): List<AppEntry> {
        if (app.shortcut != null) return emptyList()
        val user = userManager.getUserForSerialNumber(app.user) ?: return emptyList()
        val flags = ShortcutQuery.FLAG_MATCH_DYNAMIC or ShortcutQuery.FLAG_MATCH_MANIFEST
        return shortcuts(user, flags, app.pkg).filter { it.isEnabled }
            .sortedWith(compareBy<ShortcutInfo> { it.isDynamic }.thenBy { it.rank })
            .take(4).map { it.entry(app.user, app.work) }
    }

    /** Puts a freshly accepted shortcut on home if there is room; it is in the app list either way. */
    fun pinned(info: ShortcutInfo) {
        val entry = info.entry(userManager.getSerialNumberForUser(info.userHandle), info.userHandle != Process.myUserHandle())
        if (_prefs.value.favourites.size < Prefs.MAX_FAVOURITES) update { it.withFavourite(entry.id) }
        refresh()
    }

    fun unpin(app: AppEntry) {
        val user = userManager.getUserForSerialNumber(app.user) ?: return
        val rest = shortcuts(user, ShortcutQuery.FLAG_MATCH_PINNED, app.pkg).map { it.id } - app.shortcut
        attempt { launcherApps.pinShortcuts(app.pkg, rest.filterNotNull(), user) }
        update { it.withoutFavourite(app.id) }
        refresh()
    }

    fun launch(app: AppEntry, bounds: Rect? = null): Boolean = attempt {
        if (app.shortcut != null) launcherApps.startShortcut(app.pkg, app.shortcut, bounds, null, app.handle())
        else launcherApps.startMainActivity(ComponentName(app.pkg, app.cls), app.handle(), bounds, null)
    }

    fun showInfo(app: AppEntry): Boolean = attempt {
        val main = entries.firstOrNull { it.pkg == app.pkg && it.user == app.user && it.shortcut == null } ?: app
        launcherApps.startAppDetailsActivity(ComponentName(main.pkg, main.cls), main.handle(), null, null)
    }

    fun uninstall(app: AppEntry): Boolean = open(
        Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.pkg, null))
            .putExtra(Intent.EXTRA_USER, app.handle()),
    )

    fun open(intent: Intent): Boolean = attempt {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** [extra] marks time asked for after a limit, which makes the next wait longer. */
    fun startSession(pkg: String, minutes: Int, extra: Boolean = false) {
        sessions.start(pkg, SystemClock.elapsedRealtime(), minutes)
        sessionsFile.save(SavedSessions(boot, sessions.snapshot))
        if (extra) {
            usage.extended(pkg)
            saveUsage(false)
        }
        onLimitsChanged()
    }

    // ---- Backup file ----

    fun export(): String = backupJson.encodeToString(Prefs.serializer(), _prefs.value)

    /** False if [text] is not a Plain backup. Limits that are slow to loosen stay that way. */
    fun import(text: String): Boolean {
        val read = try {
            backupJson.decodeFromString(Prefs.serializer(), text)
        } catch (_: IllegalArgumentException) {
            return false
        }
        update { old ->
            val rules = old.withRules(wallNow()) { read.chosen }
            read.copy(
                timed = rules.timed, budgets = rules.budgets, pauseSeconds = rules.pauseSeconds, modes = rules.modes,
                slowToLoosen = rules.slowToLoosen, wanted = rules.wanted, wantedAt = rules.wantedAt, run = old.run,
            )
        }
        return true
    }

    fun spent(pkg: String): Spent? = usage.spent(pkg)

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

    private companion object {
        val backupJson = Json { ignoreUnknownKeys = true; coerceInputValues = true; prettyPrint = true }
    }
}
