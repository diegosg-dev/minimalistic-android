package app.plain

import app.plain.core.AppDay
import app.plain.core.AppEntry
import app.plain.core.Catalog
import app.plain.core.Day
import app.plain.core.Limits
import app.plain.core.Prefs
import app.plain.core.Prompt
import app.plain.core.Review
import app.plain.core.Rules
import app.plain.core.SessionTracker
import app.plain.core.Spent
import app.plain.core.buildCatalog
import app.plain.service.Held
import app.plain.ui.HomeInfo
import app.plain.ui.LauncherHost
import app.plain.ui.SystemPage
import kotlinx.coroutines.flow.MutableStateFlow

val christmas = HomeInfo("3:40", "Friday, 25th December", 58, monthDay = "25 December")

private val names = listOf(
    "AliExpress", "Amazon Alexa", "Amazon Shopping", "Authenticator", "Booking", "Calculator", "Calendar", "Chrome",
    "Clock", "Contacts", "Drive", "Files", "Gallery", "Gmail", "Google Maps", "Health", "Instagram", "Keep", "Messages",
    "Notes", "Outlook", "Photos", "Reddit", "Slack", "Spotify", "Telegram", "Uber", "Waze", "WhatsApp", "YouTube", "Zoom",
)

class FakeHost(initial: Prefs = Prefs()) : LauncherHost {
    var entries = names.map { entry(it) }
    override val prefs = MutableStateFlow(initial)
    override val catalog = MutableStateFlow<Catalog>(buildCatalog(entries, initial))
    override val usageDay = MutableStateFlow(Day())
    override val waiting = MutableStateFlow<Set<String>>(emptySet())
    override val exempt = setOf(entry("Contacts").pkg)
    val log = mutableListOf<String>()
    var use = AppDay()
    var quiet = true
    var heldItems = emptyList<Held>()
    var offered = emptyList<AppEntry>()
    var now = 1_766_700_000_000L
    var history = Review(listOf(Day("2026-12-25")), emptyList(), AppDay(), null)
    var running = false
    var time: Spent? = null
    var access = true
    var default = true
    var shorts = true
    var sites = true

    override fun update(transform: (Prefs) -> Prefs) {
        prefs.value = transform(prefs.value)
        rebuild()
    }

    /** The real package, which is what short videos are recognised by. */
    fun withYouTube() {
        entries = entries.filter { it.label != "YouTube" } + AppEntry("com.google.android.youtube", "Main", 0, "YouTube")
        rebuild()
    }

    private fun rebuild() {
        catalog.value = buildCatalog(entries, prefs.value)
    }

    override fun changeRules(change: (Rules) -> Rules) = update { it.withRules(now, change) }
    override fun promptBefore(pkg: String): Prompt? =
        SessionTracker(if (running) mapOf(pkg to 1_000L) else emptyMap()).opening(pkg, 0, Limits(prefs.value.rules, exempt) { use.ms })
    override fun useToday(pkg: String) = use
    override fun spent(pkg: String) = time
    override fun sessionLeft(pkg: String) = if (running && pkg in prefs.value.timed) 6 * 60_000L else null
    override fun declined(pkg: String) { log += "declined $pkg" }
    override fun review() = history
    var sunday = false
    override fun sundayLook() = if (sunday) history.week else null
    override fun clearUsage() { log += "clear" }
    override fun shortcuts(app: AppEntry) = offered
    override fun unpin(app: AppEntry) { log += "unpin ${app.label}" }
    override fun toggleTorch() { log += "torch" }
    override fun openSystem(page: SystemPage) { log += "system $page" }
    override fun openBatterySettings() { log += "battery" }
    override fun isQuietAllowed() = quiet
    override fun openPip() { log += "pip" }
    override fun openQuietAccess() { log += "quiet access" }
    override fun held() = heldItems
    override fun openHeld(item: Held) { log += "held ${item.title}" }
    override fun dotsChanged() { log += "dots" }
    override fun isProtected() = false
    override fun saveBackup(done: (Boolean) -> Unit) = done(true)
    override fun restoreBackup(done: (Boolean) -> Unit) = done(false)
    override fun report() = "Plain test"
    override fun shareReport() { log += "share" }

    override fun launch(app: AppEntry) { log += "launch ${app.label}" }
    override fun startSession(pkg: String, seconds: Int, extra: Boolean) { log += if (extra) "extra $pkg $seconds" else "session $pkg $seconds" }
    override fun showInfo(app: AppEntry) { log += "info ${app.label}" }
    override fun uninstall(app: AppEntry) { log += "uninstall ${app.label}" }
    override fun openClock() { log += "clock" }
    override fun openCalendar() { log += "calendar" }
    override fun openPhone() { log += "phone" }
    override fun openCamera() { log += "camera" }
    override fun openNotifications() { log += "notifications" }
    override fun openQuickSettings() { log += "quick settings" }
    override fun showRecents(): Boolean { log += "recents"; return access }
    override fun searchWeb(query: String) { log += "web $query" }
    override fun openGoogle() { log += "google" }
    var searches = true
    override fun searchIn(browser: AppEntry): Boolean { if (searches) log += "search in ${browser.label}"; return searches }
    override fun browsers() = setOf(entry("Chrome").pkg)
    override fun lockScreen(): Boolean { log += "lock"; return access }
    override fun isDefaultHome() = default
    override fun requestDefaultHome() { log += "role" }
    override fun openHomeSettings() { log += "home settings" }
    override fun isAccessEnabled() = access
    override fun isShortsEnabled() = shorts
    override fun isSitesEnabled() = sites
    override fun now() = now
    override fun openAccessSettings() { log += "access settings" }
    override fun showOwnInfo() { log += "own info" }

    companion object {
        fun ids(vararg labels: String) = labels.map { entry(it).id }
        val eight = Prefs(favourites = ids("Calendar", "WhatsApp", "Slack", "Uber", "Spotify", "Health", "Files", "Telegram"))
    }
}

/** Two full weeks that end the day before 27 December 2026, a Sunday. */
fun twoWeeks() = app.plain.core.review(
    Day("2026-12-27", mapOf("p.whatsapp" to AppDay(3, 10 * 60_000L))),
    (12..26).map { d ->
        val late = d >= 20
        Day("2026-12-$d", mapOf(
            "p.instagram" to AppDay(6, (if (late) 22L else 41L + d % 4) * 60_000, declined = if (late) 2 else 0),
            "p.whatsapp" to AppDay(9, (38L + d * 7 % 23) * 60_000), "p.youtube" to AppDay(2, (if (late) 20L + d % 5 * 6 else 34L) * 60_000),
        ))
    },
)
