package app.lessphone.core

import androidx.compose.runtime.Immutable
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.serialization.Serializable

@Serializable enum class Arrival { Now, Later, Never }

/** Which notifications may interrupt, and when the rest arrive. */
@Immutable
@Serializable
data class Quiet(
    val on: Boolean = false,
    /** Delivery times in minutes after midnight, in order. */
    val times: List<Int> = listOf(8 * 60, 13 * 60, 19 * 60),
    /** For apps without a choice of their own. */
    val others: Arrival = Arrival.Now,
    val apps: Map<String, Arrival> = emptyMap(),
    /** Conversations that always get through, as [Note.who]. */
    val people: Set<String> = emptySet(),
) {
    fun arrival(pkg: String): Arrival = apps[pkg] ?: others

    /** Fit to be shown and counted with, whatever a file said. */
    fun checked() = copy(times = times.map { it.mod(DAY_MINUTES) }.distinct().sorted())

    fun withArrival(pkg: String, arrival: Arrival): Quiet =
        copy(apps = if (arrival == others) apps - pkg else apps + (pkg to arrival))
}

/** The facts about a notification that decide its fate. Its text is looked at here and kept nowhere. */
data class Note(
    val pkg: String,
    val title: String = "",
    val text: String = "",
    /** Calls, alarms, navigation, timers, music and anything ongoing. */
    val urgent: Boolean = false,
    /** Android 15 and later hide sign-in codes from apps like this one. */
    val redacted: Boolean = false,
    val summary: Boolean = false,
) {
    val who: String get() = "$pkg|$title"
}

sealed interface Verdict {
    data object Pass : Verdict
    data object Drop : Verdict
    data class Hold(val ms: Long) : Verdict
}

/** For this long after a delivery time everything passes, so what was held can come back. */
private const val DELIVERY_MINUTES = 5

fun judge(note: Note, quiet: Quiet, now: LocalDateTime): Verdict {
    if (note.summary || note.urgent || note.redacted || looksLikeCode("${note.title} ${note.text}")) return Verdict.Pass
    if (note.who in quiet.people) return Verdict.Pass
    val rule = if (quiet.on) quiet.arrival(note.pkg) else Arrival.Now
    if (rule == Arrival.Never) return Verdict.Drop
    if (rule == Arrival.Now || quiet.times.isEmpty() || delivering(quiet.times, now)) return Verdict.Pass
    return Verdict.Hold(msToNext(quiet.times, now))
}

fun delivering(times: List<Int>, now: LocalDateTime): Boolean {
    val minute = now.hour * 60 + now.minute
    return times.any { (minute - it + DAY_MINUTES) % DAY_MINUTES < DELIVERY_MINUTES }
}

/** Lands a few seconds inside the delivery, never just before it. */
fun msToNext(times: List<Int>, now: LocalDateTime): Long {
    val zone = ZoneId.systemDefault()
    val start = now.atZone(zone).toInstant()
    val today = now.toLocalDate()
    val waitMs = times.minOf { minute ->
        val sameDay = today.atStartOfDay().plusMinutes(minute.toLong())
        val target = if (sameDay > now) sameDay else today.plusDays(1).atStartOfDay().plusMinutes(minute.toLong())
        Duration.between(start, target.atZone(zone).toInstant()).toMillis().coerceAtLeast(1L)
    }
    return waitMs + 3_000
}

private const val DAY_MINUTES = 24 * 60

private val digits = Regex("(?<![\\d.,:/+])(?<!\\d-)(?:\\d{4,8}|\\d{3}[ -]\\d{3})(?![\\d.,:/-]?\\d)")
private val codeWords = Regex(
    "\\b(\\w*codes?|codigos?|otp|tan|pin|password|contrasena|clave|verif\\w*|2fa|login|log in|sign.?in|acceso|" +
        "einmal\\w*|passwort|kennwort|anmeld\\w*|senha|palavra.passe|autentic\\w*|mot de passe|connexion|authentif\\w*)\\b",
)

/** Errs towards letting things through: a missed code costs more than a stray interruption. */
fun looksLikeCode(text: String): Boolean = digits.containsMatchIn(text) && codeWords.containsMatchIn(normalize(text))
