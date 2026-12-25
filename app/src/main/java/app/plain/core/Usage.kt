package app.plain.core

import androidx.compose.runtime.Immutable
import java.time.LocalDate
import kotlinx.serialization.Serializable

/** What happened with one app on one day. */
@Immutable
@Serializable
data class AppDay(val opens: Int = 0, val ms: Long = 0, val declined: Int = 0, val extended: Int = 0) {
    val minutes: Int get() = (ms / 60_000).toInt()

    operator fun plus(o: AppDay) = AppDay(opens + o.opens, ms + o.ms, declined + o.declined, extended + o.extended)
}

@Immutable
@Serializable
data class Day(val date: String = "", val apps: Map<String, AppDay> = emptyMap()) {
    val ms: Long get() = apps.values.sumOf { it.ms }

    /** Time in [pkg], including the short videos in it. */
    fun msOf(pkg: String): Long = apps.entries.sumOf { (key, use) -> if (key == pkg || ownerOf(key) == pkg) use.ms else 0 }
}

/**
 * Counts time in front and openings, on the phone only. Never reads a clock: `now` is elapsed
 * realtime, `date` is the local ISO date. Main thread only.
 */
class UsageLog(today: Day = Day(), past: List<Day> = emptyList()) {
    var today: Day = today
        private set
    var past: List<Day> = past
        private set

    private var front: String? = null
    private var last: String? = null
    private var since = 0L

    /**
     * [pkg] is null when nothing countable is in front. With [paused] the user has not left: the screen
     * went off or Plain is asking something, so coming back is not a new opening. True when a new day began.
     */
    fun onFront(pkg: String?, now: Long, date: String, paused: Boolean = false, sinceMidnight: Long = 0): Boolean {
        val rolled = settle(now, date, sinceMidnight)
        // Back from the short videos in an app is not a new opening of that app.
        if (pkg != null && pkg != last && pkg != last?.let(::ownerOf)) edit(pkg) { it.copy(opens = it.opens + 1) }
        if (!paused) last = pkg
        front = pkg
        return rolled
    }

    /** Moves the time since the last call into the log. */
    fun settle(now: Long, date: String, sinceMidnight: Long = 0): Boolean {
        val rolled = today.date != date
        val ms = (now - since).coerceAtLeast(0)
        since = now
        val afterMidnight = if (rolled) minOf(ms, sinceMidnight) else 0
        add(ms - afterMidnight)
        if (rolled) {
            val ended = if (today.date.isNotEmpty() && today.apps.isNotEmpty()) past + today else past
            // Travelling west or changing the date can bring back a day that had ended. It goes on where it stopped.
            today = ended.firstOrNull { it.date == date } ?: Day(date)
            past = ended.filter { it.date != date }.takeLast(KEEP)
            add(afterMidnight)
        }
        return rolled
    }

    private fun add(ms: Long) {
        val pkg = front ?: return
        if (ms > 0) edit(pkg) { it.copy(ms = it.ms + ms) }
    }

    fun declined(pkg: String) = edit(pkg) { it.copy(declined = it.declined + 1) }

    fun extended(pkg: String) = edit(pkg) { it.copy(extended = it.extended + 1) }

    fun of(pkg: String): AppDay = today.apps[pkg] ?: AppDay()

    /** Null until there is a minute worth showing. */
    fun spent(pkg: String): Spent? {
        val from = runCatching { LocalDate.parse(today.date).minusDays(6).toString() }.getOrDefault("")
        // ISO dates sort like dates.
        val week = today.msOf(pkg) + past.filter { it.date >= from }.sumOf { it.msOf(pkg) }
        return if (week < 60_000) null else Spent(today.msOf(pkg), week)
    }

    fun clear(keepToday: Boolean = false) {
        if (!keepToday) today = Day(today.date)
        past = emptyList()
    }

    private fun edit(pkg: String, change: (AppDay) -> AppDay) {
        today = today.copy(apps = today.apps + (pkg to change(of(pkg))))
    }

    companion object {
        const val KEEP = 34
    }
}

/** Milliseconds spent in one app. */
@Immutable
data class Spent(val today: Long, val week: Long)

/** The last seven days against the seven before, for the weekly look back. */
@Immutable
data class Review(
    val days: List<Day>,
    val top: List<Pair<String, AppDay>>,
    val total: AppDay,
    /** Average per recorded day in the week before, or null without enough history. */
    val before: Long?,
)

fun review(today: Day, past: List<Day>): Review {
    val all = past + today
    val week = all.takeLast(7)
    val earlier = all.dropLast(7).takeLast(7)
    val sums = LinkedHashMap<String, AppDay>()
    for (day in week) for ((pkg, use) in day.apps) sums[pkg] = (sums[pkg] ?: AppDay()) + use
    return Review(
        days = week,
        top = sums.toList().sortedByDescending { it.second.ms },
        total = sums.values.fold(AppDay(), AppDay::plus),
        before = if (earlier.size < 3) null else earlier.sumOf { it.ms } / earlier.size,
    )
}
