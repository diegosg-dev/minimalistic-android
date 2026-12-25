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
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import app.plain.core.Act
import app.plain.core.Action
import app.plain.core.Align
import app.plain.core.ClockStyle
import app.plain.core.Face
import app.plain.core.Place
import app.plain.core.Prefs
import app.plain.core.Snow
import app.plain.core.Theme
import app.plain.core.Trigger
import app.plain.core.Weight
import app.plain.ui.AskTime
import app.plain.ui.HomeInfo
import app.plain.ui.LauncherRoot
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
                LauncherRoot(host, 0, info, frozenSnow = 9_000_000_000L)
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
    @Test fun ask() {
        host.update { it.toggledTimed(entry("Spotify").pkg) }
        start(); compose.onNodeWithText("Spotify").performClick(); compose.waitForIdle(); shot("ask")
    }
    @Test fun timeUp() {
        compose.setContent { PlainTheme(Prefs()) { AskTime("Instagram", true, 0, null, {}, {}) } }
        compose.waitForIdle(); shot("time-up")
    }
    private fun settings() {
        compose.onRoot().performTouchInput { longClick(Offset(width * .85f, height * .6f)) }; compose.waitForIdle()
    }
    private fun tap(text: String) { compose.onNodeWithText(text).performClick(); compose.waitForIdle() }

    @Test fun settingsPage() { start(); settings(); shot("settings") }
    @Test fun look() { start(); settings(); tap("Look"); shot("look") }
    @Test fun gestures() { start(); settings(); tap("Gestures"); shot("gestures") }
    @Test fun action() { start(); settings(); tap("Gestures"); tap("Swipe up"); shot("action") }
    @Test fun access() { host.access = false; start(); settings(); tap("Accessibility access"); shot("access") }
    @Test fun firstRun() {
        host.update { Prefs() }; host.default = false
        start(christmas.copy(december = false, battery = 100)); shot("first-run")
    }
    @Test fun paper() {
        host.update { it.copy(theme = Theme.Paper, face = Face.Lora, clock = ClockStyle.Large, place = Place.Bottom, textSp = 26) }
        start(); shot("style-paper")
    }
    @Test fun graphite() {
        host.update {
            it.copy(theme = Theme.Graphite, face = Face.Mono, clock = ClockStyle.Small, align = Align.Right, lowercase = true, textSp = 19, spacing = 46, snow = Snow.Off)
                .withAction(Trigger.LeftCorner, Action(Act.App, entry("Notes").id))
        }
        start(); shot("style-graphite")
    }
    @Test fun centred() {
        host.update { it.copy(face = Face.Jost, weight = Weight.Light, align = Align.Center, textSp = 25, snow = Snow.Off) }
        start(); shot("style-centred")
    }
    @Test fun midSwipe() {
        start()
        compose.onRoot().performTouchInput { down(Offset(width * .7f, height * .7f)); repeat(10) { moveBy(Offset(0f, -45f)) } }
        compose.waitForIdle(); shot("mid-swipe")
    }
    @Test @Config(qualifiers = "es-rES-w320dp-h568dp-xhdpi") fun smallSpanishLargeFont() {
        host.update { p -> p.copy(favourites = host.entries.take(10).map { it.id }) }; host.default = false
        start(HomeInfo("23:58", "Miércoles, 23 de septiembre", 7, false), fontScale = 1.5f); shot("small-large-font")
    }
    @Test @Config(qualifiers = "es-rES-w320dp-h568dp-xhdpi") fun smallAsk() {
        host.update { it.toggledTimed(entry("Spotify").pkg) }
        start(fontScale = 1.3f); compose.onNodeWithText("Spotify").performClick(); compose.waitForIdle(); shot("small-ask")
    }
}
