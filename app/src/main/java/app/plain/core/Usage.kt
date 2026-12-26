package app.plain.core

import androidx.compose.runtime.Immutable
import java.time.LocalDate
import kotlin.math.abs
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
 * realtime, `date` is the local ISO date. Main thread only, but [stored] days may be read on another.
 */
class UsageLog(today: Day = Day(), private val stored: Lazy<List<Day>> = lazyOf(emptyList())) {
    constructor(today: Day, past: List<Day>) : this(today, lazyOf(past))

    var today: Day = today
        private set
    /** Set once it is no longer what was [stored]. */
    private var changed: List<Day>? = null
    var past: List<Day>
        get() = changed ?: stored.value
        private set(value) { changed = value }

    private var front: String? = null
    private var last: String? = null
    private var around: String? = null
    private var since = 0L

    /**
     * [pkg] is null when nothing countable is in front. With [paused] the user has not left: the screen
     * went off or Plain is asking something, so coming back is not a new opening. True when a new day began.
     * [owner] is the app that [pkg] is a part of.
     */
    fun onFront(
        pkg: String?, now: Long, date: String, paused: Boolean = false, sinceMidnight: Long = 0, owner: String? = pkg?.let(::ownerOf),
    ): Boolean {
        val rolled = settle(now, date, sinceMidnight)
        // Back from the short videos or a website in an app is not a new opening of that app.
        if (pkg != null && pkg != last && pkg != around) edit(pkg) { it.copy(opens = it.opens + 1) }
        if (!paused) {
            last = pkg
            around = owner
        }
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
    val week: WeekBack? = null,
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
        week = weekBack(today, past),
    )
}

/** The seven full days up to yesterday next to the seven before them, oldest first. Today is left out, as it is not over. */
@Immutable
data class WeekBack(
    val from: LocalDate,
    val days: List<Long>,
    val before: List<Long>,
    val declined: Int,
    /** Milliseconds more or less than the week before, by app, the biggest change first. */
    val changes: List<Pair<String, Long>>,
) {
    val ms: Long get() = days.sum()
    val change: Long get() = ms - before.sum()
}

/** Null unless every one of the fourteen days was counted: half a week would only look like progress. */
fun weekBack(today: Day, past: List<Day>): WeekBack? {
    val date = runCatching { LocalDate.parse(today.date) }.getOrNull() ?: return null
    val byDate = past.associateBy { it.date }
    val all = (14L downTo 1L).map { byDate[date.minusDays(it).toString()] ?: return null }
    val (before, week) = all.chunked(7)
    fun List<Day>.of(pkg: String) = sumOf { it.apps[pkg]?.ms ?: 0 }
    return WeekBack(
        from = date.minusDays(7),
        days = week.map { it.ms },
        before = before.map { it.ms },
        declined = week.sumOf { day -> day.apps.values.sumOf { it.declined } },
        changes = all.flatMap { it.apps.keys }.distinct().map { it to week.of(it) - before.of(it) }
            .filter { abs(it.second) >= WORTH_SAYING_MS }.sortedByDescending { abs(it.second) }.take(6),
    )
}

/** Less than this is no change at all. */
const val WORTH_SAYING_MS = 5 * 60_000L
