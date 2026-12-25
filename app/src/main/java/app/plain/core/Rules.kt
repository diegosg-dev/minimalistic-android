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
    val modes: List<Mode> = emptyList(),
    /** Loosening any of this waits a day. Tightening never does. */
    val slowToLoosen: Boolean = false,
) {
    fun mode(id: String?): Mode? = modes.firstOrNull { it.id == id }

    fun withBudget(pkg: String, minutes: Int?): Rules =
        copy(budgets = if (minutes == null) budgets - pkg else budgets + (pkg to minutes))

    fun toggledTimed(pkg: String): Rules = copy(timed = if (pkg in timed) timed - pkg else timed + pkg)

    /** Replaces the mode with the same id, or adds it at the end. */
    fun withMode(mode: Mode): Rules =
        if (modes.any { it.id == mode.id }) copy(modes = modes.map { if (it.id == mode.id) mode else it })
        else copy(modes = modes + mode)

    fun withoutMode(id: String): Rules = copy(modes = modes.filterNot { it.id == id })
}

/** The stricter of the two in every respect; what holds while a looser [wanted] is still waiting. */
fun Rules.strictestWith(wanted: Rules): Rules = Rules(
    timed = timed + wanted.timed,
    budgets = (budgets.keys + wanted.budgets.keys).associateWith { pkg -> listOfNotNull(budgets[pkg], wanted.budgets[pkg]).min() },
    pauseSeconds = maxOf(pauseSeconds, wanted.pauseSeconds),
    modes = modes.filter { old -> old.limits && wanted.mode(old.id) == null } + wanted.modes.map { new ->
        val old = mode(new.id) ?: return@map new
        new.copy(closed = old.closed + new.closed, schedule = old.schedule ?: new.schedule)
    },
    slowToLoosen = slowToLoosen || wanted.slowToLoosen,
)
