package app.plain

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import app.plain.core.Prefs
import app.plain.ui.LauncherRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LauncherUiTest {
    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val homePresses = mutableIntStateOf(0)
    private val host = FakeHost(FakeHost.eight)
    private val search get() = compose.onNodeWithContentDescription("Search apps")

    private fun start() {
        compose.setContent { LauncherRoot(host, homePresses.intValue, christmas, frozenSnow = 0L) }
        compose.waitForIdle()
    }

    private fun swipe(from: Offset, to: Offset, ms: Long = 120) {
        compose.onRoot().performTouchInput {
            swipe(Offset(from.x * width, from.y * height), Offset(to.x * width, to.y * height), ms)
        }
        compose.waitForIdle()
    }

    private fun openList() = swipe(Offset(0.7f, 0.7f), Offset(0.7f, 0.4f))
    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    @Test fun swipeUpOpensListReadyToType() {
        start()
        search.assertDoesNotExistOrHidden()
        openList()
        search.assertIsDisplayed().assertIsFocused()
        compose.onNodeWithText("AliExpress").assertIsDisplayed()
        compose.onNodeWithText("3:40").assertIsNotDisplayed()
    }

    @Test fun swipesWorkFromAnywhereEvenOnAnAppName() {
        start()
        swipe(Offset(0.15f, 0.8f), Offset(0.15f, 0.55f), 80)
        search.assertIsDisplayed()
        back()
        compose.waitForIdle()
        compose.onNodeWithText("3:40").assertIsDisplayed()
        swipe(Offset(0.8f, 0.5f), Offset(0.3f, 0.5f), 80)
        search.assertIsDisplayed()
        assertTrue("a swipe must never open an app: ${host.log}", host.log.isEmpty())
    }

    @Test fun smallSlowDragFallsBackHome() {
        start()
        swipe(Offset(0.7f, 0.7f), Offset(0.7f, 0.64f), 900)
        compose.onNodeWithText("3:40").assertIsDisplayed()
        search.assertDoesNotExistOrHidden()
    }

    @Test fun listClosesByPullingDownOrSwipingRightOrHome() {
        start()
        openList()
        swipe(Offset(0.4f, 0.3f), Offset(0.4f, 0.8f), 150)
        compose.onNodeWithText("3:40").assertIsDisplayed()
        openList()
        swipe(Offset(0.2f, 0.4f), Offset(0.8f, 0.4f), 150)
        compose.onNodeWithText("3:40").assertIsDisplayed()
        openList()
        homePresses.intValue++
        compose.waitForIdle()
        compose.onNodeWithText("3:40").assertIsDisplayed()
    }

    @Test fun searchThenGoLaunchesTheFirstMatch() {
        start()
        openList()
        search.performTextInput("map")
        compose.onNodeWithText("Google Maps").assertIsDisplayed()
        search.performImeAction()
        assertEquals(listOf("launch Google Maps"), host.log)
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.onNodeWithText("AliExpress").assertIsDisplayed()
    }

    @Test fun searchWithoutMatchesOffersTheWeb() {
        start()
        openList()
        search.performTextInput("qqq")
        compose.onNodeWithText("Search the web for “qqq”").performClick()
        assertEquals(listOf("web qqq"), host.log)
    }

    @Test fun tappingHomeThings() {
        start()
        compose.onNodeWithText("Spotify").performClick()
        compose.onNodeWithText("3:40").performClick()
        compose.onNodeWithText("Friday, 25th December").performClick()
        compose.onNodeWithContentDescription("Phone").performClick()
        compose.onNodeWithContentDescription("Camera").performClick()
        assertEquals(listOf("launch Spotify", "clock", "calendar", "phone", "camera"), host.log)
    }

    @Test fun doubleTapLocksAndPullDownOpensNotifications() {
        start()
        compose.onRoot().performTouchInput { doubleClick(Offset(width * 0.8f, height * 0.6f)) }
        swipe(Offset(0.8f, 0.4f), Offset(0.8f, 0.7f))
        assertEquals(listOf("lock", "notifications"), host.log)
    }

    @Test fun doubleTapWithoutAccessExplainsWhy() {
        host.access = false
        start()
        compose.onRoot().performTouchInput { doubleClick(Offset(width * 0.8f, height * 0.6f)) }
        compose.onNodeWithText("One permission").assertIsDisplayed()
        back()
        compose.waitForIdle()
        compose.onNodeWithText("3:40").assertIsDisplayed()
    }

    @Test fun holdAndDragReorders() {
        start()
        val row = compose.density.run { 57 * density }
        // The closed list also holds a "Calendar"; the first one is on home.
        compose.onAllNodesWithText("Calendar")[0].performTouchInput {
            down(center)
            advanceEventTime(700)
            repeat(10) { moveBy(Offset(0f, row * 2 / 10)); advanceEventTime(16) }
            up()
        }
        compose.waitForIdle()
        assertEquals(FakeHost.ids("WhatsApp", "Slack", "Calendar"), host.prefs.value.favourites.take(3))
        assertEquals(8, host.prefs.value.favourites.size)
        assertTrue(host.log.isEmpty())
    }

    @Test fun holdWithoutMovingOpensOptions() {
        start()
        compose.onNodeWithText("Health").performTouchInput { longClick() }
        compose.onNodeWithText("Remove from home").performClick()
        compose.waitForIdle()
        assertEquals(7, host.catalog.value.favourites.size)
        assertTrue(host.log.isEmpty())
    }

    @Test fun addToHomeRenameAndHideFromTheList() {
        start()
        openList()
        compose.onNodeWithText("AliExpress").performTouchInput { longClick() }
        compose.onNodeWithText("Add to home").performClick()
        compose.waitForIdle()
        assertEquals("AliExpress", host.catalog.value.favourites.last().name)

        val listRow = { compose.onAllNodesWithText("Amazon Alexa")[0] }
        listRow().performTouchInput { longClick() }
        compose.onNodeWithText("Rename").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction() and androidx.compose.ui.test.hasContentDescription("Rename")).performTextReplacement("Alexa")
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Alexa").performTouchInput { longClick() }
        compose.onNodeWithText("Hide").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Alexa"), host.catalog.value.hidden.map { it.name })
    }

    @Test fun homeStopsAtTen() {
        host.update { p -> p.copy(favourites = host.entries.take(10).map { it.id }) }
        start()
        openList()
        compose.onNodeWithContentDescription("Search apps").performTextInput("zoom")
        compose.onNodeWithText("Zoom").performTouchInput { longClick() }
        compose.onNodeWithText("Home is full").assertIsDisplayed()
    }

    @Test fun timedAppAsksThenOpens() {
        host.update { it.toggledTimed(entry("Spotify").pkg) }
        start()
        compose.onNodeWithText("Spotify").performClick()
        compose.waitForIdle()
        assertTrue(host.log.isEmpty())
        compose.onNodeWithText("Open Spotify").performClick()
        assertEquals(listOf("session p.spotify 10", "launch Spotify"), host.log)
    }

    @Test fun timedAppCanBeDeclinedAndSkipsAskingWhileRunning() {
        host.update { it.toggledTimed(entry("Spotify").pkg) }
        start()
        compose.onNodeWithText("Spotify").performClick()
        compose.onNodeWithText("Not now").performClick()
        compose.waitForIdle()
        assertTrue(host.log.isEmpty())
        host.running = true
        compose.onNodeWithText("Spotify").performClick()
        assertEquals(listOf("launch Spotify"), host.log)
    }

    @Test fun touchesOnThePromptNeverReachHomeUnderneath() {
        host.update { it.toggledTimed(entry("Spotify").pkg) }
        start()
        compose.onNodeWithText("Spotify").performClick()
        compose.waitForIdle()
        compose.onRoot().performTouchInput { click(Offset(width / 2f, 420f)) }
        compose.onRoot().performTouchInput { click(Offset(width / 2f, 525f)) }
        swipe(Offset(0.5f, 0.25f), Offset(0.5f, 0.05f))
        compose.onNodeWithText("How long?").assertIsDisplayed()
        assertTrue("${host.log}", host.log.isEmpty())
    }

    @Test fun pauseHoldsTheAppBack() {
        host.update { it.toggledTimed(entry("Spotify").pkg).copy(pauseSeconds = 5) }
        start()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Spotify").performClick()
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNodeWithText("Open Spotify").assertDoesNotExist()
        compose.onNodeWithText("Wait 4").performClick()
        compose.mainClock.advanceTimeBy(100)
        assertTrue(host.log.isEmpty())
        compose.mainClock.advanceTimeBy(5_000)
        compose.onNodeWithText("Open Spotify").performClick()
        compose.mainClock.advanceTimeBy(100)
        assertEquals(listOf("session p.spotify 10", "launch Spotify"), host.log)
    }

    @Test fun dialSetsTheTimeAndRemembersIt() {
        host.update { it.toggledTimed(entry("Spotify").pkg) }
        start()
        compose.onNodeWithText("Spotify").performClick()
        compose.waitForIdle()
        // A quarter turn is fifteen minutes; dragging back past the top stops at one.
        val dial = compose.onNode(androidx.compose.ui.test.hasContentDescription("How long?"))
        dial.performTouchInput { click(Offset(width - 14.dp.toPx(), height / 2f)) }
        compose.waitForIdle()
        compose.onNodeWithText("Open Spotify").performClick()
        assertEquals("session p.spotify 15", host.log.first())
        assertEquals(15, host.prefs.value.lastMinutes[entry("Spotify").pkg])
        dial.performTouchInput {
            down(Offset(width - 14.dp.toPx(), height / 2f))
            moveTo(Offset(width * 0.62f, 16.dp.toPx())); moveTo(Offset(width * 0.4f, 16.dp.toPx())); up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Open Spotify").performClick()
        assertEquals("session p.spotify 1", host.log[2])
    }

    @Test fun letterIndexJumps() {
        start()
        openList()
        compose.onNodeWithContentDescription("Jump to letter").performTouchInput { click(Offset(width / 2f, height - 2f)) }
        compose.waitForIdle()
        compose.onNodeWithText("Zoom").assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistOrHidden() = assertIsNotDisplayed()
}
