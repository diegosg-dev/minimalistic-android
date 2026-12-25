package app.plain.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "Friday, 25th December" in English; elsewhere the locale's own [pattern]. */
fun formatDate(date: LocalDate, locale: Locale, pattern: String): String =
    if (locale.language == "en") {
        val weekday = date.format(DateTimeFormatter.ofPattern("EEEE", locale))
        val month = date.format(DateTimeFormatter.ofPattern("MMMM", locale))
        "$weekday, ${date.dayOfMonth}${ordinal(date.dayOfMonth)} $month"
    } else {
        date.format(DateTimeFormatter.ofPattern(pattern, locale)).replaceFirstChar { it.titlecase(locale) }
    }

internal fun ordinal(day: Int): String = when {
    day in 11..13 -> "th"
    day % 10 == 1 -> "st"
    day % 10 == 2 -> "nd"
    day % 10 == 3 -> "rd"
    else -> "th"
}
