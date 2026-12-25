package app.plain

import androidx.test.core.app.ApplicationProvider
import app.plain.core.Mode
import app.plain.core.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ModelTest {
    private val model get() = ApplicationProvider.getApplicationContext<PlainApp>().model

    @Test fun settingsFromTheFirstVersionsStillLoad() {
        val old = """{"favourites":["com.a/A@0","com.b/B@0"],"renamed":{"com.a/A@0":"Mail"},"timed":["com.b"],
            "lastMinutes":{"com.b":20},"pauseSeconds":5,"snow":"December","gone":1,"actions":{"SwipeUp":{"act":"Camera"}}}"""
        assertTrue(model.import(old))
        val p = model.prefs.value
        assertEquals(listOf("com.a/A@0", "com.b/B@0"), p.favourites)
        assertEquals(setOf("com.b"), p.rules.timed)
        assertEquals(5, p.rules.pauseSeconds)
        assertTrue(p.modes.isEmpty() && p.budgets.isEmpty() && !p.quiet.on)
    }

    @Test fun aBackupBringsEverythingBack() {
        model.update { it.copy(favourites = listOf("x"), statusBar = true) }
        model.changeRules { it.withBudget("com.b", 15).withMode(Mode("work", "Work", closed = setOf("com.c"))) }
        val saved = model.export()
        val before = model.prefs.value
        model.update { Prefs() }
        assertTrue(model.import(saved))
        assertEquals(before, model.prefs.value)
    }

    @Test fun otherFilesAreRefusedAndChangeNothing() {
        model.update { it.copy(statusBar = true) }
        for (text in listOf("", "hello", "[1,2]", "{\"favourites\":7}")) assertFalse(text, model.import(text))
        assertTrue(model.prefs.value.statusBar)
    }

    @Test fun aBackupIsNoWayAroundSlowLimits() {
        model.changeRules { it.copy(slowToLoosen = true).withBudget("com.b", 5) }
        assertTrue(model.import("{}"))
        assertEquals(5, model.prefs.value.rules.budgets["com.b"])
        assertNull(model.prefs.value.chosen.budgets["com.b"])
    }

    @Test fun aSlowModeRunsUntilItsEnd() {
        model.changeRules { it.copy(slowToLoosen = true).withMode(Mode("work", "Work", closed = setOf("com.c"))) }
        assertTrue(model.startMode("work", System.currentTimeMillis() + 60_000))
        assertFalse(model.endMode())
        assertEquals("work", model.mode.value?.mode?.id)
    }
}
