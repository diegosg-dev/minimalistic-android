package app.plain

import app.plain.core.ActiveMode
import app.plain.core.AppDay
import app.plain.core.Arrival
import app.plain.core.Day
import app.plain.core.Limits
import app.plain.core.Mode
import app.plain.core.ModeRun
import app.plain.core.Note
import app.plain.core.Prefs
import app.plain.core.Prompt
import app.plain.core.Quiet
import app.plain.core.Rules
import app.plain.core.Schedule
import app.plain.core.SessionTracker
import app.plain.core.UsageLog
import app.plain.core.Verdict
import app.plain.core.activeMode
import app.plain.core.isFixed
import app.plain.core.judge
import app.plain.core.looksLikeCode
import app.plain.core.msToNext
import app.plain.core.nextModeChange
import app.plain.core.review
import app.plain.core.waitFor
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Limits, modes, counting and deliveries: every decision, without Android. */
class RulesTest {
    private val minute = 60_000L
    private val day = 24 * 60 * minute
    private val madrid = ZoneId.of("Europe/Madrid")
    private fun at(text: String) = LocalDateTime.parse(text)
    private fun ms(text: String) = at(text).atZone(madrid).toInstant().toEpochMilli()

    // ---- Slow to loosen ----

    @Test fun withoutSlowToLoosenEverythingChangesAtOnce() {
        val p = Prefs(timed = setOf("ig")).withRules(0) { it.toggledTimed("ig") }
        assertTrue(p.timed.isEmpty())
        assertNull(p.wanted)
    }

    @Test fun strictStartsNowAndLooseStartsTomorrow() {
        val p = Prefs(timed = setOf("ig"), budgets = mapOf("ig" to 30), pauseSeconds = 5, slowToLoosen = true)
            .withRules(1_000) { it.toggledTimed("ig").withBudget("ig", 60).withBudget("yt", 15).copy(pauseSeconds = 15) }
        assertEquals(setOf("ig"), p.timed)
        assertEquals(mapOf("ig" to 30, "yt" to 15), p.budgets)
        assertEquals(15, p.pauseSeconds)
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

    @Test fun modesCannotBeUsedToGetAroundIt() {
        val work = Mode("work", "Work", closed = setOf("ig"), schedule = Schedule(setOf(1), 540, 1020))
        val p = Prefs(modes = listOf(work), slowToLoosen = true)
        assertEquals(listOf(work), p.withRules(0) { it.withoutMode("work") }.modes)
        val edited = p.withRules(0) { it.withMode(work.copy(name = "Job", closed = setOf("yt"), schedule = null)) }.modes.single()
        assertEquals("Job", edited.name)
        assertEquals(setOf("ig", "yt"), edited.closed)
        assertEquals(work.schedule, edited.schedule)
        assertTrue(ActiveMode(work, 5).isFixed(p.rules))
        assertFalse(ActiveMode(work, null).isFixed(p.rules))
    }

    // ---- Modes ----

    private val work = Mode("work", "Work", schedule = Schedule(Schedule.WEEKDAYS, 9 * 60, 17 * 60))
    private val sleep = Mode("sleep", "Sleep", schedule = Schedule(setOf(5), 22 * 60, 7 * 60))

    @Test fun schedulesIncludingOvernight() {
        fun on(t: String) = activeMode(listOf(work, sleep), null, ms(t), madrid)
        assertNull(on("2026-12-25T08:59"))
        assertEquals(ActiveMode(work, ms("2026-12-25T17:00")), on("2026-12-25T09:00"))
        assertNull(on("2026-12-25T17:00"))
        assertEquals(ActiveMode(sleep, ms("2026-12-26T07:00")), on("2026-12-25T23:30"))
        assertEquals("sleep", on("2026-12-26T06:59")?.mode?.id)
        assertNull(on("2026-12-26T07:00"))
        assertNull("Saturday night is not chosen", on("2026-12-26T23:00"))
    }

    @Test fun theUsersChoiceWinsUntilItRunsOut() {
        val now = ms("2026-12-25T10:00")
        val modes = listOf(work, sleep)
        assertEquals("sleep", activeMode(modes, ModeRun("sleep", now + 5), now, madrid)?.mode?.id)
        assertEquals("work", activeMode(modes, ModeRun("sleep", now), now, madrid)?.mode?.id)
        assertNull(activeMode(modes, ModeRun(null, ms("2026-12-25T17:00")), now, madrid))
        assertEquals("a removed mode is ignored", "work", activeMode(modes, ModeRun("gone"), now, madrid)?.mode?.id)
    }

    @Test fun wakesForTheNextChange() {
        assertEquals(ms("2026-12-25T09:00"), nextModeChange(listOf(work, sleep), null, ms("2026-12-25T08:00"), madrid))
        assertEquals(ms("2026-12-25T17:00"), nextModeChange(listOf(work, sleep), null, ms("2026-12-25T09:00"), madrid))
        assertEquals(ms("2026-12-28T09:00"), nextModeChange(listOf(work), null, ms("2026-12-25T17:00"), madrid))
        assertNull(nextModeChange(emptyList(), ModeRun("x"), 0, madrid))
    }

    @Test fun clocksGoingForwardOrBackKeepLocalHours() {
        val night = listOf(Mode("n", "N", schedule = Schedule(Schedule.EVERY_DAY, 22 * 60, 7 * 60)))
        // Both nights in which Madrid changes its clocks in 2026.
        assertEquals(ms("2026-03-29T07:00"), activeMode(night, null, ms("2026-03-28T23:00"), madrid)?.until)
        assertEquals(ms("2026-10-25T07:00"), activeMode(night, null, ms("2026-10-24T23:00"), madrid)?.until)
    }

    // ---- What stands in the way ----

    private fun prompt(rules: Rules, mode: ActiveMode? = null, used: Long = 0, exempt: Set<String> = emptySet(), session: Long? = null) =
        SessionTracker(session?.let { mapOf("ig" to it) }.orEmpty()).opening("ig", 1_000, Limits(rules, mode, exempt) { used })

    @Test fun strongestReasonFirstAndARunningSessionWins() {
        val rules = Rules(timed = setOf("ig"), budgets = mapOf("ig" to 10))
        val closed = ActiveMode(work.copy(closed = setOf("ig")), 9)
        assertEquals(Prompt.Closed("ig", "Work", 9), prompt(rules, closed, 10 * minute))
        assertEquals(Prompt.LimitUp("ig"), prompt(rules, used = 10 * minute))
        assertEquals(Prompt.Ask("ig"), prompt(rules, used = 9 * minute))
        assertEquals("an old session is a fresh start", Prompt.Ask("ig"), prompt(rules, session = 500))
        assertNull(prompt(rules, closed, 10 * minute, session = 2_000))
        assertNull(prompt(rules, closed, 10 * minute, exempt = setOf("ig")))
        assertNull(prompt(Rules()))
    }

    @Test fun extraTimeGetsSlower() {
        assertEquals(5, waitFor(Prompt.Ask("x"), 5, 9))
        assertEquals(listOf(0, 10, 20, 60, 60), listOf(0, 1, 2, 6, 40).map { waitFor(Prompt.TimeUp("x"), 0, it) })
        assertEquals(15, waitFor(Prompt.LimitUp("x"), 0, 0))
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
        assertEquals(Verdict.Hold(60 * minute + 3_000), judge(Note("shop", "Sale"), quiet, null, noon))
        assertEquals(Verdict.Pass, judge(Note("shop", "Sale"), quiet, null, at("2026-12-25T13:00:03")))
        assertEquals(Verdict.Pass, judge(Note("shop", "Sale"), quiet, null, at("2026-12-25T13:04:59")))
        assertTrue(judge(Note("shop", "Sale"), quiet, null, at("2026-12-25T13:05:00")) is Verdict.Hold)
        assertEquals(Verdict.Drop, judge(Note("spam", "Hi"), quiet, null, noon))
        assertEquals(Verdict.Pass, judge(Note("chat", "Ana"), quiet, null, noon))
        assertEquals(Verdict.Pass, judge(Note("shop"), quiet.copy(on = false), null, noon))
        assertEquals((13 * 60 + 1) * minute, msToNext(listOf(480), at("2026-12-25T18:59:03")))
    }

    @Test fun whatMattersAlwaysGetsThrough() {
        val strict = quiet.copy(others = Arrival.Never)
        val mode = ActiveMode(work.copy(quiet = true), null)
        for (note in listOf(
            Note("bank", "Bank", "Your code is 482913"), Note("clock", urgent = true), Note("bank", redacted = true), Note("shop", summary = true),
        )) assertEquals(note.toString(), Verdict.Pass, judge(note, strict, mode, noon))
        assertEquals(Verdict.Pass, judge(Note("chat", "Ana"), strict.copy(people = setOf("chat|Ana")), mode, noon))
        assertTrue(judge(Note("chat", "Ana"), quiet, mode, noon) is Verdict.Hold)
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
}
