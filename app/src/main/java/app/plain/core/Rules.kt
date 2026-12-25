package app.plain.core

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/** Everything that limits the user, and nothing that only changes how things look. */
@Immutable
@Serializable
data class Rules(
    /** Package names that wait a moment and then ask "How long?" before opening. */
    val timed: Set<String> = emptySet(),
    /** Minutes a day, by package name. */
    val budgets: Map<String, Int> = emptyMap(),
    /** Whether an app whose time is up stays shut: for [BREAK] minutes, or until tomorrow after a daily limit. */
    val block: Boolean = false,
    val hours: List<Hours> = emptyList(),
    /** Loosening any of this waits a day. Tightening never does. */
    val slowToLoosen: Boolean = false,
) {

    fun withBudget(pkg: String, minutes: Int?): Rules =
        copy(budgets = if (minutes == null) budgets - pkg else budgets + (pkg to minutes))

    fun withHours(changed: Hours): Rules = copy(hours = hours.map { if (it.key == changed.key) changed else it })

    /** Everything any of these rules touches. */
    val limited: Set<String> get() = timed + budgets.keys + hours.flatMap { it.apps }

    /** Fit to be shown and counted with, whatever a file said. A typo in one must not shut an app for years. */
    fun checked(): Rules = copy(
        budgets = budgets.mapValues { it.value.coerceIn(0, Hours.DAY) },
        hours = hours.map { it.checked() }.distinctBy { it.key },
    )

    fun toggledTimed(pkg: String): Rules = copy(timed = if (pkg in timed) timed - pkg else timed + pkg)

    companion object {
        /** Seconds before an app can be opened. The same for all, so there is nothing to tune. */
        const val WAIT = 10
        /** Minutes an app stays shut after a session, with [block] on. */
        const val BREAK = 15
        /** What the wait offers before any time was chosen. */
        const val SESSION = 10
        /** A time this short is offered again as it is. */
        const val SHORT = 15
        /** Minutes that going past a limit gives. */
        const val EXTRA = 5
    }
}

/** The stricter of the two in every respect; what holds while a looser [wanted] is still waiting. */
fun Rules.strictestWith(wanted: Rules): Rules = Rules(
    timed = timed + wanted.timed,
    budgets = (budgets.keys + wanted.budgets.keys).associateWith { pkg -> listOfNotNull(budgets[pkg], wanted.budgets[pkg]).min() },
    block = block || wanted.block,
    // Hours that still close something the wanted ones do not stay beside them.
    hours = wanted.hours + hours.filterNot { old -> old.apps.isEmpty() || wanted.hours.any { it.covers(old) } },
    slowToLoosen = slowToLoosen || wanted.slowToLoosen,
)

/** The minutes to offer after [last] ones: about half of a long time, so that saying yes slowly comes to mean less. */
fun offerAfter(last: Int?): Int = when {
    last == null -> Rules.SESSION
    last <= Rules.SHORT -> last
    else -> maxOf(Rules.SHORT, last / 2 / 5 * 5)
}

/** Apps that are made to be hard to put down. Picked already when the wait is switched on, so that takes one tap. */
val distracting = setOf(
    "com.google.android.youtube", "com.instagram.android", "com.instagram.barcelona", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
    "com.facebook.katana", "com.facebook.lite", "com.reddit.frontpage", "com.twitter.android", "com.snapchat.android", "com.pinterest",
    "tv.twitch.android.app", "com.tumblr", "com.ninegag.android.app", "xyz.blueskyweb.app",
)
