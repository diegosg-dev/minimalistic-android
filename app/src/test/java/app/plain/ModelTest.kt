package app.plain

import androidx.test.core.app.ApplicationProvider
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
        assertTrue(p.budgets.isEmpty() && !p.quiet.on)
    }

    /** Before there was one wait for all, each app had its own, and its own break. */
    @Test fun waitsAndBreaksOfSingleAppsCarryOver() {
        val old = """{"timed":["a"],"waits":{"b":20,"a":5},"breaks":{"b":30},"pauseSeconds":15,"wantedAt":9999999999999,"slowToLoosen":true,
            "wanted":{"timed":[],"waits":{"b":5},"breaks":{},"pauseSeconds":0}}"""
        val p = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(app.plain.data.PrefsFormat, old)
        assertEquals(setOf("a", "b"), p.rules.timed)
        assertTrue(p.rules.block)
        assertEquals(setOf("b"), p.chosen.timed)
        assertFalse(p.chosen.block)
    }

    @Test fun aBackupBringsEverythingBack() {
        model.update { it.copy(favourites = listOf("x"), statusBar = true) }
        model.changeRules { it.withBudget("com.b", 15) }
        val saved = model.export()
        val before = model.prefs.value
        model.update { Prefs() }
        assertTrue(model.import(saved))
        assertEquals(before, model.prefs.value)
    }

    @Test fun otherFilesAreRefusedAndChangeNothing() {
        model.update { it.copy(statusBar = true) }
        for (text in listOf("", "hello", "[1,2]", "{}", "{\"name\":\"other\",\"version\":1}", "{\"favourites\":7}")) assertFalse(text, model.import(text))
        assertTrue(model.prefs.value.statusBar)
    }

    @Test fun aBackupIsNoWayAroundSlowLimits() {
        model.changeRules { it.copy(slowToLoosen = true).withBudget("com.b", 5) }
        assertTrue(model.import("""{"favourites":[]}"""))
        assertEquals(5, model.prefs.value.rules.budgets["com.b"])
        assertNull(model.prefs.value.chosen.budgets["com.b"])
    }

    /** Each of these would crash the page that shows it, or the home screen itself. */
    @Test fun aDamagedBackupIsPutRight() {
        val text = """{"favourites":["a","a"],"folders":[{"key":"f","name":"A","apps":["x","x"]},{"key":"f","name":"B"}],
            "hours":[{"key":"h","days":[0,1,9],"start":-5,"end":99999},{"key":"h"}],
            "quiet":{"times":[1200,-60,480,480]},"waits":[1],"breaks":{"a":"x"},"budgets":{"a":-3}}"""
        assertTrue(model.import(text))
        val p = model.prefs.value
        assertEquals(listOf("a"), p.favourites)
        assertEquals(listOf("x"), p.folders.single().apps)
        val hours = p.hours.single()
        assertEquals(setOf(1), hours.days)
        assertTrue(hours.start in 0 until 1440 && hours.end in 0 until 1440)
        assertEquals(listOf(480, 1200, 1380), p.quiet.times)
        assertFalse(p.block)
        assertTrue(p.budgets.values.all { it >= 0 })
    }

    @Test fun oldModeSettingsDoNotOverrideHomeOrBlockApps() {
        val old = """{"favourites":["mail"],"modes":[{"id":"work","name":"Work","home":["other"],"closed":["mail"]}],
            "run":{"id":"work"},"actions":{"SwipeRight":{"act":"Modes"}}}"""
        assertTrue(model.import(old))
        assertEquals(listOf("mail"), model.prefs.value.favourites)
        assertNull(model.promptBefore("mail"))
        assertFalse(model.export().contains("work"))
    }
}
