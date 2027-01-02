package app.lessphone

import app.lessphone.core.Extensions
import app.lessphone.core.Spent
import app.lessphone.core.Cap
import app.lessphone.core.Weekend
import app.lessphone.core.Hours
import app.lessphone.core.Feed
import app.lessphone.core.AppDay
import app.lessphone.core.Arrival
import app.lessphone.core.Day
import app.lessphone.core.Limits
import app.lessphone.core.Note
import app.lessphone.core.Prefs
import app.lessphone.core.Prompt
import app.lessphone.core.Quiet
import app.lessphone.core.Rules
import app.lessphone.core.SessionTracker
import app.lessphone.core.UsageLog
import app.lessphone.core.Verdict
import app.lessphone.core.judge
import app.lessphone.core.looksLikeCode
import app.lessphone.core.msToNext
import app.lessphone.core.review
import app.lessphone.core.offerAfter
import app.lessphone.core.waitFor
import app.lessphone.core.Friction
import app.lessphone.core.Level
import app.lessphone.core.weekBack
import app.lessphone.core.strictestWith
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

    @Test fun dailyLimitsStillApplyToAnOrdinarySession() {
        val rules = Rules(timed = setOf("ig"), budgets = mapOf("ig" to 10))
        assertEquals(Prompt.LimitUp("ig"), prompt(rules, used = 10 * minute))
        assertEquals(Prompt.Ask("ig"), prompt(rules, used = 9 * minute))
        assertEquals("ran out while nobody was there", Prompt.Ask("ig"), prompt(rules, session = 500))
        assertEquals(Prompt.LimitUp("ig"), prompt(rules, 10 * minute, session = 2_000))
        assertNull(prompt(rules, 10 * minute, exempt = setOf("ig")))
        assertNull(prompt(Rules()))
    }

    @Test fun extraTimeGetsSlower() {
        assertEquals("asking for more never makes the first wait longer", 10, waitFor(Prompt.Ask("x"), AppDay(extended = 9)))
        assertEquals(listOf(10, 20, 30, 60, 60), listOf(0, 1, 2, 6, 40).map { waitFor(Prompt.TimeUp("x"), AppDay(extended = it)) })
        assertEquals(15, waitFor(Prompt.LimitUp("x"), AppDay()))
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
            "Dein Bestätigungscode lautet 482913", "Anmeldung bei der Bank: 5521", "482913 é a sua senha temporária", "Autenticação: 7712",
            "Votre mot de passe unique : 482913", "Connexion à votre compte : 99213",
        )) assertTrue(yes, looksLikeCode(yes))
        for (no in listOf(
            "Ana: see you at 1830", "50% off with code SUMMER", "You have 3 new followers", "Order 1234567890123 shipped", "Lunch at 14:30?",
            "Bis 1830 Uhr", "Rendez-vous à 1830", "Pedido 48291 enviado",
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
        assertEquals(listOf(30, 45), listOf("ig", "tt").map { waitFor(Prompt.Ask(it), AppDay(extended = 3), r) })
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
        val restored = SessionTracker(t.snapshot, t.ranOutSnapshot)
        assertTrue(restored.opening("ig", 929_999, limits) is Prompt.Blocked)
        assertEquals(Prompt.Ask("ig"), restored.opening("ig", 930_000, limits))
        assertTrue(rules.strictestWith(Rules()).block)
    }

    @Test fun noBreakAfterTimeThatRanOutElsewhere() {
        val limits = Limits(Rules(timed = setOf("ig"), block = true), at = LocalDateTime.parse("2026-12-25T10:00:00"))
        val t = SessionTracker()
        t.onForeground("ig", 0)
        t.start("ig", 0, 5)
        t.onForeground("home", minute)
        assertEquals("from home", Prompt.Ask("ig"), t.opening("ig", 6 * minute, limits))
        t.onForeground("ig", 6 * minute)
        assertEquals("from elsewhere", Prompt.Ask("ig"), t.prompt(6 * minute, limits))
        // The same with a dark screen.
        t.start("ig", 6 * minute, 5)
        t.leftAlone()
        assertEquals(Prompt.Ask("ig"), t.prompt(12 * minute, limits))
        // Used up in front, it is followed by the break.
        t.start("ig", 12 * minute, 5)
        assertTrue(t.prompt(17 * minute, limits) is Prompt.Blocked)
        t.onForeground("home", 18 * minute)
        assertTrue(t.opening("ig", 19 * minute, limits) is Prompt.Blocked)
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

    // ---- One limit for all, visits, weekends, the start of the day ----

    @Test fun allSlowedAppsShareOneLimit() {
        val used = mapOf("ig" to 20 * minute, "tt" to 25 * minute, "maps" to 90 * minute)
        fun limits(rules: Rules) = Limits(rules) { used[it] ?: 0 }
        val rules = Rules(timed = setOf("ig", "tt"), together = 60)
        assertEquals(15 * minute, limits(rules).left("ig"))
        assertNull("not one of them", limits(rules).left("maps"))
        assertEquals("the stricter one counts", 5 * minute, limits(rules.withBudget("ig", 25)).left("ig"))
        val over = rules.copy(together = 45)
        assertEquals(Prompt.LimitUp("ig", Cap.Together), SessionTracker().opening("ig", 0, limits(over)))
        assertEquals(Prompt.Blocked("ig", null), SessionTracker().opening("ig", 0, limits(over.copy(block = true))))
        assertNull(SessionTracker().opening("maps", 0, limits(over)))
    }

    @Test fun namesAreLitByTheTimeThatIsLeft() {
        val used = mapOf("ig" to 20 * minute, "tt" to 25 * minute, "maps" to 90 * minute)
        fun share(pkg: String, rules: Rules, exempt: Set<String> = emptySet()) = Limits(rules, exempt) { used[it] ?: 0 }.shareLeft(pkg)
        assertNull("no limit", share("maps", Rules()))
        assertEquals(0.5f, share("ig", Rules().withBudget("ig", 40))!!, 0.001f)
        assertEquals("used up", 0f, share("maps", Rules().withBudget("maps", 60))!!, 0f)
        assertEquals("never allowed", 0f, share("ig", Rules().withBudget("ig", 0))!!, 0f)
        assertEquals("untouched", 1f, share("new", Rules().withBudget("new", 10))!!, 0f)
        assertNull("always opens", share("ig", Rules().withBudget("ig", 40), setOf("ig")))
        val together = Rules(timed = setOf("ig", "tt"), together = 60)
        assertEquals(0.25f, share("ig", together)!!, 0.001f)
        assertEquals("the stricter one counts", 0.2f, share("ig", together.withBudget("ig", 25))!!, 0.001f)
    }

    @Test fun shortVideosCountOnceInTheSharedLimit() {
        val log = UsageLog()
        log.onFront(short, 0, "2026-12-25")
        log.settle(10 * minute, "2026-12-25")
        fun left(vararg timed: String) = Limits(Rules(timed = timed.toSet(), together = 30)) { log.today.msOf(it) }.left(timed.first())
        assertEquals(20 * minute, left(tube, short))
        assertEquals(20 * minute, left(short))
        assertEquals(20 * minute, left(tube))
    }

    @Test fun theLastVisitMayGoOnButTheNextOneIsTooMany() {
        val log = UsageLog()
        val t = SessionTracker()
        val limits = Limits(Rules().withOpens("ig", 2), opens = { log.of(it).opens }, visiting = log::visiting)
        for (visit in 0..1) {
            assertNull(t.opening("ig", visit * minute, limits))
            t.onForeground("ig", visit * minute)
            log.onFront("ig", visit * minute, "d")
            assertNull("while it lasts", t.prompt(visit * minute + 1, limits))
            log.onFront(null, visit * minute + 2, "d", paused = true) // screen off and on again
            assertNull(t.prompt(visit * minute + 3, limits))
            log.onFront(null, visit * minute + 4, "d") // home
        }
        assertEquals(Prompt.LimitUp("ig", Cap.Opens), t.opening("ig", 3 * minute, limits))
        // Five more minutes are five minutes, and not the rest of the day.
        t.startMs("ig", 3 * minute, 5 * minute, overrideLimits = limits)
        t.onForeground("ig", 3 * minute)
        log.onFront("ig", 3 * minute, "d")
        assertNull(t.prompt(7 * minute, limits))
        assertEquals(Prompt.LimitUp("ig", Cap.Opens), t.prompt(8 * minute, limits))
    }

    @Test fun theWaitGrowsWithEachVisitUpToAMinute() {
        val rules = Rules(timed = setOf("ig"), growing = true)
        assertEquals(listOf(10, 15, 30, 60, 60), listOf(0, 1, 4, 10, 40).map { waitFor(Prompt.Ask("ig"), AppDay(opens = it), rules) })
        assertEquals(10, waitFor(Prompt.Ask("ig"), AppDay(opens = 8), rules.copy(growing = false)))
    }

    @Test fun weekendsHaveTheirOwnNumbers() {
        val friday = LocalDate.parse("2026-12-25")
        val rules = Rules(
            timed = setOf("ig", "tt"), friction = Friction(daily = 30), budgets = mapOf("tt" to 10), together = 60,
            weekend = Weekend(budgets = mapOf("yt" to 90), daily = 45, together = Hours.DAY),
        )
        val week = rules.on(friday)
        assertEquals(listOf(30, 10, null, 60), listOf(week.budget("ig"), week.budget("tt"), week.budget("yt"), week.together))
        for (d in 1L..2L) {
            val free = rules.on(friday.plusDays(d))
            assertEquals(listOf(45, 10, 90, null), listOf(free.budget("ig"), free.budget("tt"), free.budget("yt"), free.together))
        }
        assertEquals(week, rules.on(friday.plusDays(3)))
        assertEquals(setOf("ig", "tt", "yt"), rules.daily)
    }

    @Test fun someoneLooksAgainWhenAFreeDayEnds() {
        val t = SessionTracker()
        t.onForeground("ig", 0)
        assertEquals(7 * minute, t.nextCheck(0, Limits(Rules(), dayEndsIn = 7 * minute)))
    }

    @Test fun theNewLimitsAreSlowToLoosenToo() {
        val p = Prefs(
            timed = setOf("ig"), friction = Friction(daily = 30), together = 60, opensEach = 5, opens = mapOf("x" to 3), growing = true,
            weekend = Weekend(mapOf("x" to 20), daily = 40), dayStart = 240, slowToLoosen = true,
        )
        val looser = listOf<(Rules) -> Rules>(
            { it.copy(together = 90) }, { it.copy(together = null) }, { it.copy(opensEach = null) }, { it.withOpens("x", 4) }, { it.withOpens("ig", Rules.ANY) },
            { it.copy(growing = false) }, { it.withWeekend("x", null) }, { it.copy(weekend = it.weekend.copy(daily = 50)) },
            { it.copy(weekend = it.weekend.copy(together = Hours.DAY)) }, { it.copy(dayStart = 0) }, { it.copy(weekend = Weekend()).copy(friction = Friction(daily = 45)) },
        )
        looser.forEachIndexed { i, change ->
            val q = p.withRules(0, change)
            assertEquals("$i waits", change(p.rules), q.wanted)
            for (free in listOf(false, true)) {
                val was = p.rules.on(free)
                val now = q.rules.on(free)
                assertEquals("$i", listOf(was.budget("ig"), was.budget("x"), was.together, was.mostOpens("ig"), was.mostOpens("x"), was.growing, was.dayStart),
                    listOf(now.budget("ig"), now.budget("x"), now.together, now.mostOpens("ig"), now.mostOpens("x"), now.growing, now.dayStart))
            }
            assertEquals(change(p.rules), q.settled(day).rules)
        }
        val stricter = listOf<(Rules) -> Rules>(
            { it.copy(together = 45) }, { it.copy(opensEach = 4) }, { it.withOpens("y", 9) }, { it.withWeekend("x", 10) }, { it.withWeekend("ig", 10) },
            { it.copy(weekend = it.weekend.copy(daily = 35, together = 50)) }, { it },
        )
        stricter.forEachIndexed { i, change ->
            val q = p.withRules(0, change)
            assertNull("$i starts now", q.wanted)
            assertEquals(change(p.rules), q.rules)
        }
        // With nothing counted by the day there is nothing to win.
        assertNull(Prefs(slowToLoosen = true).withRules(0) { it.copy(dayStart = 240) }.wanted)
    }

    @Test fun yesterdayGoesOnWhenTheDayIsMadeToStartLater() {
        val log = UsageLog(Day("2026-12-26"), listOf(Day("2026-12-25", mapOf("ig" to AppDay(3, 30 * minute)))))
        log.onFront("ig", 0, "2026-12-26")
        log.settle(minute, "2026-12-26")
        log.settle(minute, "2026-12-25")
        assertEquals(30 * minute, log.of("ig").ms)
        log.settle(minute, "2026-12-26")
        assertEquals(minute, log.of("ig").ms)
        assertEquals(listOf("2026-12-25"), log.past.map { it.date })
    }

    @Test fun simultaneousExpirationsRecordBothBreaksBeforeChoosingAPrompt() {
        val limits = Limits(Rules(timed = setOf(tube, short)).at(Level.Strict), at = at("2026-12-25T10:00"))
        val t = SessionTracker()
        t.start(tube, 0, 10)
        t.onForeground(tube, 0)
        t.onForeground(short, 5 * minute)
        t.start(short, 5 * minute, 5)
        assertEquals(Prompt.Blocked(short, 630), t.prompt(10 * minute, limits))
        t.onForeground("home", 11 * minute)
        val restored = SessionTracker(t.snapshot, t.ranOutSnapshot)
        assertTrue(restored.opening(tube, 11 * minute, limits) is Prompt.Blocked)
        assertTrue(restored.opening(short, 11 * minute, limits) is Prompt.Blocked)
    }

    @Test fun aRunningSessionChecksBothSoftAndSharedLimits() {
        val t = SessionTracker()
        t.onForeground("ig", 0)
        t.start("ig", 0, 45)
        val own = Rules(timed = setOf("ig")).withBudget("ig", 10)
        assertEquals(4 * minute, t.nextCheck(6 * minute, Limits(own) { 6 * minute }))
        val shared = Limits(own.copy(together = 8)) { 6 * minute }
        assertEquals(2 * minute, t.nextCheck(6 * minute, shared))
        assertEquals(Prompt.LimitUp("ig", Cap.Together), t.prompt(8 * minute, Limits(shared.rules) { 8 * minute }))
    }

    @Test fun extraTimeSurvivesReloadButDoesNotOverrideANewLimit() {
        val t = SessionTracker()
        val rules = Rules(timed = setOf("ig"), together = 7).withBudget("ig", 5)
        val limits = Limits(rules) { 5 * minute }
        t.startMs("ig", 0, 5 * minute, overrideLimits = limits)
        val saved = t.save(1)
        val restored = SessionTracker(saved)
        restored.onForeground("ig", 0)
        assertNull(restored.prompt(0, limits))
        assertEquals(2 * minute, restored.nextCheck(0, limits))
        assertEquals(Prompt.LimitUp("ig", Cap.Together), restored.prompt(2 * minute, Limits(rules) { 7 * minute }))
        assertEquals(Prompt.Blocked("ig", null), restored.prompt(2 * minute, Limits(rules.copy(block = true)) { 7 * minute }))
        restored.start("ig", 3 * minute, 5)
        assertEquals(Prompt.LimitUp("ig"), restored.prompt(3 * minute, limits))
    }

    @Test fun extensionAllowanceFollowsTheUsageDayEvenWhenReturningToAnEarlierDate() {
        val usage = UsageLog(Day("2026-12-25"))
        val limits = Limits(Rules(extensions = Extensions(3, 1)), extended = { usage.of(it).extended })
        usage.extended("ig")
        assertEquals(0, limits.extraMinutes("ig"))
        usage.settle(1000L, "2026-12-26")
        assertEquals(3, limits.extraMinutes("ig"))
        usage.settle(2000L, "2026-12-25")
        assertEquals(0, limits.extraMinutes("ig"))
    }

    @Test fun adaptiveUsesEachSignalOnceAndResetsWithTheDay() {
        val rules = Rules(timed = setOf("ig"), adaptive = true, growing = true).withWait("ig", 20)
        val use = AppDay(opens = 3, ms = 29 * minute, extended = 2)
        assertEquals(60, waitFor(Prompt.Ask("ig"), use, rules))
        assertEquals(65, waitFor(Prompt.TimeUp("ig"), use.copy(ms = 30 * minute), rules))
        assertEquals(70, waitFor(Prompt.Closed("ig", null), use, rules))
        assertEquals(120, waitFor(Prompt.Ask("ig"), use.copy(opens = 100), rules))
        assertEquals(20, waitFor(Prompt.Ask("ig"), AppDay(), rules))
        assertEquals(35, waitFor(Prompt.LimitUp("other"), use, rules))
        assertEquals(0, waitFor(Prompt.Blocked("ig", null), use, rules))
        assertEquals(35, waitFor(Prompt.Ask("ig"), use, rules.copy(adaptive = false)))
    }

    @Test fun zeroExtensionsLeavesNormalVisitsAlone() {
        val rules = Rules(timed = setOf("ig"), extensions = Extensions(daily = 0))
        assertEquals(10, waitFor(Prompt.Ask("ig"), AppDay(), rules))
        for (prompt in listOf(Prompt.TimeUp("ig"), Prompt.LimitUp("ig"), Prompt.Closed("ig", null))) {
            assertEquals(0, waitFor(prompt, AppDay(), rules))
        }
        assertEquals(Extensions(1, 10), Extensions(-1, 100).checked())
        assertEquals(Extensions(15, 0), Extensions(90, -1).checked())
    }

    @Test fun stricterExtensionsAndAdaptiveWaitsStartAtOnce() {
        val original = Prefs(slowToLoosen = true, timed = setOf("ig"), growing = true)
        val strict = original.withRules(0) { it.copy(adaptive = true, extensions = Extensions(2, 1)) }
        assertNull(strict.wanted)
        assertTrue(strict.rules.hasBudgets)
        val pending = strict.withRules(1) { it.copy(adaptive = false, extensions = Extensions(5, null)) }
        assertEquals(strict.rules, pending.rules)
        assertEquals(original.rules, pending.settled(1 + day).rules)
        val mixed = strict.withRules(1) { it.copy(extensions = Extensions(1, 3)) }
        assertEquals(Extensions(1, 1), mixed.extensions)
        assertEquals(Extensions(1, 3), mixed.chosen.extensions)
    }

    @Test fun longBreaksSurviveOtherSessionsAndRestarts() {
        val limits = Limits(Rules(timed = setOf("ig"), block = true, friction = Friction(rest = 240)), at = at("2026-12-25T22:00"))
        val t = SessionTracker()
        t.start("ig", 0, 1)
        t.onForeground("ig", 0)
        assertEquals(Prompt.Blocked("ig", 120), t.prompt(minute, limits))
        t.start("other", 120 * minute, 5)
        val restored = SessionTracker(t.save(1))
        assertTrue(restored.opening("ig", 241 * minute - 1, limits) is Prompt.Blocked)
        assertEquals(Prompt.Ask("ig"), restored.opening("ig", 241 * minute, limits))
        assertEquals(Friction(60, 60, rest = 240), Friction(120, 120, rest = 500).checked())
    }

    @Test fun watchedSitesCountTowardBrowserDailyBudgetWithoutDoubleCounting() {
        val chrome = "com.android.chrome"
        val site = "web:reddit.com"
        val log = UsageLog()
        log.onFront(site, 0, "2026-12-25", owner = chrome)
        log.settle(10 * minute, "2026-12-25")
        assertEquals(10 * minute, log.today.ms)
        assertEquals(10 * minute, log.today.msOf(site))
        assertEquals(10 * minute, log.today.msOf(chrome))
        val both = Rules(timed = setOf(chrome, site), budgets = mapOf(chrome to 15), together = 15)
        val limits = Limits(both, overlapMs = log.today::siteInBrowserMs) { log.today.msOf(it) }
        assertEquals(5 * minute, limits.left(chrome))
        assertEquals(5 * minute, limits.left(site))
    }

    @Test fun switchingBetweenSiteAndBrowserDoesNotSkipMandatoryBreak() {
        val chrome = "com.android.chrome"
        val site = "web:x.com"
        val limits = Limits(Rules(timed = setOf(chrome, site), block = true, friction = Friction(rest = 15)), at = at("2026-12-25T10:00"))
        val t = SessionTracker()
        t.start(chrome, 0, 5)
        t.start(site, 0, 10)
        t.onForeground(chrome, 0)
        t.onForeground(site, minute, owner = chrome)
        // Return to Chrome right after Chrome's 5-minute session expired while the user was still in it.
        t.onForeground(chrome, 5 * minute + 10)
        assertTrue(t.prompt(5 * minute + 10, limits) is Prompt.Blocked)
    }

    @Test fun zeroUsageDayDoesNotBreakWeekBackAndOvernightLockResetsVisit() {
        val log = UsageLog()
        log.onFront("ig", 0, "2026-12-25")
        log.onFront(null, 2 * minute, "2026-12-25", paused = true) // screen off overnight
        log.settle(10 * minute, "2026-12-26") // phone-free day starts
        assertFalse(log.visiting("ig"))
        log.settle(20 * minute, "2026-12-27") // 2026-12-26 had 0 usage, still archived
        assertTrue(log.past.any { it.date == "2026-12-26" })
        log.onFront("ig", 21 * minute, "2026-12-27")
        assertEquals(1, log.of("ig").opens)
    }

    @Test fun expiredWantedSettlesBeforeNewRuleChangeAndSentinelsDoNotCountAsBudgets() {
        val p = Prefs(slowToLoosen = true, timed = setOf("ig", "yt")).withRules(0) { it.toggledTimed("ig") }
        val after = p.withRules(day + 100) { it.toggledTimed("yt") }
        // ig's wait already expired, so it must stay untimed rather than being re-extended.
        assertFalse("ig" in after.rules.timed)
        assertTrue("yt" in after.rules.timed)
        assertFalse(Rules(budgets = mapOf("ig" to Hours.DAY), opens = mapOf("ig" to Rules.ANY), together = Hours.DAY).hasBudgets)
    }
}
