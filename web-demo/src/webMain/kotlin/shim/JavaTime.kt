@file:Suppress("PackageDirectoryMismatch")
package java.time

import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import shim.Js
import shim.System

private const val DAY_NANOS = 86_400_000_000_000L
private fun two(n: Int) = n.toString().padStart(2, '0')

enum class DayOfWeek {
    MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY;

    val value: Int get() = ordinal + 1

    // 5 January 1970 was a Monday.
    fun getDisplayName(style: TextStyle, locale: Locale): String = Js.formatUtc(
        (4.0 + ordinal) * 86_400_000, locale.tag,
        when (style) { TextStyle.NARROW -> "weekday:narrow"; TextStyle.SHORT -> "weekday:short"; TextStyle.FULL -> "weekday:long" },
    )

    companion object { fun of(value: Int) = entries[value - 1] }
}

/** Only what the app uses, counted in days since 1970. */
class LocalDate private constructor(val epochDay: Long) : Comparable<LocalDate> {
    private val parts by lazy { Js.isoDate(epochDay * 86_400_000.0).split('-').map { it.toInt() } }
    val year get() = parts[0]
    val monthValue get() = parts[1]
    val dayOfMonth get() = parts[2]
    val dayOfWeek: DayOfWeek get() = DayOfWeek.entries[(epochDay + 3).mod(7)]
    fun plusDays(n: Long) = LocalDate(epochDay + n)
    fun minusDays(n: Long) = LocalDate(epochDay - n)
    fun atStartOfDay() = LocalDateTime(epochDay, 0)
    fun format(f: DateTimeFormatter) = f.format(this)
    override fun compareTo(other: LocalDate) = epochDay.compareTo(other.epochDay)
    override fun equals(other: Any?) = other is LocalDate && other.epochDay == epochDay
    override fun hashCode() = epochDay.hashCode()
    override fun toString() = Js.isoDate(epochDay * 86_400_000.0)

    companion object {
        fun ofEpochDay(day: Long) = LocalDate(day)
        fun now() = LocalDateTime.now().toLocalDate()
        fun parse(text: String): LocalDate {
            require(Regex("\\d{4}-\\d\\d-\\d\\d").matches(text)) { "Not a date: $text" }
            val ms = Js.parseUtc(text)
            require(ms.isFinite() && Js.isoDate(ms) == text) { "Not a date: $text" }
            return LocalDate((ms / 86_400_000).toLong())
        }
    }
}

class LocalTime private constructor(private val nanos: Long) {
    val hour get() = (nanos / 3_600_000_000_000).toInt()
    val minute get() = (nanos / 60_000_000_000 % 60).toInt()
    fun toNanoOfDay() = nanos
    fun format(f: DateTimeFormatter) = f.format(this)

    companion object {
        fun of(hour: Int, minute: Int) = LocalTime((hour * 60L + minute) * 60_000_000_000)
        fun ofNanoOfDay(n: Long) = LocalTime(n)
        fun now() = LocalDateTime.now().toLocalTime()
    }
}

class LocalDateTime(private val day: Long, private val nanos: Long) : Comparable<LocalDateTime> {
    val hour get() = toLocalTime().hour
    val minute get() = toLocalTime().minute
    val second get() = (nanos / 1_000_000_000 % 60).toInt()
    fun toLocalDate() = LocalDate.ofEpochDay(day)
    fun toLocalTime() = LocalTime.ofNanoOfDay(nanos)
    fun plusNanos(n: Long): LocalDateTime = (nanos + n).let { LocalDateTime(day + it.floorDiv(DAY_NANOS), it.mod(DAY_NANOS)) }
    fun plusMinutes(n: Long): LocalDateTime = LocalDateTime(day + n.floorDiv(1440L), nanos).plusNanos(n.mod(1440L) * 60_000_000_000)
    fun minusMinutes(n: Long) = plusMinutes(-n)
    fun plusHours(n: Long) = plusMinutes(n * 60)
    fun atZone(zone: ZoneId) = ZonedDateTime(this)
    internal fun wallMs() = day * 86_400_000.0 + nanos / 1_000_000
    internal fun minusTo(end: LocalDateTime): Long {
        val days = end.day - day
        if (days > 100_000_000L) return Long.MAX_VALUE
        if (days < -100_000_000L) return Long.MIN_VALUE
        return days * 86_400_000L + (end.nanos - nanos) / 1_000_000
    }
    override fun compareTo(other: LocalDateTime) = if (day != other.day) day.compareTo(other.day) else nanos.compareTo(other.nanos)
    override fun equals(other: Any?) = other is LocalDateTime && compareTo(other) == 0
    override fun hashCode() = 31 * day.hashCode() + nanos.hashCode()
    override fun toString() = if (this == MAX) "+999999999-12-31T23:59:59.999999999" else "${toLocalDate()}T${two(hour)}:${two(minute)}:${two(second)}"

    companion object {
        // Keep well within JS Date (±1e8 days) and Long millisecond range.
        val MAX = LocalDateTime(36_500_000L, DAY_NANOS - 1)
        fun ofInstant(at: Instant, zone: ZoneId): LocalDateTime {
            val wall = Js.toWall(at.ms.toDouble()).toLong()
            return LocalDateTime(wall.floorDiv(86_400_000L), wall.mod(86_400_000L) * 1_000_000)
        }
        fun now() = ofInstant(Instant(System.currentTimeMillis()), ZoneId)
    }
}

class ZonedDateTime(private val local: LocalDateTime) {
    fun toInstant() = Instant(Js.fromWall(local.wallMs()).toLong())
    fun toLocalTime() = local.toLocalTime()
}

class Instant(internal val ms: Long) : Comparable<Instant> {
    fun toEpochMilli() = ms
    override fun compareTo(other: Instant) = ms.compareTo(other.ms)
    override fun equals(other: Any?) = other is Instant && ms == other.ms
    override fun hashCode() = ms.hashCode()
    companion object {
        fun ofEpochMilli(ms: Long) = Instant(ms)
        fun now() = Instant(System.currentTimeMillis())
    }
}

/** There is only the zone of the browser. */
object ZoneId { fun systemDefault() = this }

class Duration(private val ms: Long) {
    fun toMillis() = ms
    companion object {
        fun between(a: LocalDateTime, b: LocalDateTime) = Duration(a.minusTo(b))
        fun between(a: Instant, b: Instant) = Duration(b.ms - a.ms)
    }
}
