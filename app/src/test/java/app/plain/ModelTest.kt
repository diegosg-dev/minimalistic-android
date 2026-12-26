package app.plain

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import app.plain.core.AppDay
import app.plain.core.AppEntry
import app.plain.core.Day
import app.plain.core.Prefs
import app.plain.data.LauncherModel
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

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

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun file(name: String) = File(context.noBackupFilesDir, name)
    private fun day(ago: Long, ms: Long) = Day(LocalDate.now().minusDays(ago).toString(), mapOf("ig" to AppDay(1, ms)))

    /** A model of its own whose file work only happens when [disk] is run. */
    private fun fresh(disk: ArrayDeque<Runnable> = ArrayDeque()) =
        LauncherModel(context, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), java.util.concurrent.Executor { disk.add(it) }.asCoroutineDispatcher())

    private fun ArrayDeque<Runnable>.run() { while (isNotEmpty()) removeFirst().run() }

    @Test fun pastDaysAreThereEvenBeforeTheyWereReadOnTheSide() {
        file("today.json").writeText(Json.encodeToString(Day.serializer(), day(1, 60_000)))
        file("past.json").writeText(Json.encodeToString(ListSerializer(Day.serializer()), listOf(day(3, 120_000), day(2, 180_000))))
        val disk = ArrayDeque<Runnable>()
        val model = fresh(disk)
        // The day ends while only a decision is being made. It has to reach the disk with the next save.
        model.countUsage()
        assertEquals(360_000L, model.spent("ig")?.week)
        model.onFront(null)
        disk.run()
        val saved = Json.decodeFromString(ListSerializer(Day.serializer()), file("past.json").readText())
        assertEquals(listOf(day(3, 0).date, day(2, 0).date, day(1, 0).date), saved.map { it.date })
        assertEquals(LocalDate.now().toString(), Json.decodeFromString(Day.serializer(), file("today.json").readText()).date)
    }

    @Test fun nothingIsWrittenWhenNothingWasCounted() {
        val disk = ArrayDeque<Runnable>()
        val model = fresh(disk)
        model.onFront("ig")
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMinutes(1))
        model.onFront(null)
        disk.run()
        assertTrue(SystemClock.elapsedRealtime() > 0 && file("today.json").delete())
        model.promptBefore("mail")
        model.settleUsage()
        disk.run()
        assertFalse(file("today.json").exists())
    }

    @Test fun theListKeepsUpWithEveryKindOfChange() {
        val apps = listOf("Mail", "Zoom", "Álbum").map { AppEntry("p.$it", "A", 0, it) }
        file("apps.json").writeText(Json.encodeToString(ListSerializer(AppEntry.serializer()), apps))
        val model = fresh()
        fun names() = model.catalog.value.apps.map { it.name }
        val zoom = apps[1].id
        assertEquals(listOf("Álbum", "Mail", "Zoom"), names())
        model.update { it.withFavourite(zoom) }
        assertEquals("Zoom", model.catalog.value.favourites.single().name)
        model.update { it.renamed(zoom, "Calls", "Zoom") }
        assertEquals(listOf("Álbum", "Calls", "Mail"), names())
        assertEquals("Calls", model.catalog.value.favourites.single().name)
        model.update { it.toggledHidden(zoom) }
        assertEquals(listOf("Álbum", "Mail"), names())
        assertEquals("Calls", model.catalog.value.hidden.single().name)
        model.update { Prefs() }
        assertEquals(listOf("Álbum", "Mail", "Zoom"), names())
    }
}
