package app.lessphone.core

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.serialization.Serializable

/** What the user should be shown for the app in front of them. */
sealed interface Prompt {
    val pkg: String

    data class Ask(override val pkg: String) : Prompt
    data class TimeUp(override val pkg: String) : Prompt

    /** What there was for today is used up. */
    data class LimitUp(override val pkg: String, val cap: Cap = Cap.Time) : Prompt

    /** A mandatory break, or the rest of the day when until is null. */
    data class Blocked(override val pkg: String, val until: Int?) : Prompt

    /** Closed [until] a minute of the day, or for good without one. [far] is the same in wall-clock time, when that is not today. */
    data class Closed(override val pkg: String, val until: Int?, val far: Long? = null) : Prompt
}

/** Which limit by the day it was. */
enum class Cap { Time, Together, Opens }

/** Whether going on means going past a limit, rather than just answering. */
val Prompt.pastLimit: Boolean get() = this !is Prompt.Ask

/** Everything a decision depends on, gathered by the caller. */
class Limits(
    val rules: Rules,
    /** Packages that must always open: phone, settings, emergency, this app. */
    val exempt: Set<String> = emptySet(),
    /** The local time, for closed hours. */
    val at: LocalDateTime? = null,
    /** Visits today, by package. */
    private val opens: (String) -> Int = { 0 },
    /** Whether the visit that is going on has been counted already. */
    private val visiting: (String) -> Boolean = { false },
    /** Milliseconds until a day with other limits begins, if there is one. */
    val dayEndsIn: Long? = null,
    private val extended: (String) -> Int = { 0 },
    private val overlapMs: (String, String) -> Long = { _, _ -> 0L },
    val usedMs: (String) -> Long = { 0 },
) {
    private fun hoursOf(pkg: String) = if (pkg in exempt) emptyList() else rules.hours.filter { pkg in it.apps }

    /** Exact end of an active closure for [pkg], or null outside one. [LocalDateTime.MAX] means always blocked. */
    internal fun closedEnd(pkg: String): LocalDateTime? {
        if (pkg in exempt) return null
        if (rules.budget(pkg) == 0) return LocalDateTime.MAX
        val now = at ?: return null
        val zone = ZoneId.systemDefault()
        val nowInstant = now.atZone(zone).toInstant()
        val blocked = rules.blockedUntil[pkg]?.takeIf { Instant.ofEpochMilli(it) > nowInstant }
            ?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone) }
        return (hoursOf(pkg).mapNotNull { it.endFor(now) } + listOfNotNull(blocked)).maxOrNull()
    }

    fun closed(pkg: String, grant: ExtraTime? = null): Prompt.Closed? {
        val end = closedEnd(pkg) ?: return null
        if (grant != null && grant.closedUntil == end.toString()) return null
        if (end == LocalDateTime.MAX) return Prompt.Closed(pkg, null)
        val now = at ?: return null
        // The next morning needs no date. Anything later does.
        val far = if (end < now.plusHours(18)) null else end.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return Prompt.Closed(pkg, end.hour * 60 + end.minute, far)
    }

    /** Milliseconds until the next closed hours of [pkg]. */
    fun closesIn(pkg: String): Long? = at?.let { now -> hoursOf(pkg).mapNotNull { it.msToStart(now) }.minOrNull() }

    fun timed(pkg: String) = pkg !in exempt && pkg in rules.timed

    fun extraMinutes(pkg: String) = rules.extensions.available(extended(pkg))

    fun breakMinutes(pkg: String) = if (pkg in exempt || !rules.block) 0 else rules.friction.rest

    /** Null without a daily limit; zero or less once it is used up. */
    fun left(pkg: String): Long? =
        if (pkg in exempt) null else listOfNotNull(ownLeft(pkg), sharedLeft(pkg)).minOrNull()

    /** How much of today's time is left, from 1 down to 0. Null without a daily limit. The stricter limit counts, as in [left]. */
    fun shareLeft(pkg: String): Float? {
        if (pkg in exempt) return null
        fun share(left: Long?, minutes: Int?) = if (left == null || minutes == null) null
        else if (minutes == 0) 0f else (left / (minutes * 60_000f)).coerceIn(0f, 1f)
        val own = ownLeft(pkg)
        val shared = sharedLeft(pkg)
        return if (own != null && (shared == null || own <= shared)) share(own, rules.budget(pkg))
        else share(shared, rules.together?.takeIf { it < Hours.DAY })
    }

    private fun ownLeft(pkg: String): Long? = rules.budget(pkg)?.let { it * 60_000L - usedMs(pkg) }

    /** What is left for all slowed apps together. Short videos and watched sites in a browser count once. */
    private fun sharedLeft(pkg: String): Long? = rules.together?.takeIf { it < Hours.DAY }?.takeIf { pkg in rules.timed }?.let { most ->
        val active = (rules.timed - exempt).filter { ownerOf(it) == it || ownerOf(it) !in rules.timed }
        val sites = active.filter { Site.of(it) != null }
        val apps = active.filter { Site.of(it) == null }
        val overlap = if (sites.isEmpty() || apps.isEmpty()) 0L else apps.sumOf { app -> sites.sumOf { site -> overlapMs(app, site) } }
        most * 60_000L - (active.sumOf(usedMs) - overlap)
    }

    /** Whether another visit to [pkg] would be one too many. The last one that was allowed may go on. */
    fun opensUp(pkg: String): Boolean {
        val most = rules.mostOpens(pkg)?.takeIf { pkg !in exempt } ?: return false
        val now = opens(pkg)
        return now > most || now == most && !visiting(pkg)
    }

    /** A zero budget is a closure. A shared limit or visit limit can still apply independently. */
    internal fun caps(pkg: String): Set<Cap> = buildSet {
        if (pkg in exempt) return@buildSet
        fun exhausted(left: Long?) = left != null && left <= 0
        if (rules.budget(pkg) != 0 && exhausted(ownLeft(pkg))) add(Cap.Time)
        if (exhausted(sharedLeft(pkg))) add(Cap.Together)
        if (opensUp(pkg)) add(Cap.Opens)
    }

    fun cap(pkg: String): Cap? = caps(pkg).firstOrNull()

    /** Already exhausted limits cannot supply a future deadline, even during extra time. */
    internal fun nextBudgetIn(pkg: String): Long? = if (pkg in exempt) null else
        listOfNotNull(ownLeft(pkg), sharedLeft(pkg)).filter { it > 0 }.minOrNull()
}

/** Only the restrictions in force when extra time was accepted. Closure ends are ISO local times. */
@Serializable
data class ExtraTime(val closedUntil: String?, val caps: Set<Cap>)

/** Time budgets by package. Times are elapsed-realtime, so they are only valid within one [boot]. */
@Serializable
data class SavedSessions(
    val boot: Int = -1,
    val endsAt: Map<String, Long> = emptyMap(),
    /** Those of [endsAt] that ended in front of the user: only these are followed by a break. */
    val ranOut: Map<String, Long> = emptyMap(),
    val extra: Map<String, ExtraTime> = emptyMap(),
)

/**
 * Decides when to ask "How long?" and when time is up. Holds no Android types and never reads a
 * clock itself. Main thread only.
 */
class SessionTracker(
    saved: Map<String, Long> = emptyMap(),
    savedRanOut: Map<String, Long> = emptyMap(),
    savedExtra: Map<String, ExtraTime> = emptyMap(),
) {
    constructor(saved: SavedSessions) : this(saved.endsAt, saved.ranOut, saved.extra)

    private val endsAt = saved.toMutableMap()
    private val extra = savedExtra.toMutableMap()

    var foreground: String? = null
        private set

    /** The app around [foreground], when that is only a part of one. */
    var within: String? = null
        private set

    /** How long running sessions were at first. Only for showing, so it need not survive a restart. */
    private val lengths = mutableMapOf<String, Long>()

    val snapshot: Map<String, Long> get() = endsAt.toMap()

    /** The end of the last session of each app that ran out in front of the user. */
    private val ranOut = savedRanOut.toMutableMap()

    val ranOutSnapshot: Map<String, Long> get() = ranOut.toMap()

    fun save(boot: Int) = SavedSessions(boot, snapshot, ranOutSnapshot, extra.toMap())

    fun start(pkg: String, now: Long, minutes: Int) = startMs(pkg, now, minutes * 60_000L)

    fun startMs(pkg: String, now: Long, duration: Long, overrideLimits: Limits? = null) {
        endsAt.values.removeAll { now - it >= MAX_BREAK_MS }
        ranOut.keys.retainAll(endsAt.keys)
        extra.keys.retainAll(endsAt.keys)
        if (overrideLimits == null) extra -= pkg
        else extra[pkg] = ExtraTime(overrideLimits.closedEnd(pkg)?.toString(), overrideLimits.caps(pkg))
        endsAt[pkg] = now + duration
        lengths[pkg] = duration
    }

    /** Forgets the time that was given to [pkg]. */
    fun stop(pkg: String) {
        endsAt -= pkg
        extra -= pkg
        lengths -= pkg
        ranOut -= pkg
    }

    private var enteredAt = 0L
    private var withinEnteredAt = 0L

    /** The screen went dark. Whatever is in front afterwards has been come back to. */
    private var away = false

    fun leftAlone() { away = true }

    fun onForeground(pkg: String, now: Long, owner: String = ownerOf(pkg)) {
        val nextWithin = owner.takeIf { it != pkg }
        val prevFg = foreground
        val prevWithin = within
        if (away) {
            enteredAt = now
            withinEnteredAt = now
        } else {
            val prevEnteredAt = enteredAt
            val prevWithinEnteredAt = withinEnteredAt
            val returnedToParent = nextWithin == null && pkg == prevWithin
            if (pkg != prevFg) {
                enteredAt = if (returnedToParent) prevWithinEnteredAt else now
            }
            withinEnteredAt = when {
                nextWithin == null -> now
                nextWithin == prevWithin -> prevWithinEnteredAt
                nextWithin == prevFg -> prevEnteredAt
                else -> now
            }
        }
        away = false
        foreground = pkg
        within = nextWithin
    }

    private fun entered(pkg: String): Long = if (pkg == foreground) enteredAt else withinEnteredAt

    fun prompt(now: Long, limits: Limits): Prompt? = foreground?.let { key ->
        if (away) {
            enteredAt = now
            withinEnteredAt = now
            away = false
        }
        // Both timers can expire in front of the user even though we can only show one question.
        for (pkg in setOfNotNull(key, within)) {
            val end = endsAt[pkg] ?: continue
            if (entered(pkg) < end && end <= now && limits.timed(pkg)) ranOut[pkg] = end
        }
        promptFor(key, now, limits) ?: within?.let { promptFor(it, now, limits) }
    }

    fun opening(pkg: String, now: Long, limits: Limits): Prompt? =
        promptFor(pkg, now, limits, reopening = true)

    private fun promptFor(pkg: String, now: Long, limits: Limits, reopening: Boolean = false): Prompt? {
        val end = endsAt[pkg]
        val pause = limits.breakMinutes(pkg)
        val running = end != null && end > now
        val grant = if (running) extra[pkg] else null
        val caps = limits.caps(pkg)
        if (pause > 0 && caps.isNotEmpty()) return Prompt.Blocked(pkg, null)
        val ranOutHere = !running && end != null && limits.timed(pkg) && ranOut[pkg] == end
        // Time that ran out elsewhere or on a dark screen was not used up, so no break follows it.
        if (pause > 0 && end != null && ranOutHere && end + pause * 60_000L > now) {
            val until = limits.at?.plusNanos((end + pause * 60_000L - now) * 1_000_000)
            return Prompt.Blocked(pkg, until?.let { it.hour * 60 + it.minute })
        }
        limits.closed(pkg, grant)?.let { return it }
        caps.firstOrNull { it !in grant?.caps.orEmpty() }?.let { return Prompt.LimitUp(pkg, it) }
        return when {
            running -> null
            !limits.timed(pkg) -> null
            end == null || pause > 0 -> Prompt.Ask(pkg)
            // The time ran out while the user was here.
            !reopening && entered(pkg) < end -> Prompt.TimeUp(pkg)
            // Closing and immediately reopening must not skip the extension delay.
            ranOut[pkg] == end && now - end < 60_000 -> Prompt.TimeUp(pkg)
            // It ran out while they were elsewhere, or long ago: this is a new visit.
            else -> Prompt.Ask(pkg)
        }
    }

    /** Whether [pkg] is out of time, wherever it is: a small floating player is not in front. */
    fun isOver(pkg: String, now: Long, limits: Limits): Boolean {
        if (limits.timed(pkg) && endsAt[pkg].let { it != null && it <= now }) return true
        // An app that would only ask has not used anything up.
        return promptFor(pkg, now, limits).let { it != null && it !is Prompt.Ask }
    }

    fun isRunning(pkg: String, now: Long): Boolean = (endsAt[pkg] ?: 0) > now

    /** Milliseconds left in the running session of [pkg]. */
    fun remaining(pkg: String, now: Long): Long? = endsAt[pkg]?.minus(now)?.takeIf { it > 0 }

    /** The session that ends first for the app in front: milliseconds left, and how many there were. */
    fun running(now: Long): Pair<Long, Long>? = setOfNotNull(foreground, within)
        .mapNotNull { pkg -> remaining(pkg, now)?.let { it to maxOf(it, lengths[pkg] ?: it) } }.minByOrNull { it.first }

    /** Whether moving from [current] to [next] lifts or weakens a limit that is blocking an app right now. */
    fun loosensActiveBlock(now: Long, current: Limits, next: Limits): Boolean =
        (current.rules.limited - current.exempt).any { pkg -> loosensActiveBlockFor(pkg, now, current, next) }

    private fun loosensActiveBlockFor(pkg: String, now: Long, current: Limits, next: Limits): Boolean {
        val closedBefore = current.closedEnd(pkg)
        if (closedBefore != null) {
            val closedAfter = next.closedEnd(pkg)
            if (closedAfter == null || closedAfter < closedBefore) return true
        }
        val before = opening(pkg, now, current) ?: return false
        if (before is Prompt.Ask) return false
        val after = opening(pkg, now, next)
        if (after == null || after is Prompt.Ask) return true
        if (before !is Prompt.Blocked && next.extraMinutes(pkg) > current.extraMinutes(pkg)) return true
        return when (before) {
            is Prompt.Blocked -> after !is Prompt.Blocked ||
                before.until == null && after.until != null ||
                before.until != null && next.breakMinutes(pkg) < current.breakMinutes(pkg)
            is Prompt.Closed -> after is Prompt.LimitUp
            is Prompt.LimitUp -> false
            else -> false
        }
    }

    /** How long until the answer of [prompt] can change on its own for the app in front. */
    fun nextCheck(now: Long, limits: Limits): Long? {
        val key = foreground ?: return null
        return setOfNotNull(key, within).mapNotNull { pkg ->
            listOfNotNull(remaining(pkg, now), limits.nextBudgetIn(pkg), limits.closesIn(pkg), limits.dayEndsIn).minOrNull()
        }.minOrNull()
    }

    /** How long until a real session, daily budget, or closed-hours deadline ends for the app in front (for the 1-minute warning). */
    fun nextLimitEnd(now: Long, limits: Limits): Long? {
        val key = foreground ?: return null
        return setOfNotNull(key, within).mapNotNull { pkg ->
            listOfNotNull(remaining(pkg, now), limits.nextBudgetIn(pkg), limits.closesIn(pkg)).minOrNull()
        }.minOrNull()
    }

    private companion object {
        const val MAX_BREAK_MS = Friction.MAX_REST * 60_000L
    }
}

/** Opening and extension prompts use the same daily counts. Adaptive replaces the simple visit increment. */
fun waitFor(prompt: Prompt, use: AppDay, rules: Rules = Rules()): Int {
    if (prompt.pastLimit && rules.extensions.available(use.extended) == 0) return 0
    val base = when (prompt) {
        is Prompt.Ask, is Prompt.TimeUp -> rules.waitOf(prompt.pkg)
        is Prompt.Closed -> 30
        is Prompt.LimitUp -> 15
        is Prompt.Blocked -> return 0
    }
    val adaptive = rules.adaptive && prompt.pkg in rules.timed
    val visits = if (adaptive || rules.growing && prompt is Prompt.Ask) Rules.GROWS * use.opens.toLong() else 0L
    val time = if (adaptive) 5L * (use.minutes / 15) else 0L
    val extensions = if (adaptive || prompt.pastLimit) 10L * use.extended else 0L
    return (base + visits + time + extensions).coerceIn(1L, if (adaptive) 120L else 60L).toInt()
}
