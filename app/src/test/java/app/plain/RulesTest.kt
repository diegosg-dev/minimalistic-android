package app.plain

import app.plain.core.Spent
import app.plain.core.Hours
import app.plain.core.Feed
import app.plain.core.AppDay
import app.plain.core.Arrival
import app.plain.core.Day
import app.plain.core.Limits
import app.plain.core.Note
import app.plain.core.Prefs
import app.plain.core.Prompt
import app.plain.core.Quiet
import app.plain.core.Rules
import app.plain.core.SessionTracker
import app.plain.core.UsageLog
import app.plain.core.Verdict
import app.plain.core.judge
import app.plain.core.looksLikeCode
import app.plain.core.msToNext
import app.plain.core.review
import app.plain.core.offerAfter
import app.plain.core.waitFor
import app.plain.core.Friction
import app.plain.core.Level
import app.plain.core.weekBack
import app.plain.core.strictestWith
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Limits, counting and deliveries: every decision, without Android. */
class RulesTest {
    private val minute = 60_000L
    private val day = 24 * 60 * minute
    private fun at(text: String) = LocalDateTime.parse(text)

    // ---- Slow to loosen ----

    @Test fun withoutSlowToLoosenEverythingChangesAtOnce() {
        val p = Prefs(timed = setOf("ig")).withRules(0) { it.toggledTimed("ig") }
        assertTrue(p.timed.isEmpty())
        assertNull(p.wanted)
    }

    @Test fun strictStartsNowAndLooseStartsTomorrow() {
        val p = Prefs(timed = setOf("ig"), budgets = mapOf("ig" to 30), slowToLoosen = true)
            .withRules(1_000) { it.toggledTimed("ig").withBudget("ig", 60).withBudget("yt", 15).copy(block = true) }
        assertEquals(setOf("ig"), p.timed)
        assertEquals(mapOf("ig" to 30, "yt" to 15), p.budgets)
        assertTrue(p.block)
        assertEquals(1_000 + day, p.wantedAt)
        assertEquals("settings show the choice", emptySet<String>(), p.chosen.timed)
        assertEquals(p, p.settled(day))
        val later = p.settled(1_000 + day)
        assertTrue(later.timed.isEmpty())
        assertEquals(60, later.budgets["ig"])
        assertNull(later.wanted)
    }

    @Test fun theSwitchItselfIsSlowToo() {
        val p = Prefs(slowToLoosen = true).withRules(0) { it.copy(slowToLoosen = false) }
        assertTrue(p.slowToLoosen)
        // Turning it off must not be a way to loosen the rest today.
        assertEquals(setOf("ig"), p.copy(timed = setOf("ig")).withRules(5) { it.copy(timed = emptySet()) }.timed)
        assertFalse(p.settled(day).slowToLoosen)
    }

    @Test fun onlyNewLooseningRestartsTheWait() {
        val first = Prefs(timed = setOf("ig", "yt"), slowToLoosen = true).withRules(0) { it.toggledTimed("ig") }
        val stricter = first.withRules(100) { it.withBudget("x", 10) }
        assertEquals(day, stricter.wantedAt)
        assertEquals(10, stricter.budgets["x"])
        assertEquals(200 + day, stricter.withRules(200) { it.toggledTimed("yt") }.wantedAt)
        assertNull("taking it back ends the wait", first.withRules(300) { it.toggledTimed("ig") }.wanted)
        assertEquals(setOf("ig", "yt"), first.withoutWanted().chosen.timed)
    }

    // ---- What stands in the way ----

    private fun prompt(rules: Rules, used: Long = 0, exempt: Set<String> = emptySet(), session: Long? = null) =
        SessionTracker(session?.let { mapOf("ig" to it) }.orEmpty()).opening("ig", 1_000, Limits(rules, exempt) { used })

    @Test fun strongestReasonFirstAndARunningSessionWins() {
        val rules = Rules(timed = setOf("ig"), budgets = mapOf("ig" to 10))
        assertEquals(Prompt.LimitUp("ig"), prompt(rules, used = 10 * minute))
        assertEquals(Prompt.Ask("ig"), prompt(rules, used = 9 * minute))
        assertEquals("ran out while nobody was there", Prompt.Ask("ig"), prompt(rules, session = 500))
        assertNull(prompt(rules, 10 * minute, session = 2_000))
        assertNull(prompt(rules, 10 * minute, exempt = setOf("ig")))
        assertNull(prompt(Rules()))
    }

    @Test fun extraTimeGetsSlower() {
        assertEquals("asking for more never makes the first wait longer", 10, waitFor(Prompt.Ask("x"), 9))
        assertEquals(listOf(10, 20, 30, 60, 60), listOf(0, 1, 2, 6, 40).map { waitFor(Prompt.TimeUp("x"), it) })
        assertEquals(15, waitFor(Prompt.LimitUp("x"), 0))
    }

    // ---- Counting ----

    @Test fun countsTimeInFrontAndRealOpenings() {
        val log = UsageLog()
        log.onFront("ig", 0, "d1")
        log.onFront(null, 2 * minute, "d1", paused = true) // screen off
        log.onFront("ig", 60 * minute, "d1")
        log.onFront(null, 61 * minute, "d1") // home
        log.onFront("ig", 70 * minute, "d1")
        log.settle(71 * minute, "d1")
        assertEquals(AppDay(opens = 2, ms = 4 * minute), log.of("ig"))
    }

    @Test fun midnightStartsANewDayAndHistoryIsLimited() {
        val log = UsageLog()
        log.onFront("ig", 0, "d0")
        assertTrue(log.settle(3 * minute, "d1"))
        log.settle(5 * minute, "d1")
        assertEquals(3, log.past.single().apps["ig"]?.minutes)
        assertEquals(2, log.of("ig").minutes)
        for (i in 2..60) log.settle((5L + i) * minute, "d$i")
        assertEquals(UsageLog.KEEP, log.past.size)
    }

    @Test fun reviewComparesWeeksOnlyWithEnoughHistory() {
        fun d(i: Int, m: Long) = Day("d$i", mapOf("a" to AppDay(1, m * minute, 1), "b" to AppDay(1, minute)))
        assertNull(review(d(9, 5), (1..8).map { d(it, 5) }).before)
        val r = review(d(20, 9), (1..13).map { d(it, 19) })
        assertEquals(20 * minute, r.before)
        assertEquals(7, r.days.size)
        assertEquals("a", r.top.first().first)
        assertEquals(7, r.total.declined)
    }

    // ---- Notifications ----

    private val quiet = Quiet(on = true, times = listOf(480, 780, 1140), apps = mapOf("shop" to Arrival.Later, "spam" to Arrival.Never))
    private val noon = at("2026-12-25T12:00:00")

    @Test fun laterWaitsForTheNextDeliveryAndThenPasses() {
        assertEquals(Verdict.Hold(60 * minute + 3_000), judge(Note("shop", "Sale"), quiet, noon))
        assertEquals(Verdict.Pass, judge(Note("shop", "Sale"), quiet, at("2026-12-25T13:00:03")))
        assertEquals(Verdict.Pass, judge(Note("shop", "Sale"), quiet, at("2026-12-25T13:04:59")))
        assertTrue(judge(Note("shop", "Sale"), quiet, at("2026-12-25T13:05:00")) is Verdict.Hold)
        assertEquals(Verdict.Drop, judge(Note("spam", "Hi"), quiet, noon))
        assertEquals(Verdict.Pass, judge(Note("chat", "Ana"), quiet, noon))
        assertEquals(Verdict.Pass, judge(Note("shop"), quiet.copy(on = false), noon))
        assertEquals((13 * 60 + 1) * minute, msToNext(listOf(480), at("2026-12-25T18:59:03")))
    }

    @Test fun whatMattersAlwaysGetsThrough() {
        val strict = quiet.copy(others = Arrival.Never)
        for (note in listOf(
            Note("bank", "Bank", "Your code is 482913"), Note("clock", urgent = true), Note("bank", redacted = true), Note("shop", summary = true),
        )) assertEquals(note.toString(), Verdict.Pass, judge(note, strict, noon))
        assertEquals(Verdict.Pass, judge(Note("chat", "Ana"), strict.copy(people = setOf("chat|Ana")), noon))
    }

    @Test fun recognisesSignInCodes() {
        for (yes in listOf(
            "123456 is your verification code", "Your code: 4821", "G-482913 is your Google verification code", "Tu código es 482 913.",
            "Código de verificación: 99213", "OTP 5521 for your login", "Clave de acceso 771203",
        )) assertTrue(yes, looksLikeCode(yes))
        for (no in listOf(
            "Ana: see you at 1830", "50% off with code SUMMER", "You have 3 new followers", "Order 1234567890123 shipped", "Lunch at 14:30?",
        )) assertFalse(no, looksLikeCode(no))
    }

    @Test fun theWeekIsComparedInFullDaysOnly() {
        fun day(n: Int, ig: Long, wa: Long = 60) = Day(java.time.LocalDate.parse("2026-12-27").minusDays(n.toLong()).toString(),
            mapOf("ig" to AppDay(ms = ig * minute, declined = 2), "wa" to AppDay(ms = wa * minute)))
        val past = (14 downTo 8).map { day(it, 50) } + (7 downTo 1).map { day(it, 30, 60L + it % 2) }
        // However long today has been, it does not count yet.
        val week = weekBack(day(0, 500), past)!!
        assertEquals(LocalDate.parse("2026-12-20"), week.from)
        assertEquals(-140 * minute + 4 * minute, week.change)
        assertEquals("small changes are not worth a line", listOf("ig" to -140 * minute), week.changes)
        assertEquals(14, week.declined)
        assertNull("a day that was not counted would look like progress", weekBack(day(0, 1), past - past[9]))
        assertNull(weekBack(Day(), past))
        assertEquals(week, review(day(0, 500), past).week)
    }

    @Test fun levelsOnlyFillInWhatCanBeSetByHand() {
        for (level in Level.entries) assertEquals(level, Rules(timed = setOf("ig")).at(level).level)
        assertEquals("settings from before levels are the gentle one", Level.Light, Rules(timed = setOf("ig")).level)
        assertNull(Rules(friction = Friction(wait = 11)).level)
        val r = Rules(timed = setOf("ig", "tt", "yt"), budgets = mapOf("tt" to 5, "yt" to Hours.DAY), ownWait = mapOf("tt" to 45)).at(Level.Strict)
        assertEquals(listOf(30, 5, null, null), listOf("ig", "tt", "yt", "mail").map(r::budget))
        assertEquals(listOf(20, 45), listOf("ig", "tt").map { waitFor(Prompt.Ask(it), 3, r) })
        assertEquals(30, Limits(r).breakMinutes("ig"))
        val used = Limits(r) { 31 * minute }
        assertEquals(Prompt.Blocked("ig", null), SessionTracker().opening("ig", 0, used))
        assertEquals(Prompt.Ask("yt"), SessionTracker().opening("yt", 0, used))
        assertNull(SessionTracker().opening("mail", 0, used))
    }

    @Test fun aLowerLevelWaitsADayButAHigherOneDoesNot() {
        val strict = Prefs(timed = setOf("ig"), slowToLoosen = true).withRules(0) { it.at(Level.Strict) }
        assertNull("stricter in every number", strict.wanted)
        assertEquals(Level.Strict, strict.rules.level)
        val gentle = strict.withRules(5) { it.at(Level.Light) }
        assertEquals(Level.Strict, gentle.rules.level)
        assertEquals(Level.Light, gentle.chosen.level)
        assertEquals(Level.Light, gentle.settled(5 + Prefs.LOOSEN_WAIT_MS).rules.level)
        assertNull(gentle.withRules(9) { it.at(Level.Strict) }.wanted)
    }

    @Test fun looseningIsSeenWhereverItHides() {
        val r = Rules(timed = setOf("ig"), slowToLoosen = true).at(Level.Medium)
        fun waits(from: Rules = r, change: (Rules) -> Rules) = Prefs().with(from).withRules(0, change).wanted != null
        assertTrue(waits { it.withBudget("ig", Hours.DAY) })
        assertTrue(waits { it.withWait("ig", 5) })
        assertTrue(waits { it.copy(friction = it.friction.copy(longest = null)) })
        assertTrue(waits(r.withBudget("ig", 15)) { it.withBudget("ig", null) })
        assertFalse(waits { it.withWait("ig", 30) })
        assertFalse(waits { it.withBudget("ig", 60) })
        assertFalse("back to the shared hour is less", waits(r.withBudget("ig", Hours.DAY)) { it.withBudget("ig", null) })
        assertFalse("the rest only counts once apps stay shut", waits(Rules(slowToLoosen = true).at(Level.Strict).copy(block = false)) { it.copy(block = true, friction = it.friction.copy(rest = 5)) })
        val off = Rules(slowToLoosen = true).at(Level.Strict).copy(block = false)
        assertFalse("nothing was slowed yet", waits(off) { it.at(Level.Light).copy(timed = setOf("ig")) })
    }

    @Test fun theOfferedTimeShrinksButNeverGrows() {
        assertEquals(listOf(10, 25, 15, 15, 15, 5, 1), listOf(null, 55, 30, 20, 15, 5, 1).map(::offerAfter))
        assertEquals(30, offerAfter(60))
        for (last in 1..60) assertTrue(offerAfter(last) in 1..last)
    }

    @Test fun theUsualAppsArePickedUntilTheUserChooses() {
        val installed = setOf("com.reddit.frontpage", "com.bank")
        assertEquals(setOf("com.reddit.frontpage"), Prefs().slowed(installed))
        assertTrue("nothing is limited by that", Prefs().rules.limited.isEmpty())
        assertEquals("unticking the last one is an answer too", emptySet<String>(), Prefs().withPicked(emptySet()).slowed(installed))
        val on = Prefs(timed = setOf("com.bank"), picked = setOf("x"))
        assertEquals(setOf("com.bank"), on.slowed(installed))
        assertEquals(setOf("x"), on.withPicked(setOf("com.bank", "y")).picked)
    }

    // ---- Closed hours, waits and short videos ----

    private val night = Hours("n", apps = setOf("ig"))
    private val short = Feed.YouTube.key
    private val tube = Feed.YouTube.pkg

    @Test fun hoursPastMidnightBelongToTheDayTheyStarted() {
        // 25 December 2026 is a Friday.
        val friday = night.copy(days = setOf(5))
        assertEquals(at("2026-12-26T07:00"), friday.endFor(at("2026-12-25T22:00")))
        assertEquals(at("2026-12-26T07:00"), friday.endFor(at("2026-12-26T06:59")))
        assertNull(friday.endFor(at("2026-12-26T07:00")))
        assertNull(friday.endFor(at("2026-12-25T06:00")))
        assertEquals(60 * minute, friday.msToStart(at("2026-12-25T21:00")))
        assertEquals(7 * day, friday.msToStart(at("2026-12-25T22:00")))
        assertEquals("the same time twice is a whole day", at("2026-12-26T09:00"), Hours("x", setOf(5), 540, 540).endFor(at("2026-12-25T20:00")))
    }

    @Test fun closedAppsStayClosedUntilTheEnd() {
        val limits = Limits(Rules(timed = setOf("ig"), hours = listOf(night)), at = at("2026-12-25T23:00"))
        assertEquals(Prompt.Closed("ig", 7 * 60), SessionTracker().opening("ig", 0, limits))
        assertNull(SessionTracker().opening("other", 0, limits))
        val exempt = Limits(limits.rules, setOf("ig"), limits.at)
        assertNull(SessionTracker().opening("ig", 0, exempt))
        val before = Limits(Rules(hours = listOf(night)), at = at("2026-12-25T21:50"))
        val tracker = SessionTracker().apply { onForeground("ig", 0) }
        assertNull(tracker.prompt(0, before))
        assertEquals("looks again when they begin", 10 * minute, tracker.nextCheck(0, before))
    }

    @Test fun hoursAreSlowToLoosenAndQuickToTighten() {
        val p = Prefs(hours = listOf(night), slowToLoosen = true)
        fun Hours.now(p: Prefs) = p.withRules(0) { it.withHours(this) }
        val longer = night.copy(start = 21 * 60).now(p)
        assertNull(longer.wanted)
        assertEquals(21 * 60, longer.hours.single().start)
        for (looser in listOf(night.copy(start = 23 * 60), night.copy(days = setOf(1)), night.copy(apps = emptySet()))) {
            val q = looser.now(p)
            assertEquals(day, q.wantedAt)
            assertTrue(night in q.hours)
            assertEquals(listOf(looser), q.settled(day).hours)
        }
        assertTrue(night in p.withRules(0) { it.copy(hours = emptyList()) }.hours)
    }

    @Test fun delayedSessionsEndAndCannotBeResetByGoingHome() {
        val rules = Rules(timed = setOf("ig"), block = true)
        val limits = Limits(rules, at = LocalDateTime.parse("2026-12-25T10:00:00"))
        val t = SessionTracker()
        assertNull(t.opening("ig", 0, Limits(Rules())))
        assertEquals(Prompt.Ask("ig"), t.opening("ig", 0, limits))
        t.startMs("ig", 0, 30_000)
        t.onForeground("ig", 0)
        assertEquals(30_000L, t.nextCheck(0, limits))
        assertEquals(Prompt.Blocked("ig", 615), t.prompt(30_000, limits))
        t.onForeground("home", 31_000)
        t.start("other", 32_000, 1)
        val restored = SessionTracker(t.snapshot)
        assertTrue(restored.opening("ig", 929_999, limits) is Prompt.Blocked)
        assertEquals(Prompt.Ask("ig"), restored.opening("ig", 930_000, limits))
        assertTrue(rules.strictestWith(Rules()).block)
    }

    @Test fun strictDailyLimitWinsEvenInsideASession() {
        val rules = Rules(block = true).withBudget("x", 5)
        val t = SessionTracker()
        t.start("x", 0, 10)
        t.onForeground("x", 0)
        assertEquals(5 * minute, t.nextCheck(0, Limits(rules)))
        assertEquals(Prompt.Blocked("x", null), t.prompt(5 * minute, Limits(rules) { 5 * minute }))
    }

    @Test fun shortVideosHaveTheirOwnLimitsAndShareTheAppsOwn() {
        val t = SessionTracker()
        val never = Limits(Rules().withBudget(short, 0))
        t.onForeground(tube, 0)
        assertNull(t.prompt(0, never))
        t.onForeground(short, 0)
        assertEquals(Prompt.Closed(short, null), t.prompt(0, never))
        // No way around a limit on the whole app.
        assertEquals(Prompt.LimitUp(tube), t.prompt(0, Limits(Rules().withBudget(tube, 5)) { 5 * minute }))
        // Watching them for long does not make the app itself wait again.
        val waits = Limits(Rules(timed = setOf(tube)))
        t.start(tube, 0, 45)
        t.onForeground(short, 0)
        t.onForeground(tube, 30 * minute)
        assertNull(t.prompt(30 * minute, waits))
    }

    @Test fun timeInShortVideosIsApartButPartOfTheApp() {
        val log = UsageLog()
        log.onFront(tube, 0, "2026-12-25")
        log.onFront(short, 2 * minute, "2026-12-25")
        log.onFront(tube, 5 * minute, "2026-12-25")
        log.settle(6 * minute, "2026-12-25")
        assertEquals(AppDay(opens = 1, ms = 3 * minute), log.of(tube))
        assertEquals(AppDay(opens = 1, ms = 3 * minute), log.of(short))
        assertEquals(6 * minute, log.today.msOf(tube))
        assertEquals(6 * minute, log.today.ms)
        assertEquals(Spent(6 * minute, 6 * minute), log.spent(tube))
    }
}
