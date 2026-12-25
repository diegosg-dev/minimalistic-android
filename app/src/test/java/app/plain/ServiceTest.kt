package app.plain

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.content.ComponentName
import android.content.Intent
import android.content.res.Resources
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

    @After fun tearDown() { controller.destroy() }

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

    @Test fun staysOutOfTheWayAfterLeaving() {
        app.model.startSession(insta, 300)
        window(insta)
        window("com.bank")
        pass(10)
        assertNull(shown())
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
}
