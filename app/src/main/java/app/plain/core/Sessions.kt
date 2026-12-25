package app.plain.core

import kotlinx.serialization.Serializable

/** What the user should be shown for the app in front of them. */
sealed interface Prompt {
    val pkg: String

    data class Ask(override val pkg: String) : Prompt
    data class TimeUp(override val pkg: String) : Prompt

    /** Today's minutes are used up. */
    data class LimitUp(override val pkg: String) : Prompt

    /** Closed by the mode that is on. [until] is wall-clock time, or null until the user ends the mode. */
    data class Closed(override val pkg: String, val mode: String, val until: Long?) : Prompt
}

/** Everything a decision depends on, gathered by the caller. */
class Limits(
    val rules: Rules,
    val mode: ActiveMode?,
    /** Packages that must always open: phone, settings, emergency, this app. */
    val exempt: Set<String> = emptySet(),
    val usedMs: (String) -> Long = { 0 },
) {
    fun closed(pkg: String) = pkg !in exempt && mode != null && pkg in mode.mode.closed
    fun timed(pkg: String) = pkg !in exempt && pkg in rules.timed

    /** Null without a daily limit; zero or less once it is used up. */
    fun left(pkg: String): Long? =
        if (pkg in exempt) null else rules.budgets[pkg]?.let { it * 60_000L - usedMs(pkg) }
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

    val snapshot: Map<String, Long> get() = endsAt.toMap()

    fun start(pkg: String, now: Long, minutes: Int) {
        endsAt.values.removeAll { it <= now }
        endsAt[pkg] = now + minutes * 60_000L
    }

    fun onForeground(pkg: String, now: Long) {
        if (pkg != foreground) {
            // Coming back after time ran out elsewhere is a fresh start, not "Time's up".
            endsAt[pkg]?.let { if (it <= now) endsAt.remove(pkg) }
        }
        foreground = pkg
    }

    fun prompt(now: Long, limits: Limits): Prompt? = foreground?.let { promptFor(it, now, limits) }

    /** The answer for an app that is about to open. Time that ran out earlier does not count against it. */
    fun opening(pkg: String, now: Long, limits: Limits): Prompt? {
        if (!isRunning(pkg, now)) endsAt.remove(pkg)
        return promptFor(pkg, now, limits)
    }

    /** A running session always wins: it was asked for. */
    private fun promptFor(pkg: String, now: Long, limits: Limits): Prompt? {
        val end = endsAt[pkg]
        if (end != null && end > now) return null
        if (limits.closed(pkg)) return Prompt.Closed(pkg, limits.mode!!.mode.name, limits.mode.until)
        val left = limits.left(pkg)
        return when {
            left != null && left <= 0 -> Prompt.LimitUp(pkg)
            !limits.timed(pkg) -> null
            end == null -> Prompt.Ask(pkg)
            else -> Prompt.TimeUp(pkg)
        }
    }

    fun isRunning(pkg: String, now: Long): Boolean = (endsAt[pkg] ?: 0) > now

    /** Milliseconds left in the running session of [pkg]. */
    fun remaining(pkg: String, now: Long): Long? = endsAt[pkg]?.minus(now)?.takeIf { it > 0 }

    /** How long until the answer of [prompt] can change on its own for the app in front. */
    fun nextCheck(now: Long, limits: Limits): Long? {
        val pkg = foreground ?: return null
        // A session runs to its end even past the daily limit; the limit is looked at again then.
        return remaining(pkg, now) ?: limits.left(pkg)?.takeIf { it > 0 }
    }
}

/** Extra time gets slower to get: ten seconds more for each time it was asked for today. */
fun waitFor(prompt: Prompt, pauseSeconds: Int, extendedToday: Int): Int = when (prompt) {
    is Prompt.Ask -> pauseSeconds
    is Prompt.TimeUp -> (pauseSeconds + 10 * extendedToday).coerceAtMost(60)
    is Prompt.LimitUp, is Prompt.Closed -> (maxOf(pauseSeconds, 15) + 10 * extendedToday).coerceAtMost(60)
}
