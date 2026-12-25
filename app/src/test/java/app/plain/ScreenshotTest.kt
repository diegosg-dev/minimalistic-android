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
import app.plain.core.ActiveMode
import app.plain.core.AppDay
import app.plain.core.Day
import app.plain.core.Folder
import app.plain.core.Mode
import app.plain.core.Prefs
import app.plain.core.Prompt
import app.plain.core.Quiet
import app.plain.core.Schedule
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

    @Test fun home() { start(); shot("home") }
    private fun withFolder() = host.update { p ->
        val folder = Folder("travel", "Travel")
        val apps = FakeHost.ids("Uber", "Google Maps", "Booking", "Waze")
        apps.fold(p.withoutFavourite(FakeHost.ids("Files").single()).withFolder(folder)) { q, app -> q.toggledInFolder(folder.id, app) }
    }
    @Test fun homeWithFolderAndAlarm() { withFolder(); start(christmas.copy(alarm = "7:00")); shot("home-folder") }
    @Test fun folder() { withFolder(); start(); tap("Travel"); shot("folder") }
    @Test fun homeAppsWithFolder() { withFolder(); start(); settings(); tap("Apps on home"); shot("home-apps") }
    @Test fun firstApps() { host.update { Prefs() }; start(); tap("Choose your apps"); tap("Calendar"); tap("Clock"); shot("first-apps") }
    @Test fun list() { start(); openList(); shot("list") }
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
    private fun hold(text: String) { compose.onNodeWithText(text).performTouchInput { longClick() }; compose.waitForIdle() }
    private fun ask(app: String = "Spotify") {
        host.update { it.copy(timed = setOf(entry(app).pkg)) }
        start(); tap(app)
    }

    @Test fun askFirstTime() { ask(); shot("ask") }
    @Test fun askAgain() {
        host.time = some
        host.update { it.copy(lastMinutes = mapOf(entry("Spotify").pkg to 10)) }
        ask(); shot("ask-again")
    }
    @Test fun askOther() { host.time = some; ask(); tap("Other"); shot("ask-other") }
    @Test fun askWait() {
        host.time = some
        host.update { it.copy(timed = setOf(entry("Spotify").pkg), pauseSeconds = 15) }
        start()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Spotify").performClick()
        compose.mainClock.advanceTimeBy(4_500); shot("ask-wait")
    }
    private fun pause(prompt: Prompt, wait: Int = 0, left: Int? = null) {
        compose.setContent { PlainTheme(Prefs()) { PauseScreen(christmas, "Instagram", prompt, wait, some, 10, {}, {}, left) } }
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
    @Test fun letters() {
        start(); openList()
        compose.onNodeWithContentDescription("Jump to letter").performTouchInput { down(Offset(width / 2f, height * .73f)) }
        compose.waitForIdle(); shot("letters")
    }
    @Test fun about() { start(); settings(); compose.onNodeWithText("About").performScrollTo(); tap("About"); shot("about") }
    private fun settings() {
        compose.onRoot().performTouchInput { longClick(Offset(width * .85f, height * .6f)) }; compose.waitForIdle()
    }
    private fun tap(text: String) { compose.onNodeWithText(text).performClick(); compose.waitForIdle() }

    @Test @Config(qualifiers = "es-rES-w360dp-h780dp-xxhdpi") fun spanish() { start(); settings(); shot("spanish-settings") }
    @Test fun settingsPage() { start(); settings(); shot("settings") }
    @Test fun gestures() { start(); settings(); tap("Gestures"); shot("gestures") }
    @Test fun action() { start(); settings(); tap("Gestures"); tap("Swipe up"); shot("action") }
    @Test fun access() { host.access = false; open("Permissions", "Accessibility access"); shot("access") }
    @Test fun strictness() { host.update { it.copy(slowToLoosen = true, pauseSeconds = 5) }; open("Strictness"); shot("strictness") }
    @Test fun permissions() { open("Permissions"); shot("permissions") }
    @Test @Config(qualifiers = "es-rES-w320dp-h568dp-xhdpi") fun smallMode() {
        host.update { it.copy(modes = listOf(mode().mode)) }
        open("Modos", "Work"); shot("small-mode")
    }
    private val minute = 60_000L
    private fun mode(until: Long? = null) = ActiveMode(
        Mode("work", "Work", home = FakeHost.ids("Slack", "Calendar", "Notes", "Google Maps"), closed = setOf(entry("Instagram").pkg), schedule = Schedule(Schedule.WEEKDAYS, 540, 1020)), until,
    )
    private fun open(target: String, inside: String? = null) {
        start(); settings()
        compose.onNodeWithText(target).performScrollTo().performClick(); compose.waitForIdle()
        if (inside != null) tap(inside)
    }

    @Test fun homeInAMode() {
        host.update { it.copy(modes = listOf(mode().mode), timed = setOf(entry("Slack").pkg), dots = true) }
        host.running = true; host.waiting.value = setOf(entry("Calendar").pkg)
        host.setMode(mode()); start(); shot("mode-home")
    }
    @Test fun modes() { host.update { it.copy(modes = listOf(mode().mode)) }; open("Modes"); shot("modes") }
    @Test fun modeEdit() { host.update { it.copy(modes = listOf(mode().mode)) }; open("Modes", "Work"); shot("mode-edit") }
    @Test fun closedApp() { compose.mainClock.autoAdvance = false; pause(Prompt.Closed("ig", "Work", null), wait = 15); compose.mainClock.advanceTimeBy(900); shot("closed") }
    @Test fun limits() {
        host.update { it.copy(timed = setOf(entry("Instagram").pkg), budgets = mapOf(entry("Instagram").pkg to 30, entry("YouTube").pkg to 60)) }
        open("Time limits"); shot("limits")
        tap("Instagram"); shot("limit-form")
    }
    @Test fun today() {
        host.history = review(
            Day("2026-12-25", mapOf("p.instagram" to AppDay(6, 24 * minute, 3), "p.whatsapp" to AppDay(21, 41 * minute), "p.youtube" to AppDay(1, 18 * minute))),
            (12..24).map { Day("2026-12-$it", mapOf("p.whatsapp" to AppDay(9, (60L + it * 7 % 50) * minute, 1))) },
        )
        open("Today"); shot("today")
    }
    @Test fun quiet() { host.update { it.copy(quiet = Quiet(on = true)) }; open("Quiet deliveries"); shot("quiet") }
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
