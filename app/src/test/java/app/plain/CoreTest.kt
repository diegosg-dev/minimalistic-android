package app.plain

import app.plain.core.Act
import app.plain.core.Action
import app.plain.core.AppEntry
import app.plain.core.Folder
import app.plain.core.Limits
import app.plain.core.Prefs
import app.plain.core.Prompt
import app.plain.core.Rules
import app.plain.core.SessionTracker
import app.plain.core.Spent
import app.plain.core.Trigger
import app.plain.core.UsageLog
import app.plain.core.buildCatalog
import app.plain.core.formatDate
import app.plain.core.search
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

fun entry(label: String, pkg: String = "p.${label.lowercase().replace(' ', '.')}", user: Long = 0) =
    AppEntry(pkg, "Main", user, label, work = user != 0L)

class CoreTest {
    private val labels = listOf("Google Maps", "Cámara", "Gmail", "ñandú", "1Password", "Amazon", "Émile", "WhatsApp", "Maps Go")
    private fun catalog(prefs: Prefs = Prefs()) = buildCatalog(labels.map { entry(it) }, prefs)
    private fun find(q: String, prefs: Prefs = Prefs()) = search(catalog(prefs).apps, q).map { it.name }

    @Test fun sortsIgnoringAccentsWithSymbolsLast() {
        assertEquals(
            listOf("Amazon", "Cámara", "Émile", "Gmail", "Google Maps", "Maps Go", "ñandú", "WhatsApp", "1Password"),
            catalog().apps.map { it.name },
        )
    }

    @Test fun searchRanksPrefixThenWordThenInitialsThenAnywhere() {
        assertEquals(listOf("Maps Go", "Google Maps"), find("map"))
        assertEquals(listOf("Google Maps"), find("gm").drop(1))
        assertEquals("Gmail", find("gm").first())
        assertEquals(listOf("WhatsApp"), find("sapp"))
        assertEquals(listOf("Cámara"), find("  CAMARA "))
        assertEquals(emptyList<String>(), find("zzz"))
        assertEquals(9, find("   ").size)
    }

    @Test fun renamedAppsAreFoundByBothNames() {
        val prefs = Prefs().renamed(entry("WhatsApp").id, " Chat ", "WhatsApp")
        assertEquals(listOf("Chat"), find("chat", prefs))
        assertEquals(listOf("Chat"), find("whats", prefs))
        assertTrue(prefs.renamed(entry("WhatsApp").id, "", "WhatsApp").renamed.isEmpty())
    }

    @Test fun hidingRemovesFromHomeAndList() {
        val id = entry("Gmail").id
        val hidden = Prefs().withFavourite(id).toggledHidden(id)
        assertFalse(catalog(hidden).apps.any { it.id == id })
        assertTrue(catalog(hidden).favourites.isEmpty())
        assertEquals(listOf(id), catalog(hidden).hidden.map { it.id })
        assertTrue(catalog(hidden.toggledHidden(id)).apps.any { it.id == id })
    }

    @Test fun missingFavouriteKeepsItsPlaceUntilItReturns() {
        val prefs = Prefs(favourites = listOf("gone/Main@0", entry("Gmail").id, entry("Amazon").id))
        assertEquals(listOf("Gmail", "Amazon"), catalog(prefs).favourites.map { it.name })
        val moved = prefs.reordered(listOf(entry("Amazon").id, entry("Gmail").id))
        assertEquals(3, moved.favourites.size)
        assertEquals(listOf("Amazon", "Gmail"), catalog(moved).favourites.map { it.name })
    }

    @Test fun dates() {
        fun en(d: Int) = formatDate(LocalDate.of(2026, 12, d), Locale.ENGLISH, "")
        assertEquals("Friday, 25th December", en(25))
        assertEquals("Tuesday, 1st December", en(1))
        assertEquals("Friday, 11th December", en(11))
        assertEquals("Tuesday, 22nd December", en(22))
        assertEquals("Viernes, 25 de diciembre", formatDate(LocalDate.of(2026, 12, 25), Locale.forLanguageTag("es-ES"), "EEEE, d 'de' MMMM"))
    }

    private val timed = Limits(Rules(timed = setOf("ig")))
    private val minute = 60_000L

    @Test fun asksOnceThenStaysQuietUntilTimeIsUp() {
        val t = SessionTracker()
        t.onForeground("ig", 0)
        assertEquals(Prompt.Ask("ig"), t.prompt(0, timed))
        t.start("ig", 0, 5)
        assertNull(t.prompt(1, timed))
        assertEquals(5 * minute - 1, t.nextCheck(1, timed))
        assertEquals(Prompt.TimeUp("ig"), t.prompt(5 * minute, timed))
        t.start("ig", 5 * minute, 1)
        assertNull(t.prompt(5 * minute + 1, timed))
    }

    @Test fun leavingAndReturningKeepsTheClockRunning() {
        val t = SessionTracker()
        t.onForeground("ig", 0); t.start("ig", 0, 5)
        t.onForeground("home", minute)
        assertNull(t.prompt(6 * minute, timed))
        assertNull(t.nextCheck(minute, timed))
        t.onForeground("ig", 2 * minute)
        assertNull(t.prompt(2 * minute, timed))
        t.onForeground("home", 3 * minute)
        t.onForeground("ig", 9 * minute)
        assertEquals(Prompt.Ask("ig"), t.prompt(9 * minute, timed))
    }

    @Test fun timeThatRanOutElsewhereStartsANewVisitAtOnce() {
        val t = SessionTracker()
        t.onForeground("ig", 0); t.start("ig", 0, 5)
        t.onForeground("home", 2 * minute)
        val justAfter = 5 * minute + 1_000
        assertEquals(Prompt.Ask("ig"), t.opening("ig", justAfter, timed))
        t.onForeground("ig", justAfter)
        assertEquals(Prompt.Ask("ig"), t.prompt(justAfter, timed))
        // The same with a dark screen: the app stays in front, but nobody is there.
        t.start("ig", 6 * minute, 5)
        assertNull(t.prompt(7 * minute, timed))
        t.leftAlone()
        assertEquals(Prompt.Ask("ig"), t.prompt(12 * minute, timed))
    }

    @Test fun timeThatRanOutInFrontIsNotForgottenByLeavingForAMoment() {
        val t = SessionTracker()
        t.onForeground("ig", 0); t.start("ig", 0, 5)
        assertEquals(Prompt.TimeUp("ig"), t.prompt(5 * minute, timed))
        t.onForeground("home", 5 * minute + 5_000)
        assertEquals(Prompt.TimeUp("ig"), t.opening("ig", 5 * minute + 10_000, timed))
        t.onForeground("ig", 5 * minute + 10_000)
        assertEquals(Prompt.TimeUp("ig"), t.prompt(5 * minute + 10_000, timed))
        t.onForeground("home", 5 * minute + 20_000)
        assertEquals(Prompt.Ask("ig"), t.opening("ig", 6 * minute + 1_000, timed))
    }

    @Test fun movingInsideAnExpiredAppDoesNotEscape() {
        val t = SessionTracker()
        t.onForeground("ig", 0); t.start("ig", 0, 1)
        t.onForeground("ig", 2 * minute)
        assertEquals(Prompt.TimeUp("ig"), t.prompt(2 * minute, timed))
    }

    @Test fun otherAppsAreNeverInterrupted() {
        val t = SessionTracker()
        t.onForeground("bank", 0)
        assertNull(t.prompt(0, timed))
        assertTrue(SessionTracker(mapOf("ig" to 100L)).isRunning("ig", 50))
    }

    @Test fun gesturesHaveDefaultsAndTheListIsNeverLost() {
        assertEquals(Act.Search, Prefs().action(Trigger.SwipeUp).act)
        assertEquals(Act.Apps, Prefs().action(Trigger.SwipeLeft).act)
        assertEquals(Act.None, Prefs().action(Trigger.SwipeRight).act)
        assertTrue(Prefs().canReachList)
        val none = Prefs().withAction(Trigger.SwipeUp, Action()).withAction(Trigger.SwipeLeft, Action()).withAction(Trigger.SwipeRight, Action())
        assertFalse(none.canReachList)
        val byDate = none.withAction(Trigger.TapDate, Action(Act.Apps))
        assertTrue(byDate.canReachList)
    }

    @Test fun foldersHoldAppsAndTakeOnePlaceOnHome() {
        val mail = entry("Gmail"); val chat = entry("Slack")
        var p = Prefs(favourites = listOf(mail.id, chat.id)).withFolder(Folder("f1", "Work"))
        val id = p.folders.single().id
        p = p.toggledInFolder(id, mail.id).toggledInFolder(id, "gone/app@0")
        assertEquals(listOf(chat.id, id), p.favourites)

        val catalog = buildCatalog(listOf(mail, chat), p)
        assertEquals(listOf("Slack", "Work"), catalog.favourites.map { it.name })
        // An app that was uninstalled is left out, and a folder is never mistaken for an app.
        assertEquals(listOf("Gmail"), catalog.find(id)?.inside?.map { it.name })
        assertEquals(2, catalog.packages.size)

        assertEquals("Office", p.changedFolder(id) { it.copy(name = "Office") }.folder(id)?.name)
        val without = p.withoutFolder(id)
        assertTrue(without.folders.isEmpty())
        assertEquals(listOf(chat.id), without.favourites)
    }

    @Test fun timeSpentAddsUpAndForgetsAfterAWeek() {
        val log = UsageLog()
        log.onFront("ig", 0, "2026-12-25")
        log.onFront(null, 8 * minute, "2026-12-25")
        log.onFront("ig", 30 * minute, "2026-12-25")
        log.onFront(null, 32 * minute, "2026-12-25")
        assertEquals(Spent(10 * minute, 10 * minute), log.spent("ig"))
        assertNull(log.spent("bank"))
        assertEquals(log.spent("ig"), UsageLog(log.today, log.past).spent("ig"))
        log.settle(33 * minute, "2026-12-31")
        assertEquals(Spent(0, 10 * minute), log.spent("ig"))
        log.settle(34 * minute, "2027-01-01")
        assertNull(log.spent("ig"))
    }

    @Test fun timeAcrossMidnightIsSplit() {
        val log = UsageLog()
        log.onFront("ig", 0, "2026-12-25")
        log.onFront(null, 10 * minute, "2026-12-26", sinceMidnight = 4 * minute)
        assertEquals(Spent(4 * minute, 10 * minute), log.spent("ig"))
    }

    /** Flying west, or changing the date, can bring back a day that already ended. */
    @Test fun aDayThatComesBackKeepsItsTime() {
        val log = UsageLog()
        log.onFront("ig", 0, "2026-12-25")
        log.onFront(null, 10 * minute, "2026-12-25")
        log.onFront("ig", 11 * minute, "2026-12-26")
        log.onFront(null, 13 * minute, "2026-12-26")
        log.settle(14 * minute, "2026-12-25")
        assertEquals(10, log.of("ig").minutes)
        assertEquals(listOf("2026-12-26"), log.past.map { it.date })
        log.settle(15 * minute, "2026-12-26")
        assertEquals(2, log.of("ig").minutes)
        assertEquals(listOf("2026-12-25"), log.past.map { it.date })
    }

    /** Asked for while the phone's date was wrong, looser limits would otherwise stay away for years. */
    @Test fun aWrongClockCannotPostponeLooserLimitsForEver() {
        val asked = Prefs(slowToLoosen = true, budgets = mapOf("ig" to 5)).withRules(1_000 * Prefs.LOOSEN_WAIT_MS) { it.withBudget("ig", null) }
        val back = asked.settled(0)
        assertEquals(Prefs.LOOSEN_WAIT_MS, back.wantedAt)
        assertTrue(back.settled(Prefs.LOOSEN_WAIT_MS).budgets.isEmpty())
    }
}
