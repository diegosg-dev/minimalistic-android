package app.plain

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import androidx.test.core.app.ApplicationProvider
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
        app.model.update { it.toggledTimed(insta) }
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
        assertEquals(timeUp, intent?.getBooleanExtra("timeUp", !timeUp))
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

    @Test fun untimedAppsAreLeftAlone() {
        window("com.bank")
        assertNull(shown())
    }
}
