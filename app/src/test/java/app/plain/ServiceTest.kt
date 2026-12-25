package app.plain

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import androidx.test.core.app.ApplicationProvider
import app.plain.core.Mode
import app.plain.service.PlainService
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadows.ShadowLooper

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
        app.model.startSession(insta, 5)
        PlainService.sessionChanged()
        pass(4)
        assertNull(shown())
        pass(1)
        assertPrompt(timeUp = true)
    }

    @Test fun staysOutOfTheWayAfterLeaving() {
        app.model.startSession(insta, 5)
        window(insta)
        window("com.bank")
        pass(10)
        assertNull(shown())
    }

    @Test fun keyboardsAndDialogsAreNotApps() {
        app.model.startSession(insta, 5)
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
        app.model.startSession(insta, 5, extra = true)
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

    @Test fun startingAModeClosesTheAppInFront() {
        app.model.changeRules { it.copy(timed = emptySet()).withMode(Mode("work", "Work", closed = setOf(insta))) }
        window(insta)
        assertNull(shown())
        app.model.startMode("work", null)
        val intent = shown()
        assertEquals("closed", intent?.getStringExtra("kind"))
        assertEquals("Work", intent?.getStringExtra("mode"))
        app.model.endMode()
        assertNull(shown())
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
        app.model.startSession(insta, 30)
        window(insta)
        pass(8)
        window("com.bank")
        pass(20)
        window(insta)
        assertEquals(8L, app.model.spent(insta)?.today?.div(60_000))
        assertEquals(20L, app.model.spent("com.bank")?.today?.div(60_000))
    }

    @Test fun aDarkScreenIsNotTimeSpent() {
        app.model.startSession(insta, 60)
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
}
