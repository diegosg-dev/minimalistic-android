package app.plain.core

import kotlinx.serialization.Serializable

/** What the user should be shown for the app in front of them. */
sealed interface Prompt {
    val pkg: String

    data class Ask(override val pkg: String) : Prompt
    data class TimeUp(override val pkg: String) : Prompt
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

    fun prompt(now: Long, timed: Set<String>): Prompt? {
        val pkg = foreground?.takeIf { it in timed } ?: return null
        val end = endsAt[pkg] ?: return Prompt.Ask(pkg)
        return if (end <= now) Prompt.TimeUp(pkg) else null
    }

    fun isRunning(pkg: String, now: Long): Boolean = (endsAt[pkg] ?: 0) > now

    /** Milliseconds until the app in front runs out of time, if it is on a timer. */
    fun remaining(now: Long, timed: Set<String>): Long? =
        foreground?.takeIf { it in timed }?.let(endsAt::get)?.minus(now)?.takeIf { it > 0 }
}
