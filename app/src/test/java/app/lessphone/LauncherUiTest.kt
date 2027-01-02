package app.lessphone

import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotFocused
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
import androidx.lifecycle.Lifecycle
import app.lessphone.core.Extensions
import app.lessphone.core.AppDay
import app.lessphone.core.Day
import app.lessphone.core.review
import app.lessphone.ui.LauncherRoot
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class LauncherUiTest {
    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val homePresses = mutableIntStateOf(0)
    private val host = FakeHost(FakeHost.eight)
    private val search get() = compose.onNodeWithContentDescription("Search apps")

    private fun start() {
        compose.setContent { LauncherRoot(host, homePresses.intValue, christmas) }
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
        compose.onAllNodesWithText("Calendar")[0].performTouchInput {
            swipe(center, center - Offset(0f, height * 3f), 100)
        }
        compose.waitForIdle()
        search.assertIsDisplayed()
        back()
        compose.waitForIdle()
        compose.onNodeWithText("3:40").assertIsDisplayed()
        swipe(Offset(0.8f, 0.5f), Offset(0.3f, 0.5f), 80)
        search.assertIsDisplayed()
        assertTrue("a swipe must never open an app: ${host.log}", host.log.isEmpty())
    }

    @Test fun flickWithASinglePointInBetweenStillOpens() {
        start()
        compose.onRoot().performTouchInput {
            down(Offset(0.7f * width, 0.7f * height))
            advanceEventTime(50)
            moveTo(Offset(0.7f * width, 0.55f * height), 0)
            advanceEventTime(10)
            up()
        }
        compose.waitForIdle()
        search.assertIsDisplayed()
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

    @Test fun theSearchBarCanBePulledDownToGoHome() {
        start(); openList()
        val bar = search.fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput { swipe(bar, bar + Offset(0f, height * .45f), 150) }
        compose.waitForIdle()
        search.assertDoesNotExistOrHidden()
        compose.onNodeWithText("3:40").assertIsDisplayed()
    }

    @Test fun scrollingBackUpThroughTheListStaysInTheList() {
        start(); openList()
        swipe(Offset(.5f, .5f), Offset(.5f, .25f), 1500)
        compose.onNodeWithText("AliExpress").assertIsNotDisplayed()
        // One long pull reaches the top with way to spare, and stops there.
        compose.onRoot().performTouchInput {
            down(Offset(width * .5f, height * .15f)); repeat(20) { moveBy(Offset(0f, height * .04f)) }; up()
        }
        compose.waitForIdle()
        search.assertIsDisplayed()
        compose.onNodeWithText("AliExpress").assertIsDisplayed()
        // The next one starts at the top, so it goes home.
        swipe(Offset(.5f, .3f), Offset(.5f, .8f))
        search.assertDoesNotExistOrHidden()
    }

    @Test fun drawerSettingsReturnsToSearchAndScrollPosition() {
        start()
        swipe(Offset(.8f, .52f), Offset(.15f, .52f))
        swipe(Offset(.5f, .85f), Offset(.5f, .25f))
        compose.onNodeWithText("AliExpress").assertIsNotDisplayed()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Gestures").assertIsDisplayed()
        back()
        compose.waitForIdle()
        compose.onNodeWithText("AliExpress").assertIsNotDisplayed()
        search.performTextInput("zoom")
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Gestures").assertIsDisplayed()
        back()
        compose.waitForIdle()
        compose.onNodeWithText("Zoom").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.onNodeWithText("AliExpress").assertIsDisplayed()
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

    @Test fun clockAndStatusAreasRespondAcrossTheirBounds() {
        start()
        compose.onNodeWithText("3:40").performTouchInput {
            click(Offset(centerX, height * .25f))
            click(Offset(centerX, height * .75f))
        }
        compose.onNodeWithText("Friday, 25th December").performTouchInput { click(Offset(width - 2f, centerY)) }
        compose.onNodeWithContentDescription("Battery 58 percent").performTouchInput {
            click(Offset(width * .2f, centerY))
            click(Offset(width * .85f, centerY))
        }
        assertEquals(listOf("clock", "clock", "calendar", "system Battery", "system Battery"), host.log)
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

    private val noShorts = "Shorts and Reels aren’t limited. Tap to fix"
    private val noSites = "Websites in tabs aren’t limited. Tap to fix"

    @Test fun homeSaysWhenLimitsForShortVideosOrWebsitesCannotWork() {
        host.withYouTube()
        host.shorts = false; host.sites = false
        host.update { it.copy(budgets = mapOf("com.google.android.youtube#short" to 10, "web:x.com" to 10)) }
        start()
        compose.onNodeWithText(noSites).assertDoesNotExist()
        compose.onNodeWithText(noShorts).assertIsDisplayed().performClick()
        compose.onNodeWithText("LessPhone can treat", substring = true).assertIsDisplayed()
        host.shorts = true
        resume()
        compose.onNodeWithText(noShorts).assertDoesNotExist()
        compose.onNodeWithText(noSites).assertIsDisplayed().performClick()
        compose.onNodeWithText("Websites in browser tabs").assertIsDisplayed()
        host.sites = true
        resume()
        compose.onNodeWithText(noSites).assertDoesNotExist()
    }

    @Test fun homeIsQuietAboutAccessNoLimitNeeds() {
        host.withYouTube()
        host.shorts = false; host.sites = false
        host.update { it.copy(timed = setOf("com.google.android.youtube")) }
        start()
        compose.onNodeWithText("Tap to fix", substring = true).assertDoesNotExist()
    }

    @Test fun theMainAccessIsAskedForFirst() {
        host.access = false; host.sites = false
        host.update { it.copy(timed = setOf("web:x.com")) }
        start()
        compose.onNodeWithText("Limits aren’t working. Tap to fix").assertIsDisplayed()
        compose.onNodeWithText(noSites).assertDoesNotExist()
    }

    @Test fun brokenLimitWarningsTakePriorityOverNotDefaultHome() {
        host.withYouTube()
        host.default = false; host.access = false; host.shorts = false; host.sites = false
        host.update { it.copy(budgets = mapOf("com.google.android.youtube#short" to 10, "web:x.com" to 10)) }
        start()
        compose.onNodeWithText("Limits aren’t working. Tap to fix").assertIsDisplayed()
        compose.onNodeWithText("Make this your home screen").assertDoesNotExist()
        host.access = true
        resume()
        compose.onNodeWithText(noShorts).assertIsDisplayed()
        compose.onNodeWithText("Make this your home screen").assertDoesNotExist()
        host.shorts = true
        resume()
        compose.onNodeWithText(noSites).assertIsDisplayed()
        compose.onNodeWithText("Make this your home screen").assertDoesNotExist()
        host.sites = true
        resume()
        compose.onNodeWithText("Make this your home screen").assertIsDisplayed()
    }

    @Test fun holdSingleFavouriteOpensOptionsImmediately() {
        host.update { it.copy(favourites = FakeHost.ids("Health")) }
        start()
        compose.onAllNodesWithText("Health")[0].performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Remove from home").assertIsDisplayed()
        assertTrue(host.log.isEmpty())
    }

    private fun resume() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    @Test fun dockTracksTodayAndOpensBreakdown() {
        val today = LocalDate.now()
        val apps = mapOf("p.spotify" to AppDay(ms = 80 * 60_000L), "p.slack" to AppDay(ms = 4 * 60_000L))
        host.usageDay.value = Day(today.minusDays(1).toString(), apps)
        start()
        compose.onNodeWithText("0 min").assertIsDisplayed()
        val day = Day(today.toString(), apps)
        host.history = review(day, emptyList())
        host.usageDay.value = day
        compose.waitForIdle()
        compose.onNodeWithText("1 h 24 min").performClick()
        compose.onNodeWithText("Screen time").assertIsDisplayed()
        compose.onNodeWithText("1 h 20 min").assertIsDisplayed()
    }

    @Test fun dockExplainsWhenUsageIsOff() {
        host.access = false
        start()
        compose.onNodeWithText("Screen time").performClick()
        compose.onNodeWithText("Screen time is off").assertIsDisplayed()
    }

    @Test fun favouritesShareOneColumnInSavedOrder() {
        start()
        val rows = listOf("Calendar", "WhatsApp", "Slack", "Uber", "Spotify", "Health", "Files", "Telegram").map {
            compose.onAllNodesWithText(it)[0].assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        rows.zipWithNext().forEach { (first, second) ->
            assertEquals(first.left, second.left)
            assertTrue(first.bottom <= second.top)
        }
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

    @Test fun holdAndDragOutwardOnEdgeItemDoesNotOpenOptions() {
        start()
        val row = compose.density.run { 57 * density }
        val before = host.prefs.value.favourites
        // Drag first favourite ("Calendar") upward past the top edge.
        compose.onAllNodesWithText("Calendar")[0].performTouchInput {
            down(center)
            advanceEventTime(700)
            repeat(6) { moveBy(Offset(0f, -row / 6)); advanceEventTime(16) }
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Remove from home").assertDoesNotExist()
        assertEquals(before, host.prefs.value.favourites)

        // Drag last favourite ("Telegram") downward past the bottom edge.
        compose.onAllNodesWithText("Telegram")[0].performTouchInput {
            down(center)
            advanceEventTime(700)
            repeat(6) { moveBy(Offset(0f, row / 6)); advanceEventTime(16) }
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Remove from home").assertDoesNotExist()
        assertEquals(before, host.prefs.value.favourites)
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

    /** Android 8 hands a cleared focus straight back to the first field that takes it, keyboard included. */
    @Config(sdk = [26, 36])
    @Test fun keyboardLeavesWithTheList() {
        start()
        openList()
        search.assertIsFocused()
        assertTrue(keyboardUp)
        compose.onNodeWithText("AliExpress").performTouchInput { longClick() }
        compose.waitForIdle()
        assertFalse(keyboardUp)
        back()
        compose.waitForIdle()
        search.assertIsDisplayed().assertIsNotFocused()
        assertFalse(keyboardUp)

        search.performClick()
        compose.waitForIdle()
        assertTrue(keyboardUp)
        compose.runOnUiThread { homePresses.intValue++ }
        compose.waitForIdle()
        search.assertDoesNotExistOrHidden()
        assertFalse(keyboardUp)
    }

    private val keyboardUp
        get() = shadowOf(compose.activity.getSystemService(InputMethodManager::class.java)).isSoftInputVisible

    @Test fun homeStopsAtTen() {
        host.update { p -> p.copy(favourites = host.entries.take(10).map { it.id }) }
        start()
        openList()
        compose.onNodeWithContentDescription("Search apps").performTextInput("zoom")
        compose.onNodeWithText("Zoom").performTouchInput { longClick() }
        compose.onNodeWithText("Home is full").assertIsDisplayed()
    }

    private fun openFor(n: Int) = compose.onNodeWithText("Open for $n minutes")

    @Test fun timedAppAsksThenOpensWithOneTap() {
        host.update { it.copy(timed = setOf(entry("Spotify").pkg)) }
        start()
        compose.onNodeWithText("Spotify").performClick()
        compose.waitForIdle()
        assertTrue(host.log.isEmpty())
        openFor(10).performClick()
        assertEquals(listOf("session p.spotify 600", "launch Spotify"), host.log)
        assertEquals(10, host.prefs.value.lastMinutes[entry("Spotify").pkg])
    }

    @Test fun promptShowsTimeSpentOnlyWhenThereIsSome() {
        host.update { it.copy(timed = setOf(entry("Spotify").pkg)) }
        start()
        compose.onNodeWithText("Spotify").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("today", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Not now").performClick()
        compose.waitForIdle()
        host.use = AppDay(opens = 3, ms = 8 * 60_000L)
        compose.onNodeWithText("Spotify").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Opened 3 times today · 8 min").assertIsDisplayed()
    }

    @Test fun timeLimitIsASwitchInTheMenu() {
        start()
        compose.onNodeWithText("Health").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Pause before opening").performClick()
        compose.waitForIdle()
        assertEquals(setOf(entry("Health").pkg), host.prefs.value.timed)
        compose.onNodeWithText("Rename").assertIsDisplayed()
        compose.onNodeWithText("Pause before opening").performClick()
        compose.waitForIdle()
        assertTrue(host.prefs.value.timed.isEmpty())
    }

    @Test fun savingAnEmptyNameBringsTheOriginalBack() {
        host.update { it.renamed(entry("Health").id, "Body", "Health") }
        start()
        compose.onAllNodesWithText("Body")[0].performTouchInput { longClick() }
        compose.onNodeWithText("Rename").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()
        assertTrue(host.prefs.value.renamed.isEmpty())
    }

    @Test fun timedAppCanBeDeclinedAndSkipsAskingWhileRunning() {
        host.update { it.copy(timed = setOf(entry("Spotify").pkg)) }
        start()
        compose.onNodeWithText("Spotify").performClick()
        compose.onNodeWithText("Not now").performClick()
        compose.waitForIdle()
        assertEquals(listOf("declined p.spotify"), host.log)
        host.running = true
        compose.onNodeWithText("Spotify").performClick()
        assertEquals("launch Spotify", host.log.last())
    }

    @Test fun touchesOnThePromptNeverReachHomeUnderneath() {
        host.update { it.copy(timed = setOf(entry("Spotify").pkg)) }
        start()
        compose.onNodeWithText("Spotify").performClick()
        compose.waitForIdle()
        // Outside the card is the same as "Not now", and nothing below it reacts.
        compose.onRoot().performTouchInput { click(Offset(width / 2f, 420f)) }
        compose.waitForIdle()
        compose.onNodeWithText("Not now").assertDoesNotExist()
        assertEquals(listOf("declined p.spotify"), host.log)
        // The card itself never lets a tap or a swipe through.
        compose.onNodeWithText("Spotify").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Not now").performTouchInput { click(Offset(width / 2f, -height * .1f)) }
        compose.waitForIdle()
        compose.onNodeWithText("Not now").assertIsDisplayed()
        assertEquals(listOf("declined p.spotify"), host.log)
    }

    @Test fun theWaitHoldsTheAppBackEveryTime() {
        host.update { it.copy(timed = setOf(entry("Spotify").pkg)) }
        start()
        compose.mainClock.autoAdvance = false
        repeat(2) {
            compose.onAllNodesWithText("Spotify")[0].performClick()
            compose.mainClock.advanceTimeBy(6_500)
            openFor(10).assertDoesNotExist()
            compose.onNodeWithContentDescription("Wait 4").assertExists()
            if (it == 0) compose.onNodeWithText("Not now").performClick()
            // Asked again: the wait starts over.
            compose.mainClock.advanceTimeBy(400)
        }
        compose.mainClock.advanceTimeBy(5_000)
        assertEquals(listOf("declined p.spotify"), host.log)
        openFor(10).performClick()
        compose.mainClock.advanceTimeBy(100)
        assertEquals(listOf("session p.spotify 600", "launch Spotify"), host.log.drop(1))
    }

    @Test fun dialSetsTheTimeAndRemembersIt() {
        host.update { it.copy(timed = setOf(entry("Spotify").pkg)) }
        start()
        compose.onNodeWithText("Spotify").performClick()
        compose.waitForIdle()
        // A quarter turn is fifteen minutes; dragging back past the top stops at one.
        compose.onNodeWithText("Other time").performClick()
        compose.waitForIdle()
        val dial = compose.onNode(androidx.compose.ui.test.hasContentDescription("How long?"))
        dial.performTouchInput { click(Offset(width - 14.dp.toPx(), height / 2f)) }
        compose.waitForIdle()
        compose.onNodeWithText("Open for 15 minutes").performClick()
        compose.waitForIdle()
        assertEquals("session p.spotify 900", host.log.first())
        assertEquals(15, host.prefs.value.lastMinutes[entry("Spotify").pkg])
        // Re-open Spotify to verify the remembered time and dial wraparound stop at 1 minute.
        compose.onNodeWithText("Spotify").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Other time").performClick()
        compose.waitForIdle()
        dial.performTouchInput {
            down(Offset(width - 14.dp.toPx(), height / 2f))
            moveTo(Offset(width * 0.62f, 16.dp.toPx())); moveTo(Offset(width * 0.4f, 16.dp.toPx())); up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Open for 1 minute").performClick()
        assertEquals("session p.spotify 60", host.log[2])
    }

    @Test fun swipeLeftBringsTheKeyboardToo() {
        start()
        swipe(Offset(.8f, .52f), Offset(.15f, .52f))
        search.assertIsFocused()
        assertTrue(keyboardUp)
    }

    @Test fun swipeLeftShowsOneContinuousListWithoutKeyboard() {
        host.update { it.copy(listKeyboard = false) }
        start()
        swipe(Offset(.8f, .52f), Offset(.15f, .52f))
        search.assertIsDisplayed().assertIsNotFocused()
        assertFalse(keyboardUp)
        compose.onNodeWithText("A–Z").assertDoesNotExist()
        compose.onNodeWithText("Screen time").assertDoesNotExist()
        val rows = listOf("Authenticator", "Booking", "Calculator").map {
            compose.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        rows.zipWithNext().forEach { (first, second) ->
            assertEquals(first.left, second.left)
            assertEquals(first.bottom, second.top)
        }
        compose.onNodeWithText("Booking").performClick()
        assertEquals(listOf("launch Booking"), host.log)
    }

    /** How often [name] is built while [block] runs. */
    @OptIn(InternalComposeTracingApi::class)
    private fun builds(name: String, block: () -> Unit): Int {
        var count = 0
        var on = true
        Composer.setTracer(object : CompositionTracer {
            override fun isTraceInProgress() = on
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) { if (info.startsWith("app.lessphone.ui.$name ")) count++ }
            override fun traceEventEnd() = Unit
        })
        try { block() } finally { on = false }
        return count
    }

    /** The blur moves for a quarter of a second. Building home again for each of its frames made the card stutter. */
    @Test fun aQuestionDoesNotBuildHomeAgainForEveryFrame() {
        host.update { it.copy(timed = setOf("p.spotify")) }
        start()
        val builds = builds("HomePane") {
            compose.onNodeWithText("Spotify").performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithText("Not now").assertIsDisplayed()
        assertTrue("built $builds times", builds in 1..4)
    }

    @Test fun theListLeavesAsItIsAndComesBackEmpty() {
        start()
        openList()
        search.performTextInput("cal")
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        back()
        compose.mainClock.advanceTimeBy(48)
        compose.onNodeWithText("Booking").assertDoesNotExist()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        openList()
        compose.onNodeWithText("AliExpress").assertIsDisplayed()
        compose.onNodeWithText("Booking").assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistOrHidden() = assertIsNotDisplayed()

    @Test fun anOfferIsRecheckedWhenBlockedHoursBeginDuringTheWait() {
        val pkg = entry("Spotify").pkg
        host.update { it.copy(timed = setOf(pkg), hours = listOf(app.lessphone.core.Hours("night", apps = setOf(pkg)))) }
        host.at = java.time.LocalDateTime.parse("2026-12-25T21:59")
        start()
        compose.onNodeWithText("Spotify").performClick()
        compose.waitForIdle()
        host.at = host.at!!.plusMinutes(1)
        openFor(10).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Blocked until", substring = true).assertIsDisplayed()
        assertTrue(host.log.isEmpty())
        assertTrue(host.prefs.value.lastMinutes.isEmpty())
    }

    @Test fun aLongAdaptivePauseDoesNotAskTwiceWhenTheReopeningWindowEnds() {
        val pkg = entry("Spotify").pkg
        host.update { it.copy(timed = setOf(pkg), adaptive = true) }
        host.use = AppDay(opens = 14)
        host.endedAt = mapOf(pkg to -1_000L)
        host.ranOut = host.endedAt
        start()
        compose.onNodeWithText("Spotify").performClick()
        host.endedAt = mapOf(pkg to -90_000L)
        host.ranOut = host.endedAt
        compose.onNodeWithText("5 more minutes").performClick()
        assertEquals(listOf("extra p.spotify 300", "launch Spotify"), host.log)
    }

    @Test fun aDailyLimitOffersOnlyTheConfiguredTime() {
        val pkg = entry("Spotify").pkg
        host.update { it.copy(budgets = mapOf(pkg to 5), extensions = Extensions(3, 1)) }
        host.use = AppDay(ms = 300_000)
        start()
        compose.onNodeWithText("Spotify").performClick()
        compose.onNodeWithText("3 more minutes").performClick()
        assertEquals(listOf("extra p.spotify 180", "launch Spotify"), host.log)
    }

    @Test fun aUsedAllowanceLeavesOnlyTheExit() {
        val pkg = entry("Spotify").pkg
        host.update { it.copy(budgets = mapOf(pkg to 5), extensions = Extensions(3, 1)) }
        host.use = AppDay(ms = 300_000, extended = 1)
        start()
        compose.onNodeWithText("Spotify").performClick()
        compose.onNodeWithText("No extra time left today.").assertIsDisplayed()
        compose.onNodeWithText("3 more minutes").assertDoesNotExist()
        assertTrue(host.log.isEmpty())
    }
}
