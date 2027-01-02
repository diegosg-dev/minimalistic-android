package app.lessphone.core

import androidx.compose.runtime.Immutable
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.serialization.Serializable

/**
 * Weekly hours in which [apps] stay closed. [start] and [end] are minutes after midnight; an end that is
 * not after the start is the next day, and belongs to the day it started on.
 */
@Immutable
@Serializable
data class Hours(
    val key: String,
    /** 1 is Monday. */
    val days: Set<Int> = EVERY_DAY,
    val start: Int = 22 * 60,
    val end: Int = 7 * 60,
    val apps: Set<String> = emptySet(),
    /** What the user calls these hours, if anything. */
    val name: String = "",
) {
    /** When the stretch that contains [at] ends, or null outside these hours. */
    fun endFor(at: LocalDateTime): LocalDateTime? {
        val minute = at.hour * 60 + at.minute
        val today = at.toLocalDate()
        return when {
            end > start -> if (today.runs() && minute in start until end) today.at(end) else null
            today.runs() && minute >= start -> today.plusDays(1).at(end)
            today.minusDays(1).runs() && minute < end -> today.at(end)
            else -> null
        }
    }

    fun msToStart(at: LocalDateTime): Long? {
        val zone = ZoneId.systemDefault()
        val now = at.atZone(zone).toInstant()
        return (0L..7L)
            .map { at.toLocalDate().plusDays(it) }
            .firstOrNull { it.runs() && it.at(start) > at }
            ?.let { Duration.between(now, it.at(start).atZone(zone).toInstant()).toMillis().coerceAtLeast(1L) }
    }

    /** Whether everything [other] closes is closed by these hours too. */
    fun covers(other: Hours): Boolean {
        if (!apps.containsAll(other.apps)) return false
        val mine = week()
        return other.week().withIndex().all { (i, closed) -> !closed || mine[i] }
    }

    /** Every minute of a week, true while closed. */
    private fun week() = BooleanArray(7 * DAY).also { week ->
        val length = if (end > start) end - start else end + DAY - start
        for (day in days) for (m in 0 until length) week[((day - 1) * DAY + start + m) % week.size] = true
    }

    /** Fit to be shown and counted with, whatever a file said. */
    fun checked() = copy(days = days.filterTo(LinkedHashSet()) { it in EVERY_DAY }, start = start.mod(DAY), end = end.mod(DAY))

    private fun LocalDate.runs() = dayOfWeek.value in days
    private fun LocalDate.at(minute: Int) = atStartOfDay().plusMinutes(minute.toLong())

    companion object {
        const val DAY = 24 * 60
        val EVERY_DAY = (1..7).toSet()
        val WEEKDAYS = (1..5).toSet()
    }
}
