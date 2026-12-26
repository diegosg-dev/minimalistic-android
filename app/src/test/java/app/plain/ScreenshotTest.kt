package app.plain

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import app.plain.core.AppDay
import app.plain.core.AppEntry
import app.plain.core.Day
import app.plain.core.Folder
import app.plain.core.Hours
import app.plain.core.Prefs
import app.plain.core.Prompt
import app.plain.core.Quiet
import app.plain.core.Spent
import app.plain.core.review
import app.plain.ui.HomeInfo
import app.plain.ui.LauncherRoot
import app.plain.ui.PauseScreen
import app.plain.ui.PlainTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class ScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val host = FakeHost(FakeHost.eight)

    private fun start(info: HomeInfo = christmas, fontScale: Float = 1f) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                LauncherRoot(host, 0, info)
            }
        }
        compose.waitForIdle()
    }

    private fun openList() {
        compose.onRoot().performTouchInput { swipe(Offset(width * .7f, height * .7f), Offset(width * .7f, height * .4f), 120) }
        compose.waitForIdle()
    }

    private fun shot(name: String) = compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")

    @Test fun home() {
        host.usageDay.value = Day(java.time.LocalDate.now().toString(), mapOf("p.spotify" to AppDay(ms = 84 * 60_000L)))
        start(); shot("home")
    }
    private fun withFolder() = host.update { p ->
        val folder = Folder("travel", "Travel")
        val apps = FakeHost.ids("Uber", "Google Maps", "Booking", "Waze")
        apps.fold(p.withoutFavourite(FakeHost.ids("Files").single()).withFolder(folder)) { q, app -> q.toggledInFolder(folder.id, app) }
    }
    @Test fun homeWithFolderAndAlarm() { withFolder(); start(christmas.copy(alarm = "7:00")); shot("home-folder") }
    @Test fun folder() { withFolder(); start(); tap("Travel"); shot("folder") }
    @Test fun homeAppsWithFolder() { withFolder(); start(); settings(); tap("Apps on home"); shot("home-apps") }
    @Test fun firstApps() { host.update { Prefs() }; start(); tap("Choose your apps"); tap("Calendar"); tap("Clock"); shot("first-apps") }
    @Test fun firstLevel() {
        host.withYouTube(); host.entries += AppEntry("com.instagram.android", "Main", 0, "Instagram"); host.update { Prefs() }
        start(); tap("Choose your apps"); tap("Calendar"); tap("Done"); shot("first-level")
    }
    private fun browse() {
        start()
        compose.onRoot().performTouchInput { swipe(Offset(width * .85f, height * .5f), Offset(width * .15f, height * .5f), 120) }
        compose.waitForIdle()
    }
    @Test fun list() { browse(); shot("list") }
    @Test fun searching() {
        start(); openList()
        compose.onNodeWithContentDescription("Search apps").performTextInput("ma")
        compose.waitForIdle(); shot("search")
    }
    @Test fun menu() {
        start(); compose.onNodeWithText("Health").performTouchInput { longClick() }
        compose.waitForIdle(); shot("menu")
    }
    private val some = Spent(12 * 60_000L, 162 * 60_000L)
    private val used = AppDay(opens = 4, ms = 12 * 60_000L)
    private fun hold(text: String) { compose.onNodeWithText(text).performTouchInput { longClick() }; compose.waitForIdle() }
    private fun ask(app: String = "Spotify") {
        host.update { it.copy(timed = setOf(entry(app).pkg)) }
        start(); tap(app)
    }

    @Test fun askFirstTime() { ask(); shot("ask") }
    @Test fun askAgain() {
        host.use = used
        host.update { it.copy(lastMinutes = mapOf(entry("Spotify").pkg to 10)) }
        ask(); shot("ask-again")
    }
    @Test fun askOther() { host.use = used; ask(); tap("Other time"); shot("ask-other") }
    @Test fun askWait() {
        host.use = used
        host.update { it.copy(timed = setOf(entry("Spotify").pkg)) }
        start()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Spotify").performClick()
        compose.mainClock.advanceTimeBy(4_500); shot("ask-wait")
    }
    private fun pause(prompt: Prompt, wait: Int = 0, left: Int? = null) {
        compose.setContent { PlainTheme(Prefs()) { PauseScreen(christmas, "Instagram", prompt, wait, used, 10, {}, {}, left) } }
        compose.waitForIdle()
    }
    @Test fun timeUp() { pause(Prompt.TimeUp("ig")); shot("time-up") }
    @Test fun askOutside() { pause(Prompt.Ask("ig")); shot("ask-outside") }
    @Test fun askWithLittleLeft() { pause(Prompt.Ask("ig"), left = 12); shot("ask-limit") }
    @Test fun limitUp() { pause(Prompt.LimitUp("ig")); shot("limit-up") }
    @Test fun menuInList() { start(); openList(); hold("AliExpress"); shot("menu-list") }
    @Test fun menuTimed() {
        host.time = some
        host.update { it.copy(timed = setOf(entry("Spotify").pkg)) }
        start(); hold("Spotify"); shot("menu-timed")
    }
    @Test fun rename() { start(); hold("Health"); tap("Rename"); shot("rename") }
    @Test fun webSearch() {
        start(); openList()
        compose.onNodeWithContentDescription("Search apps").performTextInput("pizza near me")
        compose.waitForIdle(); shot("search-web")
    }
    @Test fun about() { start(); settings(); tap("More settings"); compose.onNodeWithText("About").performScrollTo(); tap("About"); shot("about") }
    private fun settings() {
        compose.onRoot().performTouchInput { longClick(Offset(width * .85f, height * .6f)) }; compose.waitForIdle()
    }
    private fun tap(text: String) { compose.onNodeWithText(text).performClick(); compose.waitForIdle() }

    @Test @Config(qualifiers = "es-rES-w360dp-h780dp-xxhdpi") fun spanish() { start(); settings(); shot("spanish-settings") }
    @Test fun settingsPage() {
        browse()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Apps on home").assertExists()
        shot("settings")
    }
    @Test fun gestures() { start(); settings(); tap("Gestures"); shot("gestures") }
    @Test fun action() { start(); settings(); tap("Gestures"); tap("Swipe up"); shot("action") }
    @Test fun access() { host.access = false; open("Permissions", "Accessibility access"); shot("access") }
    @Test fun slowDown() { host.withYouTube(); open("Distracting apps"); shot("slow-down-off"); tap("Medium"); shot("slow-down"); tap("Custom"); shot("fine-tune") }
    @Test fun sunday() {
        host.history = twoWeeks(); host.sunday = true
        start(christmas.copy(weekday = "Sunday", monthDay = "27 December")); shot("home-sunday")
        compose.onNodeWithText("less than the week before", substring = true).performClick(); compose.waitForIdle(); shot("week")
    }
    @Test fun timeUpWaiting() {
        compose.mainClock.autoAdvance = false
        compose.setContent { PlainTheme(Prefs()) { PauseScreen(christmas, "Instagram", Prompt.TimeUp("ig"), 10, used, 10, {}, {}) } }
        compose.mainClock.advanceTimeBy(5_000); shot("time-up-wait")
    }
    @Test fun permissions() { open("Permissions"); shot("permissions") }
    @Test fun moreSettings() { start(); settings(); tap("More settings"); shot("more-settings") }
    private val minute = 60_000L
    private fun open(target: String, inside: String? = null) {
        start(); settings()
        if (target !in listOf("Distracting apps", "Daily limits", "Blocked hours", "Screen time", "Grouped notifications")) tap("More settings")
        compose.onNodeWithText(target).performScrollTo().performClick(); compose.waitForIdle()
        if (inside != null) tap(inside)
    }

    private fun hours() = host.update { p ->
        p.copy(hours = listOf(
            Hours("a", apps = setOf(entry("Instagram").pkg, entry("Reddit").pkg)),
            Hours("b", Hours.WEEKDAYS, 9 * 60, 17 * 60, setOf(entry("Reddit").pkg)),
        ))
    }
    @Test fun closedHours() { hours(); open("Blocked hours"); shot("closed-hours"); tap("9:00 AM – 5:00 PM"); shot("closed-hours-edit") }
    @Test fun blockNow() {
        start(); hold("Spotify"); tap("Block for…"); shot("block")
        tap("Custom"); shot("block-custom"); tap("Block for 8 h"); hold("Spotify"); tap("Block for…"); shot("block-over")
    }
    @Test fun blockAll() {
        host.withYouTube(); open("Distracting apps"); tap("Medium")
        compose.onNodeWithText("Block all for…").performScrollTo(); tap("Block all for…"); shot("block-all")
        tap("Block for 1 h"); tap("Block all for…"); shot("block-all-over")
    }
    @Test fun blockedNow() {
        hours()
        host.update { p -> p.copy(hours = p.hours.map { if (it.key == "b") it.copy(name = "Work") else it }, blockedUntil = mapOf(entry("Instagram").pkg to host.now + 50 * 60 * minute)) }
        open("Blocked hours"); shot("blocked-now")
    }
    @Test fun websites() {
        host.sites = false
        host.update { it.copy(timed = setOf("web:x.com", entry("Reddit").pkg)) }
        open("Distracting apps"); shot("websites")
        compose.onNodeWithText("Add a website").performScrollTo(); tap("Add a website"); shot("website-add")
    }
    @Test fun websiteCard() {
        host.sites = true; open("Distracting apps")
        compose.onNodeWithText("Add a website").performScrollTo(); tap("Add a website"); tap("x.com"); tap("30 s"); shot("website-card")
        tap("Block for…"); tap("Block for 1 h"); compose.onNodeWithText("Add a website").performScrollTo(); shot("website-blocked")
    }
    @Test fun websitesAccess() { host.sites = false; open("Permissions"); compose.onNodeWithText("Websites in browser tabs").performScrollTo(); tap("Websites in browser tabs"); shot("websites-access") }
    @Test fun closedForDays() { pause(Prompt.Closed("ig", 600, System.currentTimeMillis() + 400L * 24 * 60 * minute)); compose.onNodeWithText("Blocked until", substring = true).assertExists() }
    @Test fun closed() { pause(Prompt.Closed("ig", 7 * 60)); shot("closed") }
    @Test fun blocked() { pause(Prompt.Blocked("ig", 15 * 60)); shot("blocked") }
    @Test fun waited() { pause(Prompt.Ask("ig"), wait = 1); compose.mainClock.advanceTimeBy(2000); shot("wait-over") }
    @Test fun shortVideos() {
        host.withYouTube()
        host.update { it.copy(budgets = mapOf("com.google.android.youtube#short" to 10)) }
        open("Daily limits"); shot("limits-shorts")
        tap("YouTube Shorts"); shot("limit-form-shorts")
    }
    @Test fun shortsAccess() { host.shorts = false; open("Permissions", "Short videos"); shot("shorts-access") }
    @Test fun limits() {
        host.update { it.copy(timed = setOf(entry("Instagram").pkg), budgets = mapOf(entry("Instagram").pkg to 30, entry("YouTube").pkg to 60)) }
        open("Daily limits"); shot("limits")
        tap("Instagram"); shot("limit-form")
    }
    @Test fun today() {
        host.history = review(
            Day("2026-12-25", mapOf("p.instagram" to AppDay(6, 24 * minute, 3), "p.whatsapp" to AppDay(21, 41 * minute), "p.youtube" to AppDay(1, 18 * minute))),
            (12..24).map { Day("2026-12-$it", mapOf("p.whatsapp" to AppDay(9, (60L + it * 7 % 50) * minute, 1))) },
        )
        open("Screen time"); shot("today")
    }
    @Test fun quiet() { host.update { it.copy(quiet = Quiet(on = true)) }; open("Grouped notifications"); shot("quiet") }
    @Test @Config(qualifiers = "w900dp-h600dp-xhdpi") fun wideHome() { start(); shot("wide-home") }
    @Test @Config(qualifiers = "w900dp-h600dp-xhdpi") fun wideAsk() {
        host.update { it.copy(timed = setOf(entry("Spotify").pkg)) }
        start(); compose.onNodeWithText("Spotify").performClick(); compose.waitForIdle(); shot("wide-ask")
    }
    @Test @Config(qualifiers = "w900dp-h600dp-xhdpi") fun wideSettings() { start(); settings(); shot("wide-settings") }

    @Test fun firstRun() {
        host.update { Prefs() }; host.default = false
        start(christmas.copy(battery = 100)); shot("first-run")
    }
    @Test fun midSwipe() {
        start()
        compose.onRoot().performTouchInput { down(Offset(width * .7f, height * .7f)); repeat(10) { moveBy(Offset(0f, -45f)) } }
        compose.waitForIdle(); shot("mid-swipe")
    }
    @Test @Config(qualifiers = "es-rES-w320dp-h568dp-xhdpi") fun smallSpanishLargeFont() {
        host.update { p -> p.copy(favourites = host.entries.take(10).map { it.id }) }; host.default = false
        start(HomeInfo("23:58", "Miércoles, 23 de septiembre", 7), fontScale = 1.5f); shot("small-large-font")
    }
    @Test @Config(qualifiers = "es-rES-w320dp-h568dp-xhdpi") fun smallAsk() {
        host.update { it.copy(timed = setOf(entry("Spotify").pkg)) }
        start(fontScale = 1.3f); compose.onNodeWithText("Spotify").performClick(); compose.waitForIdle(); shot("small-ask")
    }
}
