package app.plain

import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import app.plain.core.Level
import app.plain.core.Friction
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import app.plain.core.Act
import app.plain.core.Action
import app.plain.core.AppEntry
import app.plain.core.Prefs
import app.plain.core.Trigger
import app.plain.ui.GOOGLE_APP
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

    @Test fun swipingLeftBringsTheAppsInFromTheRightAndSwipingRightTakesThemBack() {
        start()
        compose.onRoot().performTouchInput {
            down(center); repeat(5) { moveBy(Offset(-width * .08f, 0f)) }
        }
        compose.waitForIdle()
        // Hidden from screen readers until it is open, so it is only in the unmerged tree.
        val left = compose.onNodeWithContentDescription("Search apps", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.x
        val half = compose.onRoot().fetchSemanticsNode().size.width / 2f
        assertTrue("part way in, the list stands on the right: $left", left > half)
        compose.onRoot().performTouchInput { moveBy(Offset(-width * .08f, 0f)); up() }
        compose.waitForIdle()
        search.assertIsDisplayed()
        swipe(.4f, 0f)
        search.assertIsNotDisplayed()
    }

    @Test fun aListOpenedFromTheLeftClosesTheSameWayBack() {
        set(Trigger.SwipeRight, Act.Apps)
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

    @Test fun swipeRightDoesNothingUntilItIsGivenSomething() {
        start()
        swipe(.35f, 0f)
        search.assertIsNotDisplayed()
        assertTrue(host.log.isEmpty())
        settings(); tap("Gestures"); tap("Swipe right"); tap("Google Search")
        repeat(2) { compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle() }
        swipe(.35f, 0f)
        assertEquals(listOf("google"), host.log)
    }

    @Test fun browsersAreOfferedByNameForAnyGesture() {
        start()
        settings(); tap("Gestures"); tap("Swipe up"); tap("Chrome")
        assertEquals(Action(Act.App, entry("Chrome").id), host.prefs.value.action(Trigger.SwipeUp))
        repeat(2) { compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle() }
        swipe(0f, -.25f)
        assertEquals("ready to type in", listOf("search in Chrome"), host.log)
        // The Google app too, whether it was picked as an app or as Google Search.
        host.log.clear()
        host.entries += AppEntry(GOOGLE_APP, "Main", 0, "Google")
        host.update { it.withAction(Trigger.SwipeUp, Action(Act.App, host.entries.last().id)) }
        swipe(0f, -.25f)
        assertEquals(listOf("google"), host.log)
        host.update { it.withAction(Trigger.SwipeUp, Action(Act.App, entry("Chrome").id)) }
        host.searches = false
        swipe(0f, -.25f)
        assertEquals("a browser that cannot only opens", "launch Chrome", host.log.last())
    }

    @Test fun aBrowserThatPausesIsNotSearchedPastTheQuestion() {
        host.update { it.withAction(Trigger.SwipeUp, Action(Act.App, entry("Chrome").id)).copy(timed = setOf(entry("Chrome").pkg)) }
        start()
        swipe(0f, -.25f)
        assertTrue(host.log.none { it.startsWith("search in") || it.startsWith("launch") })
        compose.onNodeWithText("Not now").assertIsDisplayed()
    }

    @Test fun appsStandInTheMiddleOfTheSpaceBelowTheClock() {
        host.update { Prefs(favourites = FakeHost.ids("Gmail", "Slack")) }
        start()
        val space = compose.onNodeWithContentDescription("Battery", substring = true).getBoundsInRoot().bottom to
            compose.onNodeWithContentDescription("Phone").getBoundsInRoot().top
        val middle = (compose.onNodeWithText("Gmail").getBoundsInRoot().top + compose.onNodeWithText("Slack").getBoundsInRoot().bottom) / 2
        val off = middle - (space.first + space.second) / 2
        assertTrue("off by $off", off > (-24).dp && off < 24.dp)
    }

    /** Two different homes must give the very same picture halfway from one page to the next, and back. */
    @Test fun homeNeverShinesThroughBetweenPages() {
        var run by mutableIntStateOf(0)
        val other = christmas.copy(time = "12:59", battery = 5, monthDay = "1 May", weekday = "Monday")
        compose.setContent { key(run) { LauncherRoot(host, 0, if (run == 0) christmas else other) } }
        fun frames(): List<IntArray> {
            compose.waitForIdle()
            settings()
            compose.mainClock.autoAdvance = false
            val seen = listOf("Gestures" to true, "Back" to false).flatMap { (target, forward) ->
                if (forward) compose.onNodeWithText(target).performClick() else compose.onNodeWithContentDescription(target).performClick()
                val part = List(4) {
                    compose.mainClock.advanceTimeBy(32)
                    val image = compose.onRoot().captureToImage()
                    IntArray(image.width * image.height).also { image.readPixels(it) }
                }
                compose.mainClock.advanceTimeBy(2_000)
                part
            }
            compose.mainClock.autoAdvance = true
            return seen
        }
        val first = frames()
        run = 1
        val second = frames()
        first.zip(second).forEachIndexed { i, (a, b) -> assertTrue("home is visible in frame $i", a.contentEquals(b)) }
        assertTrue("pages did move", !first[0].contentEquals(first[3]))
    }

    @Test fun firstAppsAreChosenFromTheEmptyHome() {
        host.update { Prefs() }
        start()
        tap("Choose your apps"); tap("AliExpress"); tap("Booking"); tap("AliExpress")
        assertEquals(FakeHost.ids("Booking"), host.prefs.value.favourites)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        // Once: what Plain is for. No is an answer.
        tap("Not now")
        assertTrue(host.prefs.value.rules.limited.isEmpty())
        compose.onNodeWithText("3:40").assertIsDisplayed()
        // The closed list holds a second "Booking"; the first is on home.
        compose.onAllNodesWithText("Booking")[0].performClick()
        assertEquals(listOf("launch Booking"), host.log)
    }

    @Test fun theFirstStartEndsWithALevelAndItsAccess() {
        host.withYouTube(); host.access = false
        host.update { Prefs() }
        start()
        tap("Choose your apps"); tap("Booking"); tap("Done")
        compose.onNodeWithText("YouTube").assertIsDisplayed()
        tap("Medium")
        assertEquals(setOf("com.google.android.youtube"), host.prefs.value.timed)
        assertEquals(app.plain.core.Level.Medium, host.prefs.value.rules.level)
        tap("Open accessibility settings")
        assertEquals(listOf("access settings"), host.log)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("3:40").assertIsDisplayed()
    }

    @Test fun withoutFirstAppsTheFirstStartGoesNoFurther() {
        host.update { Prefs() }
        start()
        tap("Choose your apps"); tap("Done")
        compose.onNodeWithText("Choose your apps").assertIsDisplayed()
        // Nothing here that usually distracts: a level needs an app first.
        tap("Choose your apps"); tap("Booking"); tap("Done"); tap("Medium")
        assertTrue(host.prefs.value.timed.isEmpty())
        tap("Choose apps"); tap("AliExpress")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        tap("Light")
        assertEquals(setOf(entry("AliExpress").pkg), host.prefs.value.timed)
    }

    @Test fun allDistractingAppsAreBlockedAtOnce() {
        host.withYouTube()
        val both = setOf("com.google.android.youtube", app.plain.core.Site.key("x.com"))
        // Also while nothing pauses: the switches say which ones.
        host.update { it.copy(picked = both) }
        start(); settings(); tap("Distracting apps")
        compose.onNodeWithText("Block all for…").performScrollTo()
        tap("Block all for…"); tap("4 h"); tap("Block for 4 h")
        assertEquals(both.associateWith { host.now + 4 * 3_600_000L }, host.prefs.value.blockedUntil)
        assertTrue(host.prefs.value.timed.isEmpty())
        tap("Block all for…")
        compose.onNodeWithText("All distracting apps are blocked").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(31_000)
        tap("Unblock")
        assertTrue(host.prefs.value.blockedUntil.isEmpty())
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

    @Test fun settingsStartWithTheUsersTimeThenHome() {
        start()
        settings()
        val order = listOf("Screen time", "Distracting apps", "Daily limits", "Blocked hours", "Grouped notifications", "Apps on home", "Gestures")
            .map { compose.onNodeWithText(it).assertExists().getBoundsInRoot().top }
        assertEquals(order.sorted(), order)
        compose.onNodeWithText("Apps on home").assertIsDisplayed()
        compose.onNodeWithText("Gestures").assertIsDisplayed()
        compose.onNodeWithText("Distracting apps").assertExists()
        tap("More settings")
        compose.onNodeWithText("Permissions").assertIsDisplayed()
        compose.onNodeWithText("Modes").assertDoesNotExist()
    }

    private fun openSetting(name: String) {
        start(); settings()
        compose.onNodeWithText(name).performScrollTo(); tap(name)
    }

    @Test fun closedHoursAreAddedAndKeepAnAppShut() {
        openSetting("Blocked hours")
        tap("Add blocked hours"); tap("Blocked apps"); tap("AliExpress")
        compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle()
        compose.onNodeWithContentDescription("Sunday").performClick(); compose.waitForIdle()
        val hours = host.prefs.value.hours.single()
        assertEquals(setOf(entry("AliExpress").pkg), hours.apps)
        assertEquals((1..6).toSet(), hours.days)
        tap("Starts at")
        compose.onNodeWithContentDescription("Hour earlier").performClick(); compose.waitForIdle()
        assertEquals(21 * 60, host.prefs.value.hours.single().start)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        tap("Remove")
        assertTrue(host.prefs.value.hours.isEmpty())
    }

    private fun row(name: String) = compose.onNode((hasText(name) or hasContentDescription(name)) and androidx.compose.ui.test.isToggleable())

    private fun flip(name: String) { row(name).performScrollTo().performClick(); compose.waitForIdle() }

    @Test fun oneTapOnALevelSlowsDownTheUsualApps() {
        host.withYouTube()
        openSetting("Distracting apps")
        assertTrue("nothing by itself", host.prefs.value.rules.limited.isEmpty())
        row("YouTube").assertIsOn()
        compose.onNodeWithText("WhatsApp").assertDoesNotExist()
        tap("Medium")
        assertEquals(setOf("com.google.android.youtube"), host.prefs.value.timed)
        assertEquals(Level.Medium, host.prefs.value.rules.level)
        compose.onNodeWithText("Add another app").performScrollTo(); tap("Add another app")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Reddit")); tap("Reddit")
        compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle()
        row("Reddit").assertIsOn()
        flip("YouTube")
        assertEquals(setOf(entry("Reddit").pkg), host.prefs.value.timed)
        // Off and on again brings back the same apps, with another level just as well.
        pick("Off")
        assertTrue(host.prefs.value.timed.isEmpty())
        row("Reddit").assertIsOn(); row("YouTube").assertIsOff()
        pick("Strict")
        assertEquals(setOf(entry("Reddit").pkg), host.prefs.value.timed)
        assertTrue(host.prefs.value.block)
        flip("Reddit")
        compose.onNodeWithText("Off").assertIsSelected(); row("Reddit").assertIsOff()
    }

    /** Turns the dial to one of its steps, counted from one. */
    private fun turnTo(step: Int) {
        compose.onNodeWithContentDescription("How long?").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(step.toFloat()) }
        compose.waitForIdle()
    }

    @Test fun aFewTimesAreOfferedAndAnyOtherIsCustom() {
        val reddit = entry("Reddit").pkg
        openSetting("Daily limits")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Reddit")); tap("Reddit")
        tap("Custom"); turnTo(5)
        tap("Set to 25 min")
        assertEquals(25, host.prefs.value.budgets[reddit])
        // Back on the card, which shows it. Tapping it goes on from there.
        compose.onNodeWithText("25 min").assertIsSelected().performClick(); compose.waitForIdle()
        turnTo(13)
        compose.onNodeWithText("1:15").assertIsDisplayed()
        tap("Set to 75 min")
        assertEquals(75, host.prefs.value.budgets[reddit])
        tap("Pause before opening")
        compose.onAllNodesWithText("Custom").assertCountEquals(1); tap("Custom"); turnTo(45); tap("Set to 45 s")
        assertEquals(45, host.prefs.value.rules.waitOf(reddit))
        tap("No limit")
        assertNull(host.prefs.value.rules.budget(reddit))
    }

    private fun pick(name: String) { compose.onNodeWithText(name).performScrollTo(); tap(name) }

    @Test fun everyNumberCanBeTunedAndLevelsComeBack() {
        host.withYouTube()
        openSetting("Distracting apps")
        tap("Light"); pick("Custom")
        compose.onNodeWithText("30 s").performClick()
        assertEquals(30, host.prefs.value.friction.wait)
        assertNull(host.prefs.value.rules.level)
        flip("Block the app")
        assertTrue(host.prefs.value.block)
        compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle()
        compose.onNodeWithText("Custom").assertIsSelected()
        compose.onNodeWithText("30-second pause. Blocked for 15 min after each visit.").assertIsDisplayed()
        tap("Light")
        compose.onNodeWithText("Custom").assertIsNotSelected()
        assertEquals(Friction(), host.prefs.value.friction)
        assertFalse(host.prefs.value.block)
    }

    @Test fun anAppCanHaveItsOwnWaitAndSkipTheSharedTime() {
        val reddit = entry("Reddit").pkg
        host.update { it.copy(timed = setOf(reddit)).with(it.copy(timed = setOf(reddit)).rules.at(Level.Medium)) }
        openSetting("Daily limits")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Reddit")); tap("Reddit")
        tap("60 s"); tap("No limit")
        assertEquals(60, host.prefs.value.rules.waitOf(reddit))
        assertNull(host.prefs.value.rules.budget(reddit))
        compose.onAllNodesWithText("Default").onFirst().performClick(); compose.waitForIdle()
        assertEquals(10, host.prefs.value.rules.waitOf(reddit))
    }

    @Test fun appsAddedWhileItIsOffJoinTheOthers() {
        host.withYouTube()
        openSetting("Distracting apps")
        pick("Add another app")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Reddit")); tap("Reddit")
        assertTrue(host.prefs.value.timed.isEmpty())
        compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle()
        pick("Light")
        assertEquals(setOf("com.google.android.youtube", entry("Reddit").pkg), host.prefs.value.timed)
    }

    @Test fun withoutAnyOfTheUsualAppsALevelAsksForSome() {
        openSetting("Distracting apps")
        tap("Light")
        compose.onNodeWithText("Add another app").assertIsDisplayed()
        compose.onNodeWithText("AliExpress").assertIsDisplayed()
    }

    @Test fun groupingSaysSoWhenNoAppIsGroupedYet() {
        host.update { it.copy(quiet = it.quiet.copy(on = true)) }
        openSetting("Grouped notifications")
        val hint = compose.onNodeWithText("No app is grouped yet", substring = true)
        hint.assertIsDisplayed()
        compose.onNodeWithText("At set times").performScrollTo(); tap("At set times")
        hint.assertDoesNotExist()
    }

    @Test fun dailyLimitsCountThoseOfALevelToo() {
        val reddit = entry("Reddit").pkg
        host.update { it.copy(timed = setOf(reddit)).with(it.copy(timed = setOf(reddit)).rules.at(Level.Medium)) }
        start(); settings()
        compose.onNodeWithText("1 app").assertIsDisplayed()
    }

    @Test fun settingsFadeInAtFullSize() {
        start()
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { longClick(Offset(width * .85f, height * .6f)) }
        compose.mainClock.advanceTimeUntil { compose.onAllNodesWithText("Settings").fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeByFrame()
        // Already where it will stay, not growing out of a corner.
        val last = compose.onNodeWithText("Hidden apps").fetchSemanticsNode()
        assertTrue("cut off while opening: ${last.boundsInRoot}", last.boundsInRoot.height >= last.size.height)
        compose.mainClock.autoAdvance = true
    }

    @Test fun anIdeaForClosedHoursComesWithTheSlowedApps() {
        host.withYouTube()
        openSetting("Blocked hours")
        tap("At night")
        val hours = host.prefs.value.hours.single()
        assertEquals(setOf("com.google.android.youtube"), hours.apps)
        assertEquals(22 * 60 to 7 * 60, hours.start to hours.end)
        compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("At night").assertCountEquals(1)
    }

    @Test fun theWeekIsOnHomeOnSundaysAndInTodayAlways() {
        host.history = twoWeeks()
        start()
        val line = compose.onNodeWithText("less than the week before", substring = true)
        line.assertDoesNotExist()
        settings()
        tap("Screen time")
        line.assertIsDisplayed().performClick(); compose.waitForIdle()
        compose.onNodeWithText("14 times").assertIsDisplayed()
        compose.onNodeWithText("Instagram").assertExists()
    }

    @Test fun onSundayTheWeekStandsUnderTheClock() {
        host.history = twoWeeks(); host.sunday = true
        start()
        val line = compose.onNodeWithText("less than the week before", substring = true)
        val bounds = line.getBoundsInRoot()
        assertTrue(bounds.top >= compose.onNodeWithContentDescription("Battery", substring = true).getBoundsInRoot().top)
        assertTrue(bounds.bottom <= compose.onNodeWithText("Calendar").getBoundsInRoot().top)
        line.performClick(); compose.waitForIdle()
        compose.onNodeWithText("Changed most").assertExists()
    }

    @Test fun stayingClosedIsOneSwitchForAll() {
        host.withYouTube(); openSetting("Distracting apps"); pick("Custom")
        assertEquals("on like any level", setOf("com.google.android.youtube"), host.prefs.value.timed)
        flip("Block the app")
        assertTrue(host.prefs.value.block)
        compose.onNodeWithText("Picture-in-picture").performScrollTo(); tap("Picture-in-picture")
        assertEquals("pip", host.log.last())
    }

    @Test fun whatFloatingVideosNeedIsSaidWhereAppsAreSlowed() {
        host.withYouTube(); host.quiet = false; openSetting("Distracting apps")
        compose.onNodeWithText("Stop videos when time is up").assertDoesNotExist()
        pick("Light")
        tap("Stop videos when time is up")
        compose.onNodeWithText("Open notification settings").assertExists()
    }

    private fun hold(text: String) { compose.onNodeWithText(text).performTouchInput { longClick() }; compose.waitForIdle() }

    @Test fun anAppIsBlockedForAWhileAndOpenedAgainOnlyAfterAWait() {
        start(); hold("Spotify")
        tap("Block for…"); tap("4 h"); tap("Block for 4 h")
        val pkg = entry("Spotify").pkg
        assertEquals(mapOf(pkg to host.now + 4 * 3_600_000L), host.prefs.value.blockedUntil)
        hold("Spotify")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Block for…").performClick()
        compose.mainClock.advanceTimeBy(5_000)
        compose.onNodeWithText("Spotify is blocked").assertIsDisplayed()
        compose.onNodeWithText("Unblock").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(27_000)
        compose.mainClock.autoAdvance = true
        tap("Unblock")
        assertTrue(host.prefs.value.blockedUntil.isEmpty())
    }

    @Test fun cardsStandInTheMiddleOfTheScreen() {
        start()
        val screen = compose.onRoot().getBoundsInRoot()
        fun assertCentered(first: String, last: String) {
            compose.waitForIdle()
            val above = compose.onAllNodesWithText(first).onLast().getBoundsInRoot().top - screen.top
            val below = screen.bottom - compose.onNodeWithText(last).getBoundsInRoot().bottom
            assertTrue("$first: $above above, $below below", (above - below).value in -40f..40f)
        }
        compose.onNodeWithText("Spotify").performTouchInput { longClick() }
        assertCentered("Spotify", "Uninstall")
        compose.onNodeWithText("Block for…").performClick()
        assertCentered("Block Spotify", "Block for 1 h")
    }

    @Test fun aFolderIsBlockedAtOnceButNeverThePhoneItself() {
        val folder = app.plain.core.Folder("fun", "Fun", FakeHost.ids("Reddit", "Instagram", "Contacts"))
        host.update { it.withFolder(folder) }
        start(); hold("Fun")
        tap("Block for…"); tap("Custom"); turnTo(30); tap("Block for 7 days")
        assertEquals(setOf(entry("Reddit").pkg, entry("Instagram").pkg), host.prefs.value.blockedUntil.keys)
        settings(); tap("Blocked hours")
        compose.onNodeWithText("Blocked now").assertIsDisplayed()
        tap("Reddit")
        compose.onNodeWithText("Reddit is blocked").assertIsDisplayed()
    }

    @Test fun blockedHoursCanHaveAName() {
        host.update { it.copy(hours = listOf(app.plain.core.Hours("h", apps = setOf("a")))) }
        start(); settings(); tap("Blocked hours")
        tap("10:00 PM – 7:00 AM"); tap("Name")
        compose.onNode(hasSetTextAction()).performTextInput("No screen evening")
        tap("Save")
        assertEquals("No screen evening", host.prefs.value.hours.single().name)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("No screen evening").assertIsDisplayed()
        compose.onNodeWithText("10:00 PM – 7:00 AM · Every day · 1 app").assertIsDisplayed()
        tap("In the morning")
        assertEquals("a suggestion brings its name", "In the morning", host.prefs.value.hours.last().name)
    }

    @Test fun aWebsiteIsLimitedLikeAnApp() {
        host.sites = false
        host.withYouTube()
        start(); settings(); tap("Distracting apps")
        tap("Light")
        compose.onNodeWithText("Add a website").performScrollTo(); tap("Add a website"); tap("x.com")
        assertTrue("web:x.com" in host.prefs.value.timed)
        compose.onNodeWithText("Websites in browser tabs").assertIsDisplayed()
        compose.onNodeWithText("Not now").performScrollTo(); tap("Not now")
        compose.onNodeWithText("Block for…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle()
        row("x.com").performScrollTo().assertIsOn()
        compose.onNodeWithText("Websites in browser tabs can’t be detected. Tap to fix").performScrollTo().assertIsDisplayed()
        host.sites = true
        compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle()
        compose.onNodeWithText("Daily limits").performScrollTo(); tap("Daily limits")
        tap("Add a website"); tap("Another website")
        compose.onNode(hasSetTextAction()).performTextInput("two words")
        tap("Add")
        assertEquals("it stays there to be corrected", 1, host.prefs.value.rules.limited.count { it.startsWith("web:") })
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("news.example.org/today")
        tap("Add")
        compose.onNodeWithText("news.example.org").assertIsDisplayed()
        tap("30 min")
        assertEquals(30, host.prefs.value.budgets["web:news.example.org"])
    }

    @Test fun aWebsitePausesEvenWhenNothingElseDoesAndIsBlockedFromItsName() {
        host.sites = true
        host.withYouTube()
        start(); settings(); tap("Distracting apps")
        compose.onNodeWithText("Add a website").performScrollTo(); tap("Add a website"); tap("x.com")
        assertEquals("only what was asked for", setOf("web:x.com"), host.prefs.value.timed)
        tap("30 s")
        assertEquals(30, host.prefs.value.rules.ownWait["web:x.com"])
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; compose.waitForIdle()
        row("YouTube").performScrollTo().assertIsOff()
        row("x.com").performScrollTo().assertIsOn()
        compose.onNodeWithText("x.com").performClick(); compose.waitForIdle()
        tap("Block for…"); tap("Block for 1 h")
        assertEquals(host.now + 3_600_000L, host.prefs.value.blockedUntil["web:x.com"])
        compose.onNodeWithText("Blocked until", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun blockedHoursTakeWebsitesToo() {
        host.update { it.copy(hours = listOf(app.plain.core.Hours("h"))) }
        start(); settings(); tap("Blocked hours"); tap("10:00 PM – 7:00 AM"); tap("Blocked apps")
        tap("Add a website"); tap("reddit.com")
        assertEquals(setOf("web:reddit.com"), host.prefs.value.hours.single().apps)
        compose.onNodeWithText("reddit.com").assertIsDisplayed()
    }

    @Test fun closingAutomaticallyAndTheLineAreInCustom() {
        host.withYouTube(); start(); settings(); tap("Distracting apps")
        pick("Custom")
        compose.onNodeWithText("Close the app automatically").performScrollTo(); tap("Close the app automatically")
        assertTrue(host.prefs.value.autoClose)
        compose.onNodeWithText("Show time left").performScrollTo(); tap("Show time left")
        assertFalse(host.prefs.value.timeLine)
    }

    @Test fun shortVideosAskForTheirOwnAccessOnlyWhenLimited() {
        host.shorts = false
        host.withYouTube()
        openSetting("Daily limits")
        compose.onNodeWithText("Plain can treat", substring = true).assertDoesNotExist()
        tap("YouTube Shorts"); tap("Blocked")
        assertEquals(mapOf("com.google.android.youtube#short" to 0), host.prefs.value.budgets)
        compose.onNodeWithText("Plain can treat", substring = true).assertIsDisplayed()
    }
}
