package app.lessphone.data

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
import app.lessphone.core.AppEntry
import app.lessphone.core.AppDay
import app.lessphone.core.Catalog
import app.lessphone.core.Day
import app.lessphone.core.Hours
import app.lessphone.core.Limits
import app.lessphone.core.Prefs
import app.lessphone.core.Prompt
import app.lessphone.core.Review
import app.lessphone.core.Rules
import app.lessphone.core.SetupStep
import app.lessphone.core.SavedSessions
import app.lessphone.core.SessionTracker
import app.lessphone.core.Site
import app.lessphone.core.Spent
import app.lessphone.core.UsageLog
import app.lessphone.core.WeekBack
import app.lessphone.core.Weekend
import app.lessphone.core.buildCatalog
import app.lessphone.core.namedApps
import app.lessphone.core.ownerOf
import app.lessphone.core.review
import app.lessphone.core.weekBack
import app.lessphone.service.homePackage
import app.lessphone.service.inCall
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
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

    private val knownApps = appsFile.read()
    private var entries: List<AppEntry> = knownApps.orEmpty()
    private var indexedEntries: List<AppEntry>? = null
    private var webAppPkgs: Set<String> = emptySet()
    private var placeByPkg: Map<String, String> = emptyMap()
    private var knownPkgs: Set<String> = emptySet()

    private fun ensureIndexed() {
        val list = entries
        if (indexedEntries === list) return
        val webs = HashSet<String>()
        val places = HashMap<String, String>()
        val pkgs = HashSet<String>(list.size)
        for (entry in list) {
            pkgs.add(entry.pkg)
            if (entry.isWebApp) webs.add(entry.pkg)
            if (entry.shortcut == null) places.putIfAbsent(entry.pkg, entry.place)
        }
        webAppPkgs = webs
        placeByPkg = places
        knownPkgs = pkgs
        indexedEntries = list
    }

    private val _prefs = MutableStateFlow(
        (prefsFile.read()?.checked() ?: Prefs()).settled(wallNow())
            // Android brings settings back after a reinstall, but none of the access they need. The guide asks for it again.
            .let { if (knownApps == null) it.atSetup(SetupStep.Welcome) else it },
    )
    val prefs: StateFlow<Prefs> = _prefs.asStateFlow()

    /** Kept between changes to home, which leave the names and their order alone. */
    private var named = namedApps(entries, _prefs.value.renamed)
    private val _catalog = MutableStateFlow(build())
    val catalog: StateFlow<Catalog> = _catalog.asStateFlow()

    /** Packages with something new, while the user has allowed LessPhone to see notifications. */
    val waiting = MutableStateFlow<Set<String>>(emptySet())

    private val heldFile = JsonFile(File(context.noBackupFilesDir, "held.json"), SetSerializer(Int.serializer()), scope, io)

    /**
     * Hashes of the notifications LessPhone holds, to tell them from those the user snoozed. Kept across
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
    val sessions = sessionsFile.read()?.takeIf { it.boot == boot }?.let(::SessionTracker) ?: SessionTracker()

    private val refreshes = Channel<Unit>(Channel.CONFLATED)
    private var listedAt = 0L
    private var listedFor: Any? = null

    init {
        ensureIndexed()
        // Only the very first start can tell, so it is written down at once.
        if (knownApps == null) prefsFile.save(_prefs.value)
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
                override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) = refresh()
            },
            Handler(Looper.getMainLooper()),
        )
        scope.launch {
            for (request in refreshes) {
                val renamedBefore = _prefs.value.renamed
                val snapshot = withContext(Dispatchers.Default) {
                    val source = appSource()
                    // Another phone app may have been chosen since.
                    val exemptNow = findExempt()
                    val fresh = queryApps()
                    val sorted = if (fresh != null && fresh != entries) namedApps(fresh, renamedBefore) else null
                    RefreshResult(source, exemptNow, fresh, sorted)
                }
                foundExempt = snapshot.exempt
                val fresh = snapshot.fresh ?: continue
                listedAt = SystemClock.elapsedRealtime()
                listedFor = snapshot.source
                if (fresh == entries) continue
                entries = fresh
                ensureIndexed()
                appsFile.save(fresh)
                if (snapshot.sorted != null && _prefs.value.renamed == renamedBefore) {
                    named = snapshot.sorted
                    _catalog.value = build()
                } else {
                    rename()
                }
                // Limits from before the site was known.
                for (app in fresh) if (app.site != null) update { it.moved(app.pkg, app.place) }
            }
        }
        refresh()
    }

    private class RefreshResult(
        val source: Any,
        val exempt: Set<String>,
        val fresh: List<AppEntry>?,
        val sorted: List<app.lessphone.core.AppItem>?,
    )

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

    private fun appSource(): Any = runCatching { Triple(launcherApps.hasShortcutHostPermission(), launcherApps.profiles, context.homePackage()) }.getOrDefault(Unit)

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
                saveSessions()
            }
            onLimitsChanged()
        }
    }

    fun changeRules(change: (Rules) -> Rules) = update { it.withRules(wallNow(), change) }

    /** Whether [change] lifts or weakens a limit that is blocking an app right now, when the day-long wait is off. */
    fun loosensActiveBlock(change: (Rules) -> Rules): Boolean {
        catchUp()
        settleUsage()
        val current = _prefs.value
        if (current.slowToLoosen) return false
        val now = wallNow()
        val next = change(current.chosen.current(now)).current(now)
        // Moving the start of the day can begin a new one, or bring yesterday back.
        if (day(next.dayStart) != day() && hasActiveDailyLimit()) return true
        return sessions.loosensActiveBlock(
            SystemClock.elapsedRealtime(),
            limits(current.rules),
            limits(next),
        )
    }

    /** Whether clearing today's usage would lift a daily limit that is blocking an app right now. */
    fun hasActiveDailyLimit(): Boolean {
        catchUp()
        settleUsage()
        val current = _prefs.value
        if (current.slowToLoosen) return false
        val limits = limits()
        return (current.rules.limited - exempt).any { pkg ->
            limits.rules.budget(pkg) != 0 && limits.cap(pkg) != null ||
                (limits.rules.extensions.daily ?: 0) > 0 && limits.extraMinutes(pkg) == 0
        }
    }

    /** Apply pending changes once the waiting period has elapsed. */
    fun catchUp() {
        update { it.settled(wallNow()) }
    }

    // ---- Websites that a browser installed as apps ----

    private var webApp: String? = null

    fun isWebApp(pkg: String): Boolean {
        ensureIndexed()
        return pkg in webAppPkgs
    }

    /** Whether [pkg] is a known launchable app in any profile (personal, work, or twin). */
    fun hasPackage(pkg: String): Boolean {
        ensureIndexed()
        return pkg in knownPkgs
    }

    /** Android shows such an app for a moment before its browser takes over. */
    fun cameToFront(pkg: String) {
        if (isWebApp(pkg)) webApp = pkg
    }

    /** Which one the browser is showing: the last that was opened, or the only one there is. */
    fun webAppInFront(): String? {
        ensureIndexed()
        return webApp?.takeIf(::isWebApp) ?: webAppPkgs.singleOrNull()
    }

    /** What limits know [pkg] by. */
    fun placeOf(pkg: String): String {
        ensureIndexed()
        return placeByPkg[pkg] ?: pkg
    }

    /** The site of a web app, which it says itself. One that is only a part of a site stays an app of its own. */
    private fun siteOf(pkg: String): String? = runCatching {
        val said = context.packageManager.getApplicationInfo(pkg, PackageManager.GET_META_DATA).metaData
        val scope = Uri.parse(said.getString("org.chromium.webapk.shell_apk.scope"))
        if (scope.path.orEmpty().trim('/').isEmpty()) Site.host(scope.host) else null
    }.getOrNull()

    // ---- Limits ----

    fun limits(): Limits = limits(_prefs.value.rules)

    private fun limits(rules: Rules): Limits {
        val now = LocalDateTime.now()
        val currentDay = day(rules.dayStart, now)
        val dayEndsIn = if (rules.weekend == Weekend()) null else {
            val zone = ZoneId.systemDefault()
            val nextStart = currentDay.plusDays(1).atStartOfDay().plusMinutes(rules.dayStart.toLong())
            Duration.between(now.atZone(zone).toInstant(), nextStart.atZone(zone).toInstant()).toMillis().coerceAtLeast(1L)
        }
        return Limits(
            rules.on(currentDay), exempt, now, { usage.of(it).opens }, usage::visiting,
            extended = { usage.of(it).extended },
            // Nobody else would look again when a day without a limit is over.
            dayEndsIn = dayEndsIn,
            overlapMs = usage.today::siteInBrowserMs,
        ) { usage.today.msOf(it) }
    }

    /** Minutes left today before a limit by the day is reached, rounded up. */
    fun leftToday(pkg: String): Int? = limits().left(pkg)?.let { ((it + 59_999) / 60_000).toInt() }

    /** How much of today's time is left before a limit by the day, from 1 down to 0. */
    fun shareLeft(pkg: String): Float? = limits().shareLeft(pkg)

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

    /** What would stand in the way of [pkg] right now. Only for showing: nothing is counted or changed. */
    fun standing(pkg: String): Prompt? = sessions.opening(pkg, SystemClock.elapsedRealtime(), limits())

    /** What to show over the app in front. A break that begins with it has to outlast a restart. */
    fun promptInFront(now: Long): Prompt? {
        val before = sessions.ranOutSnapshot
        return sessions.prompt(now, limits()).also { if (sessions.ranOutSnapshot != before) saveSessions() }
    }

    private fun saveSessions() = sessionsFile.save(sessions.save(boot))

    /** Whether a player of [pkg] may no longer run, not even over other apps. */
    fun isOver(pkg: String): Boolean = sessions.isOver(pkg, SystemClock.elapsedRealtime(), limits())

    fun onFront(pkg: String?, paused: Boolean = false, owner: String? = pkg?.let(::ownerOf)) {
        val counted = pkg?.takeIf { it != context.packageName }
        val (date, sinceStart) = dayClock()
        saveUsage(usage.onFront(counted, SystemClock.elapsedRealtime(), date, paused, sinceStart, owner))
    }

    fun settleUsage() {
        val (date, sinceStart) = dayClock()
        saveUsage(usage.settle(SystemClock.elapsedRealtime(), date, sinceStart))
    }

    /** Counts up to now for a decision, without a write to disk. Whoever asks calls [onFront] right after, which saves it. */
    fun countUsage() {
        val (date, sinceStart) = dayClock()
        if (usage.settle(SystemClock.elapsedRealtime(), date, sinceStart)) dayEnded = true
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

    /** The day that counts right now: until the new one begins it is still yesterday. */
    fun day(start: Int = _prefs.value.dayStart, now: LocalDateTime = LocalDateTime.now()): LocalDate =
        now.minusMinutes(start.toLong()).toLocalDate()

    private fun dayClock(start: Int = _prefs.value.dayStart): Pair<String, Long> {
        val shifted = LocalDateTime.now().minusMinutes(start.toLong())
        return shifted.toLocalDate().toString() to shifted.toLocalTime().toNanoOfDay() / 1_000_000
    }

    private fun wallNow() = System.currentTimeMillis()

    private fun findExempt(): Set<String> = buildSet {
        add(context.packageName)
        addAll(ALWAYS_EXEMPT)
        fun handler(intent: Intent) = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName?.let(::add)
        handler(Intent(Settings.ACTION_SETTINGS))
        // Leaving an app leads there, also when it is not LessPhone.
        context.homePackage()?.let(::add)
        handler(Intent(Intent.ACTION_DIAL))
        handler(Intent("com.android.phone.EmergencyDialer.DIAL"))
        handler(Intent("android.telephony.action.EMERGENCY_ASSISTANCE"))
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
        Log.w("LessPhone", "Could not list apps", e)
        null
    }

    // ---- Shortcuts. Android only shares them with the current home screen app. ----

    private fun shortcuts(user: UserHandle, flags: Int, pkg: String? = null): List<ShortcutInfo>? = try {
        if (!launcherApps.hasShortcutHostPermission()) emptyList()
        else launcherApps.getShortcuts(ShortcutQuery().setQueryFlags(flags).setPackage(pkg), user).orEmpty()
    } catch (e: RuntimeException) {
        // Locked profile, or no longer the home app.
        Log.w("LessPhone", "Could not read shortcuts", e)
        null
    }

    private fun ShortcutInfo.entry(serial: Long, work: Boolean) = AppEntry(
        pkg = `package`, cls = activity?.className.orEmpty(), user = serial,
        label = (shortLabel ?: longLabel)?.toString()?.trim().orEmpty().ifEmpty { id },
        work = work, shortcut = id,
    )

    /** Web pages and the like that other apps placed on the home screen. */
    private fun pinned(profile: UserHandle, serial: Long, work: Boolean): List<AppEntry> =
        shortcuts(profile, ShortcutQuery.FLAG_MATCH_PINNED).orEmpty().filter { it.isEnabled }.map { it.entry(serial, work) }

    /** What an app offers on a long press, such as "New message". */
    fun shortcutsOf(app: AppEntry): List<AppEntry> {
        if (app.shortcut != null) return emptyList()
        val user = userManager.getUserForSerialNumber(app.user) ?: return emptyList()
        val flags = ShortcutQuery.FLAG_MATCH_DYNAMIC or ShortcutQuery.FLAG_MATCH_MANIFEST
        return shortcuts(user, flags, app.pkg).orEmpty().filter { it.isEnabled }
            .sortedWith(compareBy<ShortcutInfo> { it.isDynamic }.thenBy { it.rank })
            .take(4).map { it.entry(app.user, app.work).copy(twin = app.twin) }
    }

    /** Puts a freshly accepted shortcut on home if there is room; it is in the app list either way. Returns true if it is on home. */
    fun pinned(info: ShortcutInfo): Boolean {
        val entry = info.entry(userManager.getSerialNumberForUser(info.userHandle), info.userHandle != Process.myUserHandle())
        val fits = entry.id in _prefs.value.favourites || _prefs.value.favourites.size < Prefs.MAX_FAVOURITES
        if (fits) update { it.withFavourite(entry.id) }
        refresh()
        return fits
    }

    fun unpin(app: AppEntry) {
        val user = userManager.getUserForSerialNumber(app.user) ?: return
        val current = shortcuts(user, ShortcutQuery.FLAG_MATCH_PINNED, app.pkg) ?: return
        val rest = current.map { it.id } - app.shortcut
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

    /** Package of the default web browser, or null if none is set (for example when Android shows a chooser). */
    fun defaultBrowser(): String? = try {
        val web = Intent(Intent.ACTION_VIEW, Uri.fromParts("https", "", null)).addCategory(Intent.CATEGORY_BROWSABLE)
        context.packageManager.resolveActivity(web, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
            ?.takeIf { it != "android" && it != context.packageName }
    } catch (_: RuntimeException) {
        null
    }

    fun startSession(pkg: String, seconds: Int, extra: Boolean = false): Boolean {
        if (extra) settleUsage()
        val limits = limits()
        // Check the allowance again at acceptance, even if an old prompt is still visible.
        val allowed = if (extra) minOf(seconds, limits.extraMinutes(pkg) * 60) else seconds
        if (allowed <= 0) return false
        val duration = allowed * 1_000L
        val closes = if (extra) null else limits.closesIn(pkg)
        sessions.startMs(pkg, SystemClock.elapsedRealtime(), minOf(duration, closes ?: duration), if (extra) limits else null)
        saveSessions()
        if (extra) {
            usage.extended(pkg)
            saveUsage(false)
        }
        onLimitsChanged()
        return true
    }

    // ---- Backup file ----

    fun export(): String = backupJson.encodeToString(PrefsFormat, _prefs.value)

    /** Non-interactive imports cannot approve a change to an active block. */
    fun import(text: String): Boolean {
        val restore = prepareImport(text)?.takeUnless { it.needsWait } ?: return false
        restore.apply()
        return true
    }

    /** Validate the entire file before asking for a wait. Nothing changes until the user accepts. */
    fun prepareImport(text: String): BackupRestore? {
        val read = try {
            val json = backupJson.parseToJsonElement(text) as? JsonObject ?: return null
            // Everything has a default, so any other JSON file would pass for a backup and wipe the setup.
            if (Prefs.serializer().descriptor.elementNames.none { it in json }) return null
            backupJson.decodeFromJsonElement(PrefsFormat, json).checked()
        } catch (_: IllegalArgumentException) {
            return null
        }
        return BackupRestore(loosensActiveBlock { read.chosen }) {
            update { old ->
                val next = old.withRules(wallNow()) { read.chosen }
                val restored = read.with(next.rules).copy(wanted = next.wanted, wantedAt = next.wantedAt)
                if (old.setupStep == null) restored.finishSetup() else restored
            }
        }
    }

    fun spent(pkg: String): Spent? = usage.spent(pkg)

    private fun AppEntry.handle(): UserHandle =
        userManager.getUserForSerialNumber(user) ?: throw IllegalStateException("Profile $user is gone")

    private inline fun attempt(block: () -> Unit): Boolean = try {
        block()
        true
    } catch (e: RuntimeException) {
        // Uninstalled a moment ago, disabled, or a paused work profile: refresh rather than crash.
        Log.w("LessPhone", "Could not open", e)
        refresh()
        false
    }

    companion object {
        private const val STALE_MS = 10 * 60_000L
        private val backupJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true; prettyPrint = true }

        /** System, emergency, safety, and OEM in-call packages that no limit may ever block. */
        internal val ALWAYS_EXEMPT = setOf(
            "android",
            "com.android.systemui",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.emergency",
            "com.android.incallui",
            "com.android.dialer",
            "com.android.cellbroadcastreceiver",
            "com.google.android.dialer",
            "com.google.android.apps.safetyhub",
            "com.google.android.cellbroadcastreceiver",
            "com.samsung.android.incallui",
            "com.samsung.android.dialer",
            "com.samsung.android.emergency",
            "com.samsung.android.cellbroadcastreceiver",
            "com.sec.android.emergencymode.service",
            "com.sec.android.emergencylauncher",
            "com.oplus.incallui",
            "com.oplus.sos",
            "com.coloros.sos",
            "com.oneplus.dialer",
            "com.miui.sos",
            "com.huawei.sos",
        )
    }
}

class BackupRestore(val needsWait: Boolean, val apply: () -> Unit)
