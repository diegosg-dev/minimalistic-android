package app.plain.core

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.serialization.Serializable

/** What the user should be shown for the app in front of them. */
sealed interface Prompt {
    val pkg: String

    data class Ask(override val pkg: String) : Prompt
    data class TimeUp(override val pkg: String) : Prompt

    /** Today's minutes are used up. */
    data class LimitUp(override val pkg: String) : Prompt

    /** A mandatory break, or the rest of the day when until is null. */
    data class Blocked(override val pkg: String, val until: Int?) : Prompt

    /** Closed [until] a minute of the day, or for good without one. [far] is the same in wall-clock time, when that is not today. */
    data class Closed(override val pkg: String, val until: Int?, val far: Long? = null) : Prompt
}

/** Whether going on means going past a limit, rather than just answering. */
val Prompt.pastLimit: Boolean get() = this !is Prompt.Ask

/** Everything a decision depends on, gathered by the caller. */
class Limits(
    val rules: Rules,
    /** Packages that must always open: phone, settings, emergency, this app. */
    val exempt: Set<String> = emptySet(),
    /** The local time, for closed hours. */
    val at: LocalDateTime? = null,
    val usedMs: (String) -> Long = { 0 },
) {
    private fun hoursOf(pkg: String) = if (pkg in exempt) emptyList() else rules.hours.filter { pkg in it.apps }

    fun closed(pkg: String): Prompt.Closed? {
        if (pkg !in exempt && rules.budget(pkg) == 0) return Prompt.Closed(pkg, null)
        val now = at ?: return null
        val zone = ZoneId.systemDefault()
        val blocked = rules.blockedUntil[pkg]?.takeIf { pkg !in exempt }?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone) }?.takeIf { it > now }
        val end = (hoursOf(pkg).mapNotNull { it.endFor(now) } + listOfNotNull(blocked)).maxOrNull() ?: return null
        // The next morning needs no date. Anything later does.
        val far = if (end < now.plusHours(18)) null else end.atZone(zone).toInstant().toEpochMilli()
        return Prompt.Closed(pkg, end.hour * 60 + end.minute, far)
    }

    /** Milliseconds until the next closed hours of [pkg]. */
    fun closesIn(pkg: String): Long? = at?.let { now -> hoursOf(pkg).mapNotNull { it.msToStart(now) }.minOrNull() }

    fun timed(pkg: String) = pkg !in exempt && pkg in rules.timed

    fun breakMinutes(pkg: String) = if (pkg in exempt || !rules.block) 0 else rules.friction.rest

    /** Null without a daily limit; zero or less once it is used up. */
    fun left(pkg: String): Long? =
        if (pkg in exempt) null else rules.budget(pkg)?.let { it * 60_000L - usedMs(pkg) }
}

/** Time budgets by package. Times are elapsed-realtime, so they are only valid within one [boot]. */
@Serializable
data class SavedSessions(val boot: Int = -1, val endsAt: Map<String, Long> = emptyMap())

/**
 * Decides when to ask "How long?" and when time is up. Holds no Android types and never reads a
 * clock itself. Main thread only.
 */
class SessionTracker(saved: Map<String, Long> = emptyMap()) {
    private val endsAt = saved.toMutableMap()

    var foreground: String? = null
        private set

    /** The app around [foreground], when that is only a part of one. */
    var within: String? = null
        private set

    /** How long running sessions were at first. Only for showing, so it need not survive a restart. */
    private val lengths = mutableMapOf<String, Long>()

    val snapshot: Map<String, Long> get() = endsAt.toMap()

    fun start(pkg: String, now: Long, minutes: Int) = startMs(pkg, now, minutes * 60_000L)

    fun startMs(pkg: String, now: Long, duration: Long) {
        endsAt.values.removeAll { now - it >= MAX_BREAK_MS }
        endsAt[pkg] = now + duration
        lengths[pkg] = duration
    }

    /** Forgets the time that was given to [pkg]. */
    fun stop(pkg: String) {
        endsAt -= pkg
        lengths -= pkg
        ranOut -= pkg
    }

    private var enteredAt = 0L

    /** The screen went dark. Whatever is in front afterwards has been come back to. */
    private var away = false

    /** The end of the last session of each app that ran out in front of the user. */
    private val ranOut = mutableMapOf<String, Long>()

    fun leftAlone() { away = true }

    fun onForeground(pkg: String, now: Long, owner: String = ownerOf(pkg)) {
        if (pkg != foreground || away) enteredAt = now
        away = false
        foreground = pkg
        within = owner.takeIf { it != pkg }
    }

    fun prompt(now: Long, limits: Limits): Prompt? = foreground?.let { key ->
        if (away) { enteredAt = now; away = false }
        // Short videos and websites answer to their own limits first, then to those of the app they are in.
        promptFor(key, now, limits) ?: within?.let { promptFor(it, now, limits) }
    }

    fun opening(pkg: String, now: Long, limits: Limits): Prompt? =
        promptFor(pkg, now, limits, reopening = true)

    private fun promptFor(pkg: String, now: Long, limits: Limits, reopening: Boolean = false): Prompt? {
        val end = endsAt[pkg]
        val pause = limits.breakMinutes(pkg)
        val left = limits.left(pkg)
        if (pause > 0 && (limits.rules.budget(pkg) ?: 0) > 0 && left != null && left <= 0) return Prompt.Blocked(pkg, null)
        if (end != null && end > now) return null
        if (pause > 0 && limits.timed(pkg) && end != null && end + pause * 60_000L > now) {
            val until = limits.at?.plusNanos((end + pause * 60_000L - now) * 1_000_000)
            return Prompt.Blocked(pkg, until?.let { it.hour * 60 + it.minute })
        }
        limits.closed(pkg)?.let { return it }
        return when {
            left != null && left <= 0 -> Prompt.LimitUp(pkg)
            !limits.timed(pkg) -> null
            end == null || pause > 0 -> Prompt.Ask(pkg)
            // The time ran out while the user was here.
            !reopening && enteredAt < end -> Prompt.TimeUp(pkg).also { ranOut[pkg] = end }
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

    /** How long until the answer of [prompt] can change on its own for the app in front. */
    fun nextCheck(now: Long, limits: Limits): Long? {
        val key = foreground ?: return null
        return setOfNotNull(key, within).mapNotNull { pkg ->
            // A mandatory daily stop can cut a running session short.
            remaining(pkg, now)?.let { running ->
                if (limits.breakMinutes(pkg) > 0) minOf(running, limits.left(pkg) ?: running) else running
            } ?: listOfNotNull(limits.left(pkg)?.takeIf { it > 0 }, limits.closesIn(pkg)).minOrNull()
        }.minOrNull()
    }

    private companion object {
        const val MAX_BREAK_MS = Friction.MOST * 60_000L
    }
}

/** Seconds to wait. Extra time gets slower to get: ten seconds more for each time it was asked for today. */
fun waitFor(prompt: Prompt, extendedToday: Int, rules: Rules = Rules()): Int = when (prompt) {
    is Prompt.Ask -> rules.waitOf(prompt.pkg)
    is Prompt.Blocked -> 0
    is Prompt.Closed -> (30 + 10 * extendedToday).coerceAtMost(60)
    is Prompt.TimeUp -> (rules.waitOf(prompt.pkg) + 10 * extendedToday).coerceAtMost(60)
    is Prompt.LimitUp -> (15 + 10 * extendedToday).coerceAtMost(60)
}
