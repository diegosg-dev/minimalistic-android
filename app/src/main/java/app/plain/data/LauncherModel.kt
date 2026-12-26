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
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.telecom.TelecomManager
import android.util.Log
import app.plain.core.AppEntry
import app.plain.core.AppDay
import app.plain.core.Catalog
import app.plain.core.Day
import app.plain.core.Limits
import app.plain.core.Prefs
import app.plain.core.Prompt
import app.plain.core.Review
import app.plain.core.Rules
import app.plain.core.SavedSessions
import app.plain.core.SessionTracker
import app.plain.core.Site
import app.plain.core.Spent
import app.plain.core.UsageLog
import app.plain.core.WeekBack
import app.plain.core.buildCatalog
import app.plain.core.namedApps
import app.plain.core.ownerOf
import app.plain.core.review
import app.plain.core.weekBack
import app.plain.service.inCall
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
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
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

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

    private val prefsFile = JsonFile(File(context.filesDir, "prefs.json"), PrefsFormat, scope, io)
    private val appsFile =
        JsonFile(File(context.noBackupFilesDir, "apps.json"), ListSerializer(AppEntry.serializer()), scope, io)
    private val sessionsFile =
        JsonFile(File(context.noBackupFilesDir, "sessions.json"), SavedSessions.serializer(), scope, io)

    private val todayFile = JsonFile(File(context.noBackupFilesDir, "today.json"), Day.serializer(), scope, io)
    private val pastFile =
        JsonFile(File(context.noBackupFilesDir, "past.json"), ListSerializer(Day.serializer()), scope, io)

    private var entries: List<AppEntry> = appsFile.read().orEmpty()

    private val _prefs = MutableStateFlow((prefsFile.read()?.checked() ?: Prefs()).settled(wallNow()))
    val prefs: StateFlow<Prefs> = _prefs.asStateFlow()

    /** Kept between changes to home, which leave the names and their order alone. */
    private var named = namedApps(entries, _prefs.value.renamed)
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

    /** By far the largest file, and home does without it: read on the side, or when something asks for it sooner. */
    private val storedPast = lazy { pastFile.read().orEmpty() }
    val usage = UsageLog(todayFile.read() ?: Day(), storedPast)
    /** Whether a day has ended since [saveUsage]. */
    private var dayEnded = false
    private val _usageDay = MutableStateFlow(usage.today)
    val usageDay: StateFlow<Day> = _usageDay.asStateFlow()

    /** Always open, whatever the limits say: without these a phone could not be used or put right. */
    val exempt: Set<String> get() = foundExempt ?: findExempt().also { foundExempt = it }
    private var foundExempt: Set<String>? = null

    /** Told whenever limits or sessions change, so that the app in front is looked at again. */
    var onLimitsChanged: () -> Unit = {}

    private val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
    val sessions = SessionTracker(sessionsFile.read()?.takeIf { it.boot == boot }?.endsAt.orEmpty())

    private val refreshes = Channel<Unit>(Channel.CONFLATED)
    private var listedAt = 0L
    private var listedFor: Any? = null

    init {
        scope.launch(io) { storedPast.value }
    }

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
                val source = withContext(Dispatchers.Default) { appSource() }
                // Another phone app may have been chosen since.
                foundExempt = withContext(Dispatchers.Default) { findExempt() }
                val fresh = withContext(Dispatchers.Default) { queryApps() } ?: continue
                listedAt = SystemClock.elapsedRealtime()
                listedFor = source
                if (fresh == entries) continue
                entries = fresh
                appsFile.save(fresh)
                rename()
                // Limits from before the site was known.
                for (app in fresh) if (app.site != null) update { it.moved(app.pkg, app.place) }
            }
        }
        refresh()
    }

    /** Cheap to call often: requests are merged, and nothing changes if the list is the same. */
    fun refresh() {
        refreshes.trySend(Unit)
    }

    /**
     * For every return to home. Android tells us when an app comes or goes, so reading every name again
     * is only worth it if there is a new profile, shortcuts became visible, or it has been a while.
     */
    fun refreshIfStale() {
        if (listedFor == null || SystemClock.elapsedRealtime() - listedAt > STALE_MS) return refresh()
        // Both questions go to another process, and home should not wait for the answers.
        scope.launch { if (listedFor != withContext(Dispatchers.Default) { appSource() }) refresh() }
    }

    private fun appSource(): Any = runCatching { launcherApps.hasShortcutHostPermission() to launcherApps.profiles }.getOrDefault(Unit)

    fun rebuildForLocale() {
        rename()
        refresh()
    }

    private fun build() = buildCatalog(entries, _prefs.value, named)

    /** After anything that changes the names or their order. */
    private fun rename() {
        named = namedApps(entries, _prefs.value.renamed)
        _catalog.value = build()
    }

    fun update(transform: (Prefs) -> Prefs) {
        val old = _prefs.value
        val new = transform(old)
        if (new == old) return
        _prefs.value = new
        prefsFile.save(new)
        if (new.renamed != old.renamed) rename()
        else if (new.favourites != old.favourites || new.folders != old.folders || new.hidden != old.hidden) _catalog.value = build()
        if (new.rules != old.rules) {
            // Time that was given before does not hold against a new block.
            val shut = new.blockedUntil.filter { (place, until) -> until > (old.blockedUntil[place] ?: 0) }.keys
            if (shut.isNotEmpty()) {
                shut.forEach(sessions::stop)
                sessionsFile.save(SavedSessions(boot, sessions.snapshot))
            }
            onLimitsChanged()
        }
    }

    fun changeRules(change: (Rules) -> Rules) = update { it.withRules(wallNow(), change) }

    /** Apply pending changes once the waiting period has elapsed. */
    fun catchUp() {
        update { it.settled(wallNow()) }
    }

    // ---- Websites that a browser installed as apps ----

    private var webApp: String? = null

    fun isWebApp(pkg: String): Boolean = entries.any { it.pkg == pkg && it.isWebApp }

    /** Android shows such an app for a moment before its browser takes over. */
    fun cameToFront(pkg: String) {
        if (isWebApp(pkg)) webApp = pkg
    }

    /** Which one the browser is showing: the last that was opened, or the only one there is. */
    fun webAppInFront(): String? = webApp?.takeIf(::isWebApp) ?: entries.filter { it.isWebApp }.map { it.pkg }.distinct().singleOrNull()

    /** What limits know [pkg] by. */
    fun placeOf(pkg: String): String = entries.firstOrNull { it.pkg == pkg && it.shortcut == null }?.place ?: pkg

    /** The site of a web app, which it says itself. One that is only a part of a site stays an app of its own. */
    private fun siteOf(pkg: String): String? = runCatching {
        val said = context.packageManager.getApplicationInfo(pkg, PackageManager.GET_META_DATA).metaData
        val scope = Uri.parse(said.getString("org.chromium.webapk.shell_apk.scope"))
        if (scope.path.orEmpty().trim('/').isEmpty()) Site.host(scope.host) else null
    }.getOrNull()

    // ---- Limits ----

    fun limits(): Limits = Limits(_prefs.value.rules, exempt, LocalDateTime.now()) { usage.today.msOf(it) }

    /** Today's counts for [pkg], with the time in its short videos included. */
    fun useToday(pkg: String): AppDay = usage.of(pkg).copy(ms = usage.today.msOf(pkg))

    /** What stands between the user and [pkg] when it is opened from the launcher. */
    fun promptBefore(pkg: String): Prompt? {
        catchUp()
        settleUsage()
        // Back to the call from home. The service looks again once it is over.
        if (context.inCall()) return null
        return sessions.opening(pkg, SystemClock.elapsedRealtime(), limits())
    }

    /** Whether a player of [pkg] may no longer run, not even over other apps. */
    fun isOver(pkg: String): Boolean = sessions.isOver(pkg, SystemClock.elapsedRealtime(), limits())

    fun onFront(pkg: String?, paused: Boolean = false, owner: String? = pkg?.let(::ownerOf)) {
        val counted = pkg?.takeIf { it != context.packageName }
        saveUsage(usage.onFront(counted, SystemClock.elapsedRealtime(), today(), paused, sinceMidnight(), owner))
    }

    fun settleUsage() = saveUsage(usage.settle(SystemClock.elapsedRealtime(), today(), sinceMidnight()))

    /** Counts up to now for a decision, without a write to disk. Whoever asks calls [onFront] right after, which saves it. */
    fun countUsage() {
        if (usage.settle(SystemClock.elapsedRealtime(), today(), sinceMidnight())) dayEnded = true
    }

    private fun saveUsage(rolled: Boolean) {
        if (rolled || dayEnded) pastFile.save(usage.past)
        dayEnded = false
        // Nothing was counted, such as when an app is opened from home.
        if (_usageDay.value == usage.today) return
        _usageDay.value = usage.today
        todayFile.save(usage.today)
    }

    fun declined(pkg: String) {
        usage.declined(pkg)
        saveUsage(false)
    }

    fun clearUsage() {
        // Today's count is what daily limits rest on, so clearing it would be a way around them.
        usage.clear(keepToday = _prefs.value.slowToLoosen && _prefs.value.rules.hasBudgets)
        saveUsage(true)
    }

    fun review(): Review {
        settleUsage()
        return review(usage.today, usage.past)
    }

    fun weekBack(): WeekBack? {
        settleUsage()
        return weekBack(usage.today, usage.past)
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
            val type = if (profile != me && Build.VERSION.SDK_INT >= 35) runCatching { launcherApps.getLauncherUserInfo(profile)?.userType }.getOrNull() else null
            val work = profile != me && (type == null || type == UserManager.USER_TYPE_PROFILE_MANAGED)
            val twin = profile != me && !work
            launcherApps.getActivityList(null, profile)
                .filter { it.componentName.packageName != context.packageName }
                .map {
                    AppEntry(
                        pkg = it.componentName.packageName,
                        cls = it.componentName.className,
                        user = serial,
                        label = it.label?.toString()?.trim().orEmpty().ifEmpty { it.componentName.packageName },
                        system = it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                        work = work,
                        twin = twin,
                    ).let { app -> if (app.isWebApp && profile == me) app.copy(site = siteOf(app.pkg)) else app }
                } + pinned(profile, serial, work).map { it.copy(twin = twin) }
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
            .take(4).map { it.entry(app.user, app.work).copy(twin = app.twin) }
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
        cameToFront(app.pkg)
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

    /** Only browsers answer for an address without a site; apps that open links of their own do not. */
    fun browsers(): Set<String> = try {
        val web = Intent(Intent.ACTION_VIEW, Uri.fromParts("https", "", null)).addCategory(Intent.CATEGORY_BROWSABLE)
        context.packageManager.queryIntentActivities(web, PackageManager.MATCH_ALL).mapTo(HashSet()) { it.activityInfo.packageName }
    } catch (_: RuntimeException) {
        emptySet()
    }

    fun startSession(pkg: String, seconds: Int, extra: Boolean = false) {
        val duration = seconds * 1_000L
        val closes = if (extra) null else limits().closesIn(pkg)
        sessions.startMs(pkg, SystemClock.elapsedRealtime(), minOf(duration, closes ?: duration))
        sessionsFile.save(SavedSessions(boot, sessions.snapshot))
        if (extra) {
            usage.extended(pkg)
            saveUsage(false)
        }
        onLimitsChanged()
    }

    // ---- Backup file ----

    fun export(): String = backupJson.encodeToString(PrefsFormat, _prefs.value)

    /** False if [text] is not a Plain backup. Limits that are slow to loosen stay that way. */
    fun import(text: String): Boolean {
        val read = try {
            val json = backupJson.parseToJsonElement(text) as? JsonObject ?: return false
            // Everything has a default, so any other JSON file would pass for a backup and wipe the setup.
            if (Prefs.serializer().descriptor.elementNames.none { it in json }) return false
            backupJson.decodeFromJsonElement(PrefsFormat, json).checked()
        } catch (_: IllegalArgumentException) {
            return false
        }
        update { old ->
            val next = old.withRules(wallNow()) { read.chosen }
            read.with(next.rules).copy(wanted = next.wanted, wantedAt = next.wantedAt)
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
        const val STALE_MS = 10 * 60_000L
        val backupJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true; prettyPrint = true }
    }
}
