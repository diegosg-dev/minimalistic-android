package app.plain

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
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
import app.plain.core.Prefs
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
        compose.setContent { LauncherRoot(host, 0, christmas) }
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
        start()
        swipe(.35f, 0f)
        search.assertIsDisplayed()
        swipe(-.4f, 0f)
        search.assertIsNotDisplayed()
    }

    @Test fun dockStillOpensListWithListGesturesDisabled() {
        set(Trigger.SwipeUp, Act.None)
        set(Trigger.SwipeRight, Act.None)
        set(Trigger.SwipeLeft, Act.None)
        start()
        swipe(0f, -.25f)
        search.assertIsNotDisplayed()
        compose.onNodeWithContentDescription("All apps").performClick()
        compose.waitForIdle()
        search.assertIsDisplayed()
    }

    @Test fun holdShortcutToAssignAnApp() {
        start()
        compose.onNodeWithContentDescription("Phone").performTouchInput { longClick() }
        tap("Open an app")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Gmail"))
        tap("Gmail")
        compose.onAllNodesWithText("Gmail")[0].assertIsDisplayed().performClick()
        assertEquals(Action(Act.App, entry("Gmail").id), host.prefs.value.action(Trigger.LeftCorner))
        assertEquals(listOf("launch Gmail"), host.log)
    }

    @Test fun holdScreenTimeToChangeCentreShortcut() {
        start()
        compose.onNodeWithText("0 min").performTouchInput { longClick() }
        tap("All apps")
        assertEquals(Act.Apps, host.prefs.value.action(Trigger.BottomCenter).act)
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

    @Test fun aFolderIsMadeFilledOpenedAndRemoved() {
        start()
        settings()
        tap("Apps on home"); tap("New folder")
        compose.onNode(hasSetTextAction() and hasContentDescription("New folder")).performTextInput("Travel")
        tap("Save")
        // Straight on to what goes in it. An app that was on home moves inside.
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Uber"))
        tap("Uber")
        val folder = host.prefs.value.folders.single()
        assertEquals("Travel", folder.name)
        assertEquals(FakeHost.ids("Uber"), folder.apps)
        assertEquals(FakeHost.eight.favourites - folder.apps + folder.id, host.prefs.value.favourites)

        repeat(3) { compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle() }
        tap("Travel")
        compose.onNode(hasText("Uber") and hasClickAction()).performClick()
        assertEquals(listOf("launch Uber"), host.log)

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Travel").performTouchInput { longClick() }
        compose.waitForIdle()
        tap("Remove folder")
        assertTrue(host.prefs.value.folders.isEmpty())
        assertEquals(7, host.prefs.value.favourites.size)
    }

    @Test fun settingsStartsWithLauncherControls() {
        start()
        settings()
        compose.onNodeWithText("Apps on home").assertIsDisplayed()
        compose.onNodeWithText("Gestures").assertIsDisplayed()
        compose.onNodeWithText("Time limits").assertExists()
        tap("More settings")
        compose.onNodeWithText("Permissions").assertIsDisplayed()
        compose.onNodeWithText("Modes").assertDoesNotExist()
    }

    private fun openSetting(name: String) {
        start(); settings()
        compose.onNodeWithText(name).performScrollTo(); tap(name)
    }

    @Test fun closedHoursAreAddedAndKeepAnAppShut() {
        openSetting("Closed hours")
        tap("Add closed hours"); tap("Closed apps"); tap("AliExpress")
        compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle()
        compose.onNodeWithContentDescription("Sunday").performClick(); compose.waitForIdle()
        val hours = host.prefs.value.hours.single()
        assertEquals(setOf(entry("AliExpress").pkg), hours.apps)
        assertEquals((1..6).toSet(), hours.days)
        tap("Closes at")
        compose.onNodeWithContentDescription("Hour earlier").performClick(); compose.waitForIdle()
        assertEquals(21 * 60, host.prefs.value.hours.single().start)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        tap("Remove")
        assertTrue(host.prefs.value.hours.isEmpty())
    }

    @Test fun delayedOpeningAndBlockingAreOptIn() {
        host.withYouTube()
        openSetting("Time limits")
        tap("YouTube Shorts")
        assertTrue(host.prefs.value.waits.isEmpty())
        tap("Delayed opening")
        tap("20 s")
        tap("Block when time runs out")
        assertEquals(20, host.prefs.value.waits["com.google.android.youtube#short"])
        assertEquals(15, host.prefs.value.breaks["com.google.android.youtube#short"])
        tap("Picture-in-picture")
        assertEquals("pip com.google.android.youtube", host.log.last())
    }

    @Test fun delayedOpeningRequiresAnExplicitSession() {
        host.update { p -> p.withRules(0) { it.withWait(entry("Spotify").pkg, 5) } }
        start()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Spotify").performClick()
        compose.mainClock.advanceTimeBy(3_000)
        compose.onNodeWithText("30 s").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(4_000)
        compose.onNodeWithText("30 s").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(listOf("session ${entry("Spotify").pkg} 30", "launch Spotify"), host.log)
    }

    @Test fun shortVideosAskForTheirOwnAccessOnlyWhenLimited() {
        host.shorts = false
        host.withYouTube()
        openSetting("Time limits")
        compose.onNodeWithText("Plain can treat", substring = true).assertDoesNotExist()
        tap("YouTube Shorts"); tap("Never")
        assertEquals(mapOf("com.google.android.youtube#short" to 0), host.prefs.value.budgets)
        compose.onNodeWithText("Plain can treat", substring = true).assertIsDisplayed()
    }

    @Test fun waitingTimeIsChosenDirectly() {
        start()
        settings()
        compose.onNodeWithText("Strictness").performScrollTo(); tap("Strictness"); tap("15 s")
        assertEquals(15, host.prefs.value.pauseSeconds)
        assertTrue(host.log.isEmpty())
    }
}
