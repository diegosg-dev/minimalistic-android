package app.plain

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.content.ComponentName
import android.content.Intent
import android.content.res.Resources
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BadParcelableException
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.accessibility.AccessibilityEvent
import androidx.test.core.app.ApplicationProvider
import androidx.core.app.NotificationCompat
import app.plain.core.Arrival
import app.plain.core.Feed
import android.view.accessibility.AccessibilityNodeInfo
import app.plain.core.AppEntry
import app.plain.core.Browser
import app.plain.core.Site
import app.plain.data.LauncherModel
import app.plain.service.SiteService
import app.plain.service.isCallScreen
import app.plain.service.leaveInside
import app.plain.service.leavingInside
import app.plain.core.Quiet
import app.plain.core.Verdict
import app.plain.service.PlainService
import app.plain.service.ShortsService
import app.plain.service.QuietService
import java.time.Duration
import java.time.LocalDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers

/** The real service, fed the window events Android sends. */
@RunWith(RobolectricTestRunner::class)
class ServiceTest {
    private val app = ApplicationProvider.getApplicationContext<PlainApp>()
    private lateinit var controller: ServiceController<PlainService>
    private val insta = "com.insta"

    @Before fun setUp() {
        for (pkg in listOf(insta, "com.bank")) {
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(pkg, "$pkg.Main"))
        }
        app.model.changeRules { it.toggledTimed(insta) }
        controller = Robolectric.buildService(PlainService::class.java).create()
        AccessibilityService::class.java.getDeclaredMethod("onServiceConnected")
            .apply { isAccessible = true }.invoke(controller.get())
    }

    @After fun tearDown() {
        controller.destroy()
        audio.mode = AudioManager.MODE_NORMAL
    }

    private fun window(pkg: String, cls: String = "$pkg.Main") {
        val event = AccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        event.packageName = pkg
        event.className = cls
        controller.get().onAccessibilityEvent(event)
    }

    private fun shown(): Intent? = shadowOf(app).nextStartedActivity
    private fun pass(minutes: Long) = ShadowLooper.idleMainLooper(Duration.ofMinutes(minutes).toMillis() + 100, java.util.concurrent.TimeUnit.MILLISECONDS)

    private fun assertPrompt(timeUp: Boolean) {
        val intent = shown()
        assertEquals(PauseActivity::class.java.name, intent?.component?.className)
        assertEquals(insta, intent?.getStringExtra("pkg"))
        assertEquals(if (timeUp) "timeUp" else "ask", intent?.getStringExtra("kind"))
    }

    @Test fun asksThenSaysWhenTimeIsUp() {
        window(insta)
        assertPrompt(timeUp = false)
        app.model.startSession(insta, 300)
        PlainService.sessionChanged()
        pass(4)
        assertNull(shown())
        pass(1)
        assertPrompt(timeUp = true)
    }

    @Test fun backgroundDeadlineOnlyPausesTheExpiredPlayer() {
        val listener = Robolectric.buildService(QuietService::class.java).create()
        val video = MediaSession(app, "video")
        val music = MediaSession(app, "music")
        try {
            listener.get().onListenerConnected()
            val manager = shadowOf(listener.get().getSystemService(MediaSessionManager::class.java))
            shadowOf(video.controller).setPackageName(insta)
            shadowOf(music.controller).setPackageName("other.player")
            manager.addController(video.controller)
            manager.addController(music.controller)
            val unrelated = shadowOf(music.controller.transportControls)
            val before = unrelated.lastPerformedAction
            app.model.startSession(insta, 30)
            window(insta)
            window("com.bank")
            pass(1)
            assertNull(shown())
            assertEquals(PlaybackState.ACTION_PAUSE, shadowOf(video.controller.transportControls).lastPerformedAction)
            assertEquals(before, unrelated.lastPerformedAction)

            // Pressing play in the floating window, even much later, does not bring it back.
            val controls = shadowOf(video.controller.transportControls)
            val playing = PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build()
            fun play() {
                video.controller.transportControls.play()
                shadowOf(video.controller).executeOnPlaybackStateChanged(playing)
                ShadowLooper.idleMainLooper()
            }
            play()
            assertEquals(PlaybackState.ACTION_PAUSE, controls.lastPerformedAction)
            pass(5)
            play()
            assertEquals(PlaybackState.ACTION_PAUSE, controls.lastPerformedAction)
            app.model.startSession(insta, 60, extra = true)
            play()
            assertEquals("time that was asked for", PlaybackState.ACTION_PLAY, controls.lastPerformedAction)
            shadowOf(music.controller).executeOnPlaybackStateChanged(playing)
            assertEquals(before, unrelated.lastPerformedAction)
        } finally {
            listener.get().onListenerDisconnected()
            listener.destroy()
            video.release()
            music.release()
        }
    }

    /** A player of [pkg] that goes on in a small window. Gives what it was last told to do. */
    private fun floating(pkg: String, test: (play: () -> Unit, last: () -> Long) -> Unit) {
        val listener = Robolectric.buildService(QuietService::class.java).create()
        val video = MediaSession(app, "video")
        try {
            shadowOf(video.controller).setPackageName(pkg)
            shadowOf(listener.get().getSystemService(MediaSessionManager::class.java)).addController(video.controller)
            listener.get().onListenerConnected()
            val playing = PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build()
            test({
                video.controller.transportControls.play()
                shadowOf(video.controller).setPlaybackState(playing)
                shadowOf(video.controller).executeOnPlaybackStateChanged(playing)
                ShadowLooper.idleMainLooper()
            }, { shadowOf(video.controller.transportControls).lastPerformedAction })
        } finally {
            listener.get().onListenerDisconnected()
            listener.destroy()
            video.release()
        }
    }

    @Test fun aFloatingVideoOfAWebsiteStopsWithItsTime() = withSites {
        app.model.changeRules { it.toggledTimed(x) }
        floating(chrome) { play, last ->
            app.model.startSession(x, 300)
            window(chrome); SiteService.show(chrome, x)
            play()
            window(app.packageName, MainActivity::class.java.name)
            pass(4)
            assertEquals(PlaybackState.ACTION_PLAY, last())
            pass(1)
            assertEquals(PlaybackState.ACTION_PAUSE, last())
            play()
            assertEquals("started again", PlaybackState.ACTION_PAUSE, last())
            // Anything else in the same browser has nothing to do with it.
            window(chrome); SiteService.show(chrome, null)
            play()
            assertEquals(PlaybackState.ACTION_PLAY, last())
        }
    }

    @Test fun aFloatingVideoOfShortVideosStopsAndAnOrdinaryOneDoesNot() {
        val feed = Feed.YouTube
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(feed.pkg, "${feed.pkg}.Main"))
        app.model.changeRules { it.toggledTimed(feed.key) }
        floating(feed.pkg) { play, last ->
            app.model.startSession(feed.key, 300)
            window(feed.pkg); ShortsService.show(feed)
            play()
            ShortsService.show(null)
            window("com.bank")
            pass(6)
            assertEquals("an ordinary video", PlaybackState.ACTION_PLAY, last())
            app.model.startSession(feed.key, 300)
            window(feed.pkg); ShortsService.show(feed)
            window("com.bank")
            pass(6)
            assertEquals(PlaybackState.ACTION_PAUSE, last())
        }
    }

    @Test fun aBlockStopsAVideoThatIsAlreadyFloating() = floating(insta) { play, last ->
        app.model.startSession(insta, 3600)
        window(insta)
        play()
        window("com.bank")
        assertEquals(PlaybackState.ACTION_PLAY, last())
        app.model.changeRules { it.withBlock(setOf(insta), System.currentTimeMillis() + 3_600_000) }
        assertEquals(PlaybackState.ACTION_PAUSE, last())
    }

    @Test fun theQuestionDoesNotMakeTheVideoFloat() {
        window(insta)
        assertTrue(shown()!!.flags and Intent.FLAG_ACTIVITY_NO_USER_ACTION != 0)
    }

    @Test fun staysOutOfTheWayAfterLeaving() {
        app.model.startSession(insta, 300)
        window(insta)
        window("com.bank")
        pass(10)
        assertNull(shown())
    }

    private val audio get() = app.getSystemService(AudioManager::class.java)
    private fun ring(on: Boolean) = shadowOf(audio).setActivePlaybackConfigurationsFor(
        if (on) listOf(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()) else emptyList(), true,
    ).also { ShadowLooper.idleMainLooper() }
    private fun call(mode: Int) { audio.mode = mode; ShadowLooper.idleMainLooper() }

    @Test fun aCallInABlockedAppGetsThroughAndTheBlockHoldsAfterIt() {
        app.model.changeRules { it.withBlock(setOf(insta), System.currentTimeMillis() + 3_600_000) }
        ring(true)
        window(insta)
        assertNull("ringing", shown())
        call(AudioManager.MODE_IN_COMMUNICATION)
        ring(false)
        pass(20)
        assertNull("answered", shown())
        assertNull("back to it from home", app.model.promptBefore(insta))
        assertEquals("still counted", 20, app.model.usage.of(insta).minutes)
        call(AudioManager.MODE_NORMAL)
        assertEquals("closed", shown()?.getStringExtra("kind"))
    }

    @Test fun aCallThatIsNoticedLateTakesTheQuestionAway() {
        window(insta)
        val question = Robolectric.buildActivity(PauseActivity::class.java, shown()).setup()
        assertFalse(question.get().isFinishing)
        call(AudioManager.MODE_IN_COMMUNICATION)
        assertTrue(question.get().isFinishing)
        assertFalse(PauseActivity.visible)
        assertNull(shown())
        assertEquals("no answer was given", 0, app.model.usage.of(insta).declined)
        question.pause().stop().destroy()
        call(AudioManager.MODE_NORMAL)
        assertPrompt(timeUp = false)
    }

    @Test fun aSilentPhoneShowsTheCallToo() {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(insta, "$insta.voip.VoipActivityV2"))
        window(insta, "$insta.voip.VoipActivityV2")
        assertNull(shown())
        window(insta)
        assertPrompt(timeUp = false)
    }

    @Test fun anOrdinaryPhoneCallOrMusicOpensNothing() {
        call(AudioManager.MODE_IN_CALL)
        window(insta)
        assertPrompt(timeUp = false)
        for (cls in listOf("a.VoipActivity", "a.b.RtcCallActivity", "a.InCallActivity", "a.VoIPActivity", "a.CallingScreen")) assertTrue(cls, isCallScreen(cls))
        for (cls in listOf("a.CallbackActivity", "a.call.MainActivity", "a.RecallActivity", "a.MainActivity")) assertFalse(cls, isCallScreen(cls))
    }

    @Test fun keyboardsAndDialogsAreNotApps() {
        app.model.startSession(insta, 300)
        window(insta)
        window("com.bank", "android.app.AlertDialog")
        window("com.android.systemui", "android.widget.FrameLayout")
        pass(5)
        assertPrompt(timeUp = true)
    }

    @Test fun aDailyLimitCountsOnlyTimeInFront() {
        app.model.changeRules { it.toggledTimed(insta).withBudget(insta, 10) }
        window(insta)
        assertNull(shown())
        pass(6)
        window("com.bank")
        pass(30)
        assertNull(shown())
        window(insta)
        pass(3)
        assertNull(shown())
        pass(2)
        assertEquals("limit", shown()?.getStringExtra("kind"))
        assertEquals(10, app.model.usage.of(insta).minutes)
        assertEquals(2, app.model.usage.of(insta).opens)
        assertEquals(30, app.model.usage.of("com.bank").minutes)
    }

    @Test fun extraTimeAfterALimitIsCountedAndEnds() {
        app.model.changeRules { it.toggledTimed(insta).withBudget(insta, 5) }
        window(insta)
        pass(5)
        assertEquals("limit", shown()?.getStringExtra("kind"))
        app.model.startSession(insta, 300, extra = true)
        pass(4)
        assertNull(shown())
        pass(1)
        assertEquals("limit", shown()?.getStringExtra("kind"))
        assertEquals(1, app.model.usage.of(insta).extended)
    }

    @Test fun clearingHistoryIsNoWayAroundASlowLimit() {
        app.model.changeRules { it.copy(timed = emptySet(), slowToLoosen = true).withBudget(insta, 5) }
        window(insta)
        pass(5)
        assertEquals("limit", shown()?.getStringExtra("kind"))
        app.model.clearUsage()
        assertEquals(5, app.model.usage.of(insta).minutes)
    }

    @Test fun phoneAndSettingsCanNeverBeLimited() {
        app.model.changeRules { it.copy(timed = setOf("com.android.phone"), budgets = mapOf("com.android.phone" to 0)) }
        window("com.android.phone", "com.android.phone.Main")
        assertNull(shown())
    }

    @Test fun untimedAppsAreLeftAlone() {
        window("com.bank")
        assertNull(shown())
    }

    @Test fun countsTimeOnlyWhileInFront() {
        app.model.startSession(insta, 1800)
        window(insta)
        pass(8)
        window("com.bank")
        pass(20)
        window(insta)
        assertEquals(8L, app.model.spent(insta)?.today?.div(60_000))
        assertEquals(20L, app.model.spent("com.bank")?.today?.div(60_000))
    }

    @Test fun aDarkScreenIsNotTimeSpent() {
        app.model.startSession(insta, 3600)
        window(insta)
        pass(5)
        val power = shadowOf(app.getSystemService(android.os.PowerManager::class.java))
        power.turnScreenOn(false)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        pass(20)
        power.turnScreenOn(true)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        pass(2)
        window("com.bank")
        assertEquals(7L, app.model.spent(insta)?.today?.div(60_000))
    }

    @Test fun shortVideosAreNoticedInsideAnOpenApp() {
        val feed = Feed.YouTube
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(feed.pkg, "${feed.pkg}.Main"))
        app.model.changeRules { it.withBudget(feed.key, 5) }
        window(feed.pkg)
        pass(10)
        assertNull(shown())
        ShortsService.show(feed)
        pass(4)
        ShortsService.show(null)
        pass(10)
        assertNull(shown())
        ShortsService.show(feed)
        pass(1)
        assertEquals("limit", shown()?.getStringExtra("kind"))
        assertEquals(5, app.model.usage.of(feed.key).minutes)
        assertEquals(20, app.model.usage.of(feed.pkg).minutes)
        // Going elsewhere and back starts in the app, not in its short videos.
        window("com.bank")
        window(feed.pkg)
        assertNull(shown())
    }

    private val chrome = "com.android.chrome"
    private val x = Site.key("x.com")

    private fun withSites(test: (SiteService) -> Unit) {
        val sites = Robolectric.buildService(SiteService::class.java).create()
        AccessibilityService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(sites.get())
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(chrome, "$chrome.Main"))
        try { test(sites.get()) } finally { sites.destroy() }
    }

    @Test fun searchingInTheBrowserIsNotTheWebsiteThatWasLeftOpenInIt() = withSites {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(chrome, SiteService.SEARCH_PAGE))
        app.model.changeRules { it.toggledTimed(x) }
        window(chrome); SiteService.show(chrome, x)
        assertEquals(x, shown()?.getStringExtra("pkg"))
        window("com.bank")
        window(chrome, SiteService.SEARCH_PAGE)
        assertNull(shown())
        // Back in the tab, it is found again.
        window(chrome); SiteService.show(chrome, x)
        assertEquals(x, shown()?.getStringExtra("pkg"))
    }

    @Test fun aWebsiteInATabIsPausedAndTheRestOfTheBrowserIsNot() = withSites { service ->
        app.model.changeRules { it.toggledTimed(x) }
        window(chrome)
        assertNull(shown())
        SiteService.show(chrome, x)
        assertEquals(x, shown()?.getStringExtra("pkg"))
        app.model.startSession(x, 300)
        pass(3)
        SiteService.show(chrome, null)
        pass(10)
        assertNull("time is up, but on another page", shown())
        SiteService.show(chrome, x)
        assertEquals(x, shown()?.getStringExtra("pkg"))
        assertEquals(3, app.model.usage.of(x).minutes)

        // Leaving empties the tab and goes home, or the browser could not be used for anything else.
        assertTrue(leaveInside(x))
        assertTrue(leavingInside)
        val blank = shown()
        assertEquals(chrome, blank?.`package`)
        assertEquals("about:blank", blank?.dataString)
        pass(1)
        assertFalse(leavingInside)
        assertEquals(listOf(AccessibilityService.GLOBAL_ACTION_HOME), shadowOf(service).globalActionsPerformed)
        assertNull(SiteService.keyFor(chrome))
        assertFalse(leaveInside(x))
        window(chrome)
        assertNull(shown())
    }

    @Test fun aTabLeftOpenOnAWebsiteDoesNotHoldTheBrowser() = withSites { service ->
        app.model.changeRules { it.toggledTimed(x) }
        window(chrome); SiteService.show(chrome, x); shown()
        app.model.startSession(x, 300)
        pass(1)
        window(app.packageName, MainActivity::class.java.name)
        pass(5)
        window(chrome)
        assertNull("first a look at what is open now", shown())
        ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS)
        val intent = shown()
        assertEquals(x, intent?.getStringExtra("pkg"))
        assertEquals("a new visit, not the end of the old one", "ask", intent?.getStringExtra("kind"))
        // Saying no leaves the browser usable, on an empty tab.
        assertTrue(leaveInside(x, home = false))
        assertEquals("about:blank", shown()?.dataString)
        pass(1)
        assertTrue(shadowOf(service).globalActionsPerformed.isEmpty())
        assertNull(shown())
    }

    private fun millis(ms: Long) = ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS)
    private fun other(pkg: String) = spyRoot().apply { packageName = pkg }
    private val back = AccessibilityService.GLOBAL_ACTION_BACK

    @Test fun sayingNoToALinkLeadsBackToTheAppItWasIn() = withSites { service ->
        val screen = shadowOf(service)
        app.model.changeRules { it.toggledTimed(x) }
        // An old tab that was left on the website makes no difference.
        window(chrome); SiteService.show(chrome, x); shown()
        window("com.bank")
        window(chrome); SiteService.show(chrome, x)
        assertEquals("ask", shown()?.getStringExtra("kind"))
        assertTrue(leaveInside(x, home = false))
        // The question is still in the way at first, and Back is not for it.
        screen.setRootInActiveWindow(other(app.packageName))
        millis(450)
        assertTrue(screen.globalActionsPerformed.isEmpty())
        // Then there is an earlier page of the same website, and then the app.
        screen.setRootInActiveWindow(page("x.com/home"))
        millis(700)
        assertEquals(listOf(back), screen.globalActionsPerformed)
        millis(700)
        assertEquals(listOf(back, back), screen.globalActionsPerformed)
        assertTrue(leavingInside)
        screen.setRootInActiveWindow(other("com.bank"))
        window("com.bank")
        millis(700)
        assertFalse(leavingInside)
        pass(1)
        assertEquals("the app itself is not sent back", listOf(back, back), screen.globalActionsPerformed)
        assertNull("no empty tab, no question", shown())
    }

    @Test fun sayingNoLeadsBackToThePageBefore() = withSites { service ->
        val screen = shadowOf(service)
        val look = SiteService::class.java.getDeclaredMethod("lookInto", AccessibilityNodeInfo::class.java, String::class.java).apply { isAccessible = true }
        app.model.changeRules { it.toggledTimed(x) }
        window(app.packageName, MainActivity::class.java.name)
        window(chrome)
        look.invoke(service, page("google.com/search"), chrome)
        look.invoke(service, page("x.com/home"), chrome)
        assertEquals(x, shown()?.getStringExtra("pkg"))
        assertTrue(leaveInside(x, home = false))
        screen.setRootInActiveWindow(page("x.com/home"))
        millis(450)
        screen.setRootInActiveWindow(page("google.com/search"))
        pass(1)
        assertEquals(listOf(back), screen.globalActionsPerformed)
        assertFalse(leavingInside)
        assertNull(shown())
    }

    @Test fun aWebsiteThatBackDoesNotLeaveGivesWayToAnEmptyTab() = withSites { service ->
        app.model.changeRules { it.toggledTimed(x) }
        window("com.bank")
        window(chrome); SiteService.show(chrome, x); shown()
        shadowOf(service).setRootInActiveWindow(page("x.com/home"))
        assertTrue(leaveInside(x, home = false))
        pass(1)
        assertEquals(listOf(back, back, back), shadowOf(service).globalActionsPerformed)
        assertEquals("about:blank", shown()?.dataString)
        assertFalse(leavingInside)
    }

    @Test fun aLinkThatOpensAnotherTabIsNotTakenForTheWebsite() = withSites {
        app.model.changeRules { it.toggledTimed(x) }
        window(chrome); SiteService.show(chrome, x); shown()
        window("com.bank")
        window(chrome)
        // What the service reads once the new tab is there.
        SiteService.show(chrome, null)
        pass(1)
        assertNull(shown())
    }

    /** What Chrome shows, as far as the service looks at it. */
    private fun page(address: String?, view: String = "url_bar", focused: Boolean = false): AccessibilityNodeInfo {
        val bar = AccessibilityNodeInfo.obtain().apply {
            viewIdResourceName = "$chrome:id/$view"; text = address; isFocused = focused; isVisibleToUser = true
        }
        val root = spyRoot(bar)
        root.packageName = chrome
        return root
    }

    /** Robolectric has no search by view id, so the window answers for itself. */
    private fun spyRoot(vararg bars: AccessibilityNodeInfo) = object : AccessibilityNodeInfo() {
        override fun findAccessibilityNodeInfosByViewId(id: String) = bars.filter { it.viewIdResourceName == id }
    }

    @Test fun theAddressBarTellsWhichWebsiteIsOpen() = withSites { service ->
        val look = SiteService::class.java.getDeclaredMethod("lookInto", AccessibilityNodeInfo::class.java, String::class.java).apply { isAccessible = true }
        fun see(root: AccessibilityNodeInfo): String? { look.invoke(service, root, chrome); return SiteService.keyFor(chrome) }
        val watches = SiteService::class.java.getDeclaredMethod("watches", String::class.java).apply { isAccessible = true }
        assertEquals("nothing to look for", false, watches.invoke(service, chrome))
        app.model.changeRules { it.withBudget(x, 10) }
        assertEquals(true, watches.invoke(service, chrome))
        assertEquals(false, watches.invoke(service, "com.bank"))
        assertNull(see(page("wikipedia.org/wiki/X")))
        assertEquals(x, see(page("x.com/home")))
        assertEquals("scrolled away", x, see(page(null, "something_else")))
        assertEquals("only typing", x, see(page("wikipedia.org", focused = true)))
        assertNull("a new tab", see(page(null, "search_box_text")))
        assertEquals(x, see(page("mobile.twitter.com")))
        assertNull(see(page("news.example.org")))
    }

    @Test fun anInstalledWebsiteNeedsNoLookIntoTheBrowser() {
        val web = "org.chromium.webapk.a1"
        val main = "org.chromium.webapk.shell_apk.h2o.H2OOpaqueMainActivity"
        val task = "org.chromium.chrome.browser.webapps.SameTaskWebApkActivity"
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(web, main))
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(chrome, task))
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(chrome, "$chrome.Main"))
        val entries = LauncherModel::class.java.getDeclaredField("entries").apply { isAccessible = true }
        entries.set(app.model, listOf(AppEntry(web, main, 0, "X", site = "x.com"), AppEntry(chrome, "$chrome.Main", 0, "Chrome")))
        app.model.changeRules { it.toggledTimed(x) }
        window(web, main)
        assertEquals(x, shown()?.getStringExtra("pkg"))
        app.model.startSession(x, 300)
        window(chrome, task)
        assertNull(shown())
        pass(5)
        assertEquals("timeUp", shown()?.getStringExtra("kind"))
        assertEquals(5, app.model.usage.of(x).minutes)
        // The same browser, as a browser.
        window(chrome)
        assertNull(shown())
    }

    @Test fun anAppClosesItselfOnlyWhenItsTimeRunsOutInFront() {
        app.model.changeRules { it.copy(autoClose = true) }
        val done = shadowOf(controller.get()).globalActionsPerformed
        app.model.startSession(insta, 300)
        window(insta)
        pass(5)
        val home = shown()
        assertEquals("no card", setOf(Intent.CATEGORY_HOME), home?.categories)
        assertTrue("or the video would float", home!!.flags and Intent.FLAG_ACTIVITY_NO_USER_ACTION != 0)
        assertTrue("the home button counts as leaving", done.isEmpty())
        window("com.bank")
        window(insta)
        assertPrompt(timeUp = true)
        assertNull("opened again on purpose", shown())
    }

    @Test fun aBlockEndsTheTimeThatWasGiven() {
        app.model.startSession(insta, 3600)
        window(insta)
        assertNull(shown())
        app.model.changeRules { it.withBlock(setOf(insta), System.currentTimeMillis() + 48 * 3_600_000L) }
        val intent = shown()
        assertEquals("closed", intent?.getStringExtra("kind"))
        assertTrue(intent!!.getLongExtra("far", -1) > System.currentTimeMillis())
    }

    private fun overlays() = org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowWindowManagerImpl>(
        controller.get().getSystemService(android.view.WindowManager::class.java)).views

    @Test fun shortMessagesStandInTheMiddleAndGoByThemselves() {
        fun message() = overlays().filterIsInstance<android.widget.TextView>().singleOrNull()
        app.model.changeRules { it.copy(autoClose = true) }
        app.model.startSession(insta, 300)
        window(insta)
        assertNull(message())
        pass(4)
        val place = message()?.layoutParams as android.view.WindowManager.LayoutParams
        assertEquals("1 minute left", message()?.text.toString())
        assertEquals(android.view.Gravity.CENTER, place.gravity)
        assertTrue(place.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        ShadowLooper.idleMainLooper(4, java.util.concurrent.TimeUnit.SECONDS)
        assertNull(message())
        ShadowLooper.idleMainLooper(56, java.util.concurrent.TimeUnit.SECONDS)
        assertTrue(message()?.text.toString().startsWith("Time’s up for"))
        ShadowLooper.idleMainLooper(4, java.util.concurrent.TimeUnit.SECONDS)
        assertNull(message())
    }

    @Test fun theLineIsOnlyThereWhileTimeRuns() {
        fun lines() = overlays().size
        window(insta); shown()
        assertEquals(0, lines())
        app.model.startSession(insta, 300)
        assertEquals(1, lines())
        window("com.bank")
        assertEquals(0, lines())
        window(insta)
        assertEquals(1, lines())
        app.model.update { it.copy(timeLine = false) }
        window(insta)
        assertEquals(0, lines())
        app.model.update { it.copy(timeLine = true) }
        window(insta)
        pass(5)
        assertEquals(0, lines())
    }

    @Test fun delayedSessionStopsAfterThirtySeconds() {
        window(insta)
        assertEquals("ask", shown()?.getStringExtra("kind"))
        app.model.startSession(insta, 30)
        pass(1)
        assertPrompt(timeUp = true)
    }

    @Test fun mandatoryBreakSurvivesLeavingAndReopening() {
        app.model.changeRules { it.copy(block = true) }
        app.model.startSession(insta, 30)
        window(insta)
        pass(1)
        assertEquals("blocked", shown()?.getStringExtra("kind"))
        window("com.bank")
        window(insta)
        assertEquals("blocked", shown()?.getStringExtra("kind"))
        pass(15)
        window(insta)
        assertPrompt(timeUp = false)
    }

    @Test fun alwaysClosedNamesNoTime() {
        app.model.changeRules { it.toggledTimed(insta).withBudget(insta, 0) }
        window(insta)
        val intent = shown()
        assertEquals("closed", intent?.getStringExtra("kind"))
        assertEquals(-1, intent?.getIntExtra("until", 0))
    }

    /** Many apps open a second screen by themselves a moment after the first, right over the question. */
    @Test fun anAppThatComesBackOverTheQuestionIsAskedAgain() {
        val pause = Robolectric.buildActivity(PauseActivity::class.java, Intent().putExtra("pkg", insta).putExtra("kind", "ask")).setup()
        try {
            window(insta)
            assertNull("the question is still in front", shown())
            // Split screen: still resumed, but the app beside it is the one in use.
            pause.topActivityResumed(false)
            window(insta)
            assertPrompt(timeUp = false)
            pause.topActivityResumed(true)
            window(insta)
            assertNull(shown())
            pause.pause()
            window(insta)
            assertPrompt(timeUp = false)
        } finally {
            pause.stop().destroy()
        }
    }

    /** Any app can post a notification, so a broken one must not take the home screen down. Newer Android versions unpack it more carefully. */
    @Config(sdk = [31])
    @Test fun aBrokenNotificationDoesNotCrashPlain() {
        app.model.update { it.copy(dots = true, quiet = it.quiet.copy(on = true)) }
        val listener = Robolectric.buildService(QuietService::class.java).create()
        try {
            listener.get().onListenerConnected()
            val notification = Notification()
            notification.extras = broken()
            @Suppress("DEPRECATION")
            val sbn = StatusBarNotification("com.bad", "com.bad", 1, null, 10_001, 0, 0, notification, Process.myUserHandle(), 0)
            listener.get().onNotificationPosted(sbn, noRanking())
            assertEquals("", QuietService.note(sbn).title)
        } finally {
            listener.get().onListenerDisconnected()
            listener.destroy()
        }
    }

    private fun noRanking() = ReflectionHelpers.callConstructor(
        NotificationListenerService.RankingMap::class.java,
        ReflectionHelpers.ClassParameter.from(
            Array<NotificationListenerService.Ranking>::class.java, emptyArray<NotificationListenerService.Ranking>(),
        ),
    )

    @Test fun dotsFollowWhatComesAndGoes() {
        val listener = Robolectric.buildService(QuietService::class.java).create()
        @Suppress("DEPRECATION")
        fun from(pkg: String, id: Int, flags: Int = 0) =
            StatusBarNotification(pkg, pkg, id, null, 10_001, 0, 0, Notification().also { it.flags = flags }, Process.myUserHandle(), 0)
        fun post(sbn: StatusBarNotification) = listener.get().onNotificationPosted(sbn, noRanking())
        try {
            listener.get().onListenerConnected()
            post(from("com.mail", 1))
            assertEquals("dots are off", emptySet<String>(), app.model.waiting.value)
            app.model.update { it.copy(dots = true) }
            ShadowLooper.idleMainLooper()
            post(from("com.mail", 1))
            post(from("com.mail", 2))
            post(from("com.music", 3, Notification.FLAG_ONGOING_EVENT))
            post(from("com.chat", 4, Notification.FLAG_GROUP_SUMMARY))
            assertEquals(setOf("com.mail"), app.model.waiting.value)
            listener.get().onNotificationRemoved(from("com.mail", 1))
            assertEquals(setOf("com.mail"), app.model.waiting.value)
            listener.get().onNotificationRemoved(from("com.mail", 2))
            assertEquals(emptySet<String>(), app.model.waiting.value)
            post(from("com.mail", 5))
            app.model.update { it.copy(dots = false) }
            ShadowLooper.idleMainLooper()
            assertEquals(emptySet<String>(), app.model.waiting.value)
        } finally {
            listener.get().onListenerDisconnected()
            listener.destroy()
        }
    }

    @Suppress("DEPRECATION")
    private fun posted(pkg: String, build: Notification.Builder.() -> Unit = {}) = StatusBarNotification(
        pkg, pkg, 1, null, 10_001, 0, 0, Notification.Builder(app, "c").apply(build).build(), Process.myUserHandle(), 0,
    )

    @Test fun thePhoneAppNeverWaitsHoweverItsNotificationsAreMarked() {
        val listener = Robolectric.buildService(QuietService::class.java).create()
        val quiet = Quiet(on = true, times = listOf(8 * 60), others = Arrival.Later)
        val noon = LocalDateTime.of(2026, 12, 25, 12, 0)
        assertEquals(Verdict.Pass, listener.get().verdict(posted("com.android.phone"), quiet, noon))
        assertEquals(Verdict.Pass, listener.get().verdict(posted("com.samsung.android.cellbroadcastreceiver"), quiet, noon))
        assertTrue(listener.get().verdict(posted("com.mail"), quiet, noon) is Verdict.Hold)
        val hidden = Resources.getSystem().getString(Resources.getSystem().getIdentifier("redacted_notification_message", "string", "android"))
        assertEquals("a code Android hid", Verdict.Pass, listener.get().verdict(posted("com.mail") { setContentText(hidden) }, quiet, noon))
        listener.destroy()
    }

    @Test fun silentNotificationsAreRecognised() {
        with(QuietService) {
            assertFalse(posted("a").notification.isMarkedSilent())
            assertFalse(posted("a") { setGroup("chat").setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY) }.notification.isMarkedSilent())
            assertTrue(NotificationCompat.Builder(app, "c").setSmallIcon(R.drawable.ic_phone).setSilent(true).build().isMarkedSilent())
        }
    }

    /** Samsung's side panel belongs to an app Plain cannot see, and lies over the app in use. */
    @Test fun smallWindowsOfHiddenAppsLeaveTheAppInFront() {
        app.model.startSession(insta, 300)
        window(insta)
        window("com.samsung.panel", "com.samsung.panel.EdgePanel")
        pass(5)
        assertPrompt(timeUp = true)
    }

    @Test fun nonsenseSentToTheAddPageJustClosesIt() {
        val intent = Intent("android.content.pm.action.CONFIRM_PIN_SHORTCUT").putExtra("android.content.pm.extra.PIN_ITEM_REQUEST", "nonsense")
        for (sent in listOf(intent, Intent())) {
            val page = Robolectric.buildActivity(PinActivity::class.java, sent).create()
            assertEquals(true, page.get().isFinishing)
            page.destroy()
        }
    }

    /** As it arrives from another process: packed, and with something inside that cannot be unpacked. */
    private fun broken(): Bundle {
        val parcel = Parcel.obtain()
        parcel.writeBundle(Bundle().apply { putParcelable(Notification.EXTRA_TITLE, Unreadable()) })
        parcel.setDataPosition(0)
        return parcel.readBundle(javaClass.classLoader)!!
    }

    class Unreadable : Parcelable {
        override fun describeContents() = 0
        override fun writeToParcel(dest: Parcel, flags: Int) = Unit

        companion object {
            @Suppress("unused")
            @JvmField val CREATOR = object : Parcelable.Creator<Unreadable> {
                override fun createFromParcel(source: Parcel): Unreadable = throw BadParcelableException("made to fail")
                override fun newArray(size: Int) = arrayOfNulls<Unreadable>(size)
            }
        }
    }

    /** Android limits the service to these apps, so the two lists must agree. */
    @Test fun theShortVideoServiceIsLimitedToItsApps() {
        val xml = app.resources.getXml(R.xml.shorts_service)
        while (xml.next() != org.xmlpull.v1.XmlPullParser.START_TAG) Unit
        val names = xml.getAttributeValue("http://schemas.android.com/apk/res/android", "packageNames")
        assertEquals(Feed.entries.map { it.pkg }, names.split(','))
    }

    @Test fun theWebsiteServiceIsLimitedToBrowsers() {
        val xml = app.resources.getXml(R.xml.sites_service)
        while (xml.next() != org.xmlpull.v1.XmlPullParser.START_TAG) Unit
        val names = xml.getAttributeValue("http://schemas.android.com/apk/res/android", "packageNames")
        assertEquals(Browser.entries.map { it.pkg }, names.split(','))
    }
}
