package app.plain

import app.plain.core.AppEntry
import app.plain.core.Browser
import app.plain.core.Hours
import app.plain.core.Limits
import app.plain.core.Prefs
import app.plain.core.Prompt
import app.plain.core.Rules
import app.plain.core.SessionTracker
import app.plain.core.Site
import app.plain.core.UsageLog
import app.plain.core.buildCatalog
import app.plain.ui.blockEnd
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Blocks for a while, names for hours, and websites. */
class BlockTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val day = 24 * hour
    private val at = LocalDateTime.parse("2026-12-26T10:00")
    private val now = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val x = Site.key("x.com")

    private fun opening(pkg: String, rules: Rules, at: LocalDateTime = this.at, exempt: Set<String> = emptySet()) =
        SessionTracker().opening(pkg, 0, Limits(rules, exempt, at))

    @Test fun aBlockHoldsUntilItsEnd() {
        val rules = Rules().withBlock(setOf("ig", "tel"), now + 4 * hour)
        assertEquals(Prompt.Closed("ig", 14 * 60), opening("ig", rules))
        assertNull(opening("ig", rules, at.plusHours(4)))
        assertNull(opening("other", rules))
        assertNull("the phone itself always opens", opening("tel", rules, exempt = setOf("tel")))
        // Further away than tomorrow morning, the time alone would be misleading.
        val week = Rules().withBlock(setOf("ig"), now + 7 * day)
        assertEquals(Prompt.Closed("ig", 10 * 60, now + 7 * day), opening("ig", week))
    }

    @Test fun theLaterOfHoursAndBlockCounts() {
        val lunch = Hours("l", start = 9 * 60, end = 13 * 60, apps = setOf("ig"))
        assertEquals(13 * 60, (opening("ig", Rules(hours = listOf(lunch)).withBlock(setOf("ig"), now + hour)) as Prompt.Closed).until)
        assertEquals(15 * 60, (opening("ig", Rules(hours = listOf(lunch)).withBlock(setOf("ig"), now + 5 * hour)) as Prompt.Closed).until)
    }

    @Test fun aShorterBlockNeverCutsALongerOne() {
        val rules = Rules().withBlock(setOf("ig"), now + 7 * day).withBlock(setOf("ig", "tt"), now + hour)
        assertEquals(mapOf("ig" to now + 7 * day, "tt" to now + hour), rules.blockedUntil)
        assertEquals(now + hour, rules.blockEnd(setOf("ig", "tt"), now))
        assertNull("one of them is open", rules.blockEnd(setOf("ig", "yt"), now))
        assertNull(rules.blockEnd(setOf("tt"), now + hour))
    }

    @Test fun blocksEndAloneAndNoWrongClockMakesThemLonger() {
        val p = Prefs().withRules(now) { it.withBlock(setOf("ig"), now + hour) }
        assertEquals(p, p.settled(now + hour - 1))
        assertTrue(p.settled(now + hour).rules.limited.isEmpty())
        val wrong = Prefs(blockedUntil = mapOf("ig" to now + 9_000 * day)).settled(now)
        assertEquals(now + 7 * day, wrong.blockedUntil["ig"])
    }

    @Test fun takingABlockBackIsLooseningAndItsEndIsNot() {
        val p = Prefs(slowToLoosen = true).withRules(now) { it.withBlock(setOf("ig"), now + 3 * day) }
        assertNull(p.wanted)
        val undone = p.withRules(now) { it.withoutBlock(setOf("ig")) }
        assertEquals(now + 3 * day, undone.blockedUntil["ig"])
        assertTrue(undone.settled(now + day).blockedUntil.isEmpty())
        // Long over: changing something else must not wait because of it.
        val later = p.withRules(now + 4 * day) { it.withBudget("yt", 10) }
        assertNull(later.wanted)
        assertTrue(later.blockedUntil.isEmpty())
        assertNull(p.withRules(now) { it.copy(autoClose = true) }.wanted)
        assertTrue(p.copy(autoClose = true).withRules(now) { it.copy(autoClose = false) }.autoClose)
    }

    @Test fun takingBackABlockOfAllLeavesALongerOne() {
        val rules = Rules().withBlock(setOf("ig"), now + 3 * day).withBlock(setOf("ig", "tt", "yt"), now + hour)
        assertEquals(mapOf("ig" to now + 3 * day), rules.withoutBlock(setOf("ig", "tt", "yt")).blockedUntil)
        assertTrue(rules.withoutBlock(setOf("ig")).withoutBlock(setOf("tt", "yt")).blockedUntil.isEmpty())
        assertEquals(rules, rules.withoutBlock(setOf("other")))
    }

    @Test fun aNameChangesNothingElse() {
        val hours = Hours("n", apps = setOf("ig"))
        val p = Prefs(hours = listOf(hours), slowToLoosen = true).withRules(now) { it.withHours(hours.copy(name = "Sleep")) }
        assertNull(p.wanted)
        assertEquals("Sleep", p.hours.single().name)
    }

    @Test fun extraTimeStillOpensABlockedApp() {
        val limits = Limits(Rules().withBlock(setOf("ig"), now + day), at = at)
        val t = SessionTracker().apply { onForeground("ig", 0) }
        t.start("ig", 0, 5)
        assertNull(t.prompt(0, limits))
        assertEquals(5 * minute to 5 * minute, t.running(0))
        assertEquals(minute to 5 * minute, t.running(4 * minute))
        assertTrue(t.prompt(5 * minute, limits) is Prompt.Closed)
        assertNull(t.running(5 * minute))
        t.start("ig", 5 * minute, 5)
        t.stop("ig")
        assertTrue(t.prompt(5 * minute, limits) is Prompt.Closed)
    }

    // ---- Websites ----

    @Test fun addressesAreReadAsBrowsersShowThem() {
        for (text in listOf("x.com", "x.com/home", "https://x.com/home?a=b.c", "www.x.com", "\u200ex.com", "mobile.twitter.com/someone", "X.com:443", "x.com#top"))
            assertEquals(text, "x.com", Site.host(text))
        assertEquals("old.reddit.com", Site.host("old.reddit.com/r/all"))
        for (text in listOf(null, "", "Search or type URL", "cats", "about:blank", "chrome://newtab", "file:///x.com", "how is x.com", "192.168.1.1", "-x-.com", "x.com:abc"))
            assertNull(text, Site.host(text))
        assertEquals(listOf("reddit.com", "x.com", "bbc.co.uk", null, null), listOf("Reddit", "x", "www.bbc.co.uk", "", "two words").map(Site::typed))
    }

    @Test fun aSiteIsNotMistakenForOneThatOnlySoundsLikeIt() {
        val keys = setOf(x, Site.key("reddit.com"), "com.bank")
        assertEquals(x, Site.match("x.com", keys))
        assertEquals(x, Site.match("ads.x.com", keys))
        assertNull(Site.match("netflix.com", keys))
        assertNull(Site.match("x.com.evil.org", keys))
        assertEquals("the closer one", Site.key("old.reddit.com"), Site.match("old.reddit.com", keys + Site.key("old.reddit.com")))
        for (browser in Browser.entries) assertTrue(browser.bars.isNotEmpty())
    }

    @Test fun aSiteHasLimitsOfItsOwnInsideABrowserWithIts() {
        val chrome = "com.android.chrome"
        val t = SessionTracker()
        t.onForeground(x, 0, chrome)
        assertEquals(Prompt.Ask(x), t.prompt(0, Limits(Rules(timed = setOf(x)))))
        assertEquals("a block on the browser holds there too", chrome, t.prompt(0, Limits(Rules().withBlock(setOf(chrome), now + hour), at = at))?.pkg)
        t.onForeground(chrome, 0)
        assertNull(t.prompt(0, Limits(Rules(timed = setOf(x)))))

        val log = UsageLog()
        log.onFront(chrome, 0, "2026-12-26")
        log.onFront(x, 2 * minute, "2026-12-26", owner = chrome)
        log.onFront(chrome, 5 * minute, "2026-12-26")
        log.settle(6 * minute, "2026-12-26")
        assertEquals(1, log.of(chrome).opens)
        assertEquals(3, log.of(x).minutes)
        assertEquals(3, log.of(chrome).minutes)
    }

    @Test fun anInstalledWebsiteSharesItsLimitsWithTheTab() {
        val app = AppEntry("org.chromium.webapk.a1", "org.chromium.webapk.shell_apk.h2o.H2OOpaqueMainActivity", 0, "X", site = "x.com")
        assertTrue(app.isWebApp)
        assertFalse(entry("Chrome").isWebApp)
        assertEquals(x, app.place)
        val with = buildCatalog(listOf(app, entry("Chrome")), Prefs())
        assertEquals("X", with.nameFor(x))
        assertTrue("it has a row already", with.sites(setOf(x)).isEmpty())
        val without = buildCatalog(listOf(entry("Chrome")), Prefs())
        assertEquals("x.com", without.nameFor(x))
        assertEquals(listOf("x.com"), without.sites(setOf(x, "com.bank")).map { it.name })
        // Limits that were set before Plain knew which site it is.
        val old = Prefs(timed = setOf(app.pkg), budgets = mapOf(app.pkg to 20), hours = listOf(Hours("n", apps = setOf(app.pkg))), lastMinutes = mapOf(app.pkg to 5))
        val p = old.moved(app.pkg, x)
        assertEquals(setOf(x), p.rules.limited)
        assertEquals(20, p.rules.budget(x))
        assertEquals(mapOf(x to 5), p.lastMinutes)
        assertEquals(p, p.moved(app.pkg, x))
    }
}
