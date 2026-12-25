package app.plain.core

import androidx.compose.runtime.Immutable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.serialization.Serializable

/** Weekly hours. [start] and [end] are minutes after midnight; an end before the start is the next morning. */
@Immutable
@Serializable
data class Schedule(val days: Set<Int>, val start: Int, val end: Int) {
    private val overnight get() = end <= start

    /** When the stretch that contains [at] ends, or null outside the schedule. */
    fun endFor(at: LocalDateTime): LocalDateTime? {
        val minute = at.hour * 60 + at.minute
        val today = at.toLocalDate()
        return when {
            !overnight -> if (today.runs() && minute in start until end) today.at(end) else null
            today.runs() && minute >= start -> today.plusDays(1).at(end)
            today.minusDays(1).runs() && minute < end -> today.at(end)
            else -> null
        }
    }

    /** The next start after [at], for waking up on time. */
    fun nextStart(at: LocalDateTime): LocalDateTime? = (0L..7L)
        .map { at.toLocalDate().plusDays(it) }
        .filter { it.runs() }
        .map { it.at(start) }
        .firstOrNull { it > at }

    private fun LocalDate.runs() = dayOfWeek.value in days
    private fun LocalDate.at(minute: Int) = atStartOfDay().plusMinutes(minute.toLong())

    companion object {
        val WEEKDAYS = (DayOfWeek.MONDAY.value..DayOfWeek.FRIDAY.value).toSet()
        val EVERY_DAY = (DayOfWeek.MONDAY.value..DayOfWeek.SUNDAY.value).toSet()
    }
}

/** A different phone for a part of the day. */
@Immutable
@Serializable
data class Mode(
    val id: String,
    val name: String,
    /** App ids shown on home instead of the usual ones. Empty keeps the usual ones. */
    val home: List<String> = emptyList(),
    /** Package names that stay closed. */
    val closed: Set<String> = emptySet(),
    /** Hold notifications back until the mode ends. */
    val quiet: Boolean = false,
    val schedule: Schedule? = null,
) {
    /** Whether removing this mode would loosen anything. */
    val limits: Boolean get() = closed.isNotEmpty()
}

/** The user's own choice, which wins over schedules. Without an [id] it means "no mode for now". */
@Immutable
@Serializable
data class ModeRun(val id: String?, val until: Long? = null)

@Immutable
data class ActiveMode(val mode: Mode, /** Null when it runs until the user stops it. */ val until: Long?)

/** With limits that are slow to loosen, a mode that closes apps runs until its end. */
fun ActiveMode.isFixed(rules: Rules): Boolean = rules.slowToLoosen && until != null && mode.limits

fun activeMode(modes: List<Mode>, run: ModeRun?, now: Long, zone: ZoneId = ZoneId.systemDefault()): ActiveMode? {
    if (run != null && (run.until == null || now < run.until)) {
        if (run.id == null) return null
        modes.firstOrNull { it.id == run.id }?.let { return ActiveMode(it, run.until) }
    }
    val local = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone)
    return modes.firstNotNullOfOrNull { mode ->
        mode.schedule?.endFor(local)?.let { ActiveMode(mode, it.atZone(zone).toInstant().toEpochMilli()) }
    }
}

/** When [activeMode] may next give a different answer, or null if only the user can change it. */
fun nextModeChange(modes: List<Mode>, run: ModeRun?, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
    val local = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone)
    val scheduled = modes.flatMap { listOfNotNull(it.schedule?.endFor(local), it.schedule?.nextStart(local)) }
        .map { it.atZone(zone).toInstant().toEpochMilli() }
    return (scheduled + listOfNotNull(run?.until)).filter { it > now }.minOrNull()
}
