package app.plain

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import app.plain.core.Act
import app.plain.core.Action
import app.plain.core.Align
import app.plain.core.Face
import app.plain.core.Prefs
import app.plain.core.Theme
import app.plain.core.Trigger
import app.plain.ui.LauncherRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ConfigUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val host = FakeHost(FakeHost.eight)
    private val search get() = compose.onNodeWithContentDescription("Search apps")

    private fun start() {
        compose.setContent { LauncherRoot(host, 0, christmas, frozenSnow = 0L) }
        compose.waitForIdle()
    }

    private fun swipe(dx: Float, dy: Float) {
        compose.onRoot().performTouchInput {
            val c = Offset(width * .6f, height * .55f)
            swipe(c, c + Offset(dx * width, dy * height), 120)
        }
        compose.waitForIdle()
    }

    private fun settings() {
        compose.onRoot().performTouchInput { longClick(Offset(width * .85f, height * .6f)) }
        compose.waitForIdle()
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    private fun set(trigger: Trigger, act: Act) = host.update { it.withAction(trigger, Action(act)) }

    @Test fun everyDirectionCanDoAnything() {
        set(Trigger.SwipeUp, Act.QuickSettings)
        set(Trigger.SwipeDown, Act.Apps)
        set(Trigger.SwipeLeft, Act.Camera)
        set(Trigger.SwipeRight, Act.Recents)
        start()
        swipe(0f, -.25f); swipe(-.4f, 0f); swipe(.35f, 0f)
        assertEquals(listOf("quick settings", "camera", "recents"), host.log)
        search.assertIsNotDisplayed()
        swipe(0f, .3f)
        search.assertIsDisplayed()
    }

    @Test fun aListOpenedFromTheLeftClosesTheSameWayBack() {
        set(Trigger.SwipeLeft, Act.None)
        set(Trigger.SwipeRight, Act.Apps)
        start()
        swipe(.35f, 0f)
        search.assertIsDisplayed()
        swipe(-.4f, 0f)
        search.assertIsNotDisplayed()
    }

    @Test fun removingEveryWayToTheListAddsAButton() {
        set(Trigger.SwipeUp, Act.None)
        set(Trigger.SwipeLeft, Act.None)
        start()
        swipe(0f, -.25f)
        search.assertIsNotDisplayed()
        tap("All apps")
        search.assertIsDisplayed()
    }

    @Test fun swipeUpCanBeSetToAnApp() {
        start()
        settings()
        tap("Gestures"); tap("Swipe up"); tap("Open an app")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Gmail"))
        tap("Gmail")
        compose.onNodeWithText("Gmail").assertIsDisplayed()
        assertEquals(Action(Act.App, entry("Gmail").id), host.prefs.value.action(Trigger.SwipeUp))
        repeat(2) { compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle() }
        swipe(0f, -.25f)
        assertEquals(listOf("launch Gmail"), host.log)
    }

    @Test fun lookChangesApplyAtOnce() {
        start()
        settings()
        tap("Look"); tap("Paper"); tap("Lora")
        compose.onNodeWithText("Right").performScrollTo().performClick()
        compose.waitForIdle()
        val p = host.prefs.value
        assertEquals(Triple(Theme.Paper, Face.Lora, Align.Right), Triple(p.theme, p.face, p.align))
        compose.onNodeWithContentDescription("Text size").performScrollTo().performTouchInput { swipe(center, Offset(width - 1f, height / 2f), 200) }
        compose.waitForIdle()
        assertEquals(34, host.prefs.value.textSp)
        compose.onNodeWithText("Reset look").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(FakeHost.eight, host.prefs.value)
    }

    @Test fun firstAppsAreChosenFromTheEmptyHome() {
        host.update { Prefs() }
        start()
        tap("Choose your apps"); tap("AliExpress"); tap("Booking"); tap("AliExpress")
        assertEquals(FakeHost.ids("Booking"), host.prefs.value.favourites)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("3:40").assertIsDisplayed()
        // The closed list holds a second "Booking"; the first is on home.
        compose.onAllNodesWithText("Booking")[0].performClick()
        assertEquals(listOf("launch Booking"), host.log)
    }

    @Test fun waitingTimeIsChosenDirectly() {
        start()
        settings()
        tap("15 s")
        assertEquals(15, host.prefs.value.pauseSeconds)
        assertTrue(host.log.isEmpty())
    }
}
