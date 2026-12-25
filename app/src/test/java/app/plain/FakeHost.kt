package app.plain

import app.plain.core.AppEntry
import app.plain.core.Catalog
import app.plain.core.Prefs
import app.plain.core.buildCatalog
import app.plain.ui.HomeInfo
import app.plain.ui.LauncherHost
import kotlinx.coroutines.flow.MutableStateFlow

val christmas = HomeInfo("3:40", "Friday, 25th December", 58, december = true)

private val names = listOf(
    "AliExpress", "Amazon Alexa", "Amazon Shopping", "Authenticator", "Booking", "Calculator", "Calendar", "Chrome",
    "Clock", "Contacts", "Drive", "Files", "Gallery", "Gmail", "Google Maps", "Health", "Instagram", "Keep", "Messages",
    "Notes", "Outlook", "Photos", "Reddit", "Slack", "Spotify", "Telegram", "Uber", "Waze", "WhatsApp", "YouTube", "Zoom",
)

class FakeHost(initial: Prefs = Prefs()) : LauncherHost {
    val entries = names.map { entry(it) }
    override val prefs = MutableStateFlow(initial)
    override val catalog = MutableStateFlow<Catalog>(buildCatalog(entries, initial))
    val log = mutableListOf<String>()
    var running = false
    var access = true
    var default = true

    override fun update(transform: (Prefs) -> Prefs) {
        prefs.value = transform(prefs.value)
        catalog.value = buildCatalog(entries, prefs.value)
    }

    override fun launch(app: AppEntry) { log += "launch ${app.label}" }
    override fun startSession(pkg: String, minutes: Int) { log += "session $pkg $minutes" }
    override fun sessionRunning(pkg: String) = running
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
    override fun lockScreen(): Boolean { log += "lock"; return access }
    override fun isDefaultHome() = default
    override fun requestDefaultHome() { log += "role" }
    override fun openHomeSettings() { log += "home settings" }
    override fun isAccessEnabled() = access
    override fun openAccessSettings() { log += "access settings" }
    override fun showOwnInfo() { log += "own info" }

    companion object {
        fun ids(vararg labels: String) = labels.map { entry(it).id }
        val eight = Prefs(favourites = ids("Calendar", "WhatsApp", "Slack", "Uber", "Spotify", "Health", "Files", "Telegram"))
    }
}
