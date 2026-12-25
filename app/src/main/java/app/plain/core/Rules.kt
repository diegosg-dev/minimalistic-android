package app.plain.core

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/** Everything that limits the user, and nothing that only changes how things look. */
@Immutable
@Serializable
data class Rules(
    /** Package names that ask "How long?" before opening. */
    val timed: Set<String> = emptySet(),
    /** Minutes a day, by package name. */
    val budgets: Map<String, Int> = emptyMap(),
    val pauseSeconds: Int = 0,
    /** Minutes blocked after a session. A daily limit stays blocked until tomorrow. */
    val breaks: Map<String, Int> = emptyMap(),
    val waits: Map<String, Int> = emptyMap(),
    val hours: List<Hours> = emptyList(),
    /** Loosening any of this waits a day. Tightening never does. */
    val slowToLoosen: Boolean = false,
) {

    fun withBudget(pkg: String, minutes: Int?): Rules =
        copy(budgets = if (minutes == null) budgets - pkg else budgets + (pkg to minutes))

    fun withWait(pkg: String, seconds: Int): Rules =
        copy(waits = if (seconds <= 0) waits - pkg else waits + (pkg to seconds))

    fun withBreak(pkg: String, minutes: Int): Rules =
        copy(breaks = if (minutes <= 0) breaks - pkg else breaks + (pkg to minutes))

    fun withHours(changed: Hours): Rules = copy(hours = hours.map { if (it.key == changed.key) changed else it })

    /** The longer of the app's own wait and the one for every question. */
    fun waitOf(pkg: String): Int = maxOf(pauseSeconds, waits[pkg] ?: 0)

    /** Everything any of these rules touches. */
    val limited: Set<String> get() = timed + budgets.keys + waits.keys + hours.flatMap { it.apps }

    /** Fit to be shown and counted with, whatever a file said. A typo in one must not shut an app for years. */
    fun checked(): Rules = copy(
        budgets = budgets.mapValues { it.value.coerceIn(0, Hours.DAY) },
        pauseSeconds = pauseSeconds.coerceIn(0, MAX_WAIT),
        breaks = breaks.mapValues { it.value.coerceIn(0, MAX_BREAK) },
        waits = waits.mapValues { it.value.coerceIn(0, MAX_WAIT) },
        hours = hours.map { it.checked() }.distinctBy { it.key },
    )

    fun toggledTimed(pkg: String): Rules = copy(timed = if (pkg in timed) timed - pkg else timed + pkg)

    companion object {
        /** Seconds. */
        const val MAX_WAIT = 60
        /** Minutes. */
        const val MAX_BREAK = 30
    }
}

/** The stricter of the two in every respect; what holds while a looser [wanted] is still waiting. */
fun Rules.strictestWith(wanted: Rules): Rules = Rules(
    timed = timed + wanted.timed,
    budgets = (budgets.keys + wanted.budgets.keys).associateWith { pkg -> listOfNotNull(budgets[pkg], wanted.budgets[pkg]).min() },
    pauseSeconds = maxOf(pauseSeconds, wanted.pauseSeconds),
    breaks = (breaks.keys + wanted.breaks.keys).associateWith { pkg -> maxOf(breaks[pkg] ?: 0, wanted.breaks[pkg] ?: 0) },
    waits = (waits.keys + wanted.waits.keys).associateWith { pkg -> maxOf(waits[pkg] ?: 0, wanted.waits[pkg] ?: 0) },
    // Hours that still close something the wanted ones do not stay beside them.
    hours = wanted.hours + hours.filterNot { old -> old.apps.isEmpty() || wanted.hours.any { it.covers(old) } },
    slowToLoosen = slowToLoosen || wanted.slowToLoosen,
)
