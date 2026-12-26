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
    /** Whether an app whose time is up stays shut: for [Friction.rest] minutes, or until tomorrow after a daily limit. */
    val block: Boolean = false,
    /** How hard it is to open the [timed] apps. */
    val friction: Friction = Friction(),
    /** Seconds of waiting for apps that differ from the rest. */
    val ownWait: Map<String, Int> = emptyMap(),
    val hours: List<Hours> = emptyList(),
    /** Shut until a moment in wall-clock time. */
    val blockedUntil: Map<String, Long> = emptyMap(),
    /** Whether an app closes by itself when its time runs out, instead of offering more. */
    val autoClose: Boolean = false,
    /** Loosening any of this waits a day. Tightening never does. */
    val slowToLoosen: Boolean = false,
) {

    fun withBudget(pkg: String, minutes: Int?): Rules =
        copy(budgets = if (minutes == null) budgets - pkg else budgets + (pkg to minutes))

    fun withWait(pkg: String, seconds: Int?): Rules =
        copy(ownWait = if (seconds == null) ownWait - pkg else ownWait + (pkg to seconds))

    fun waitOf(pkg: String): Int = ownWait[pkg] ?: friction.wait

    /** Minutes a day for [pkg]: its own, or those every slowed app gets. Null without a limit. */
    fun budget(pkg: String): Int? = (budgets[pkg] ?: sharedBudget(pkg))?.takeIf { it < Hours.DAY }

    /** What [pkg] gets without a number of its own. */
    fun sharedBudget(pkg: String): Int? = friction.daily.takeIf { pkg in timed }

    val hasBudgets: Boolean get() = budgets.isNotEmpty() || timed.isNotEmpty() && friction.daily != null

    /** The preset these rules match, or null once the user has tuned them. */
    val level: Level? get() = Level.entries.firstOrNull { it.block == block && it.friction == if (block) friction else friction.copy(rest = it.friction.rest) }

    /** Apps with a time or a wait of their own keep it. */
    fun at(level: Level): Rules = copy(block = level.block, friction = level.friction)

    fun withHours(changed: Hours): Rules = copy(hours = hours.map { if (it.key == changed.key) changed else it })

    /** A block that is already longer stays that long. */
    fun withBlock(places: Set<String>, until: Long): Rules =
        copy(blockedUntil = blockedUntil + places.associateWith { maxOf(until, blockedUntil[it] ?: 0) })

    /** Takes back what was blocked together. An app among [places] that was blocked for longer on its own stays so. */
    fun withoutBlock(places: Set<String>): Rules {
        val end = places.mapNotNull(blockedUntil::get).minOrNull()
        return copy(blockedUntil = blockedUntil - places.filterTo(HashSet()) { blockedUntil[it] == end })
    }

    /** Without blocks that have ended. None lasts longer than can be asked for, even if the clock was wrong. */
    fun current(now: Long): Rules =
        if (blockedUntil.isEmpty()) this
        else copy(blockedUntil = blockedUntil.filterValues { it > now }.mapValues { minOf(it.value, now + LONGEST_BLOCK_MS) })

    /** The same rules for [from] under the name [to]. */
    fun moved(from: String, to: String): Rules {
        fun Set<String>.moved() = if (from in this) this - from + to else this
        fun <T> Map<String, T>.moved() = this[from]?.let { this - from + (to to (this[to] ?: it)) } ?: this
        return copy(
            timed = timed.moved(), budgets = budgets.moved(), ownWait = ownWait.moved(), blockedUntil = blockedUntil.moved(),
            hours = hours.map { it.copy(apps = it.apps.moved()) },
        )
    }

    /** Everything any of these rules touches. */
    val limited: Set<String> get() = timed + budgets.keys + blockedUntil.keys + hours.flatMap { it.apps }

    /** Fit to be shown and counted with, whatever a file said. A typo in one must not shut an app for years. */
    fun checked(): Rules = copy(
        budgets = budgets.mapValues { it.value.coerceIn(0, Hours.DAY) },
        friction = friction.checked(),
        ownWait = ownWait.mapValues { it.value.coerceIn(1, Friction.MOST) },
        hours = hours.map { it.checked() }.distinctBy { it.key },
    )

    fun toggledTimed(pkg: String): Rules = copy(timed = if (pkg in timed) timed - pkg else timed + pkg)

    companion object {
        /** What the wait offers before any time was chosen. */
        const val SESSION = 10
        /** A time this short is offered again as it is. */
        const val SHORT = 15
        /** Minutes that going past a limit gives. */
        const val EXTRA = 5
        const val LONGEST_BLOCK_MS = 7 * 24 * 60 * 60_000L
    }
}

/** What stands between a tap and a slowed app. */
@Immutable
@Serializable
data class Friction(
    /** Seconds before it can be opened. */
    val wait: Int = 10,
    /** The most minutes that can be chosen at once. Null allows an hour. */
    val longest: Int? = null,
    /** Minutes a day for each slowed app that has no number of its own. */
    val daily: Int? = null,
    /** Minutes it stays shut after a session, when [Rules.block] is on. */
    val rest: Int = 15,
) {
    fun checked() = Friction(wait.coerceIn(1, MOST), longest?.coerceIn(1, MOST), daily?.coerceIn(1, Hours.DAY), rest.coerceIn(1, MOST))

    companion object {
        /** Seconds of waiting, minutes at once and minutes shut all end here. */
        const val MOST = 60
    }
}

/** Ready-made answers to "how much?". Each one only fills in what can also be set by hand. */
enum class Level(val friction: Friction, val block: Boolean = false) {
    /** Only a moment to think again. */
    Light(Friction()),
    /** The same moment, and an end to every visit and every day. */
    Medium(Friction(longest = 30, daily = 60)),
    /** Short visits with a rest after each. */
    Strict(Friction(wait = 20, longest = 15, daily = 30, rest = 30), block = true),
}

private fun least(a: Int?, b: Int?): Int? = if (a == null || b == null) a ?: b else minOf(a, b)

/** The stricter of the two in every respect; what holds while a looser [wanted] is still waiting. */
fun Rules.strictestWith(wanted: Rules): Rules = Rules(
    timed = timed + wanted.timed,
    budgets = (budgets.keys + wanted.budgets.keys).associateWith { pkg ->
        listOfNotNull(budgets[pkg] ?: sharedBudget(pkg), wanted.budgets[pkg] ?: wanted.sharedBudget(pkg)).min()
    },
    block = block || wanted.block,
    // Friction that no app has to go through yet is not stricter than anything.
    friction = when {
        timed.isEmpty() -> wanted.friction
        wanted.timed.isEmpty() -> friction
        else -> Friction(
            maxOf(friction.wait, wanted.friction.wait), least(friction.longest, wanted.friction.longest), least(friction.daily, wanted.friction.daily),
        )
    }.copy(rest = listOf(this, wanted).filter { it.block }.maxOfOrNull { it.friction.rest } ?: wanted.friction.rest),
    ownWait = (ownWait.keys + wanted.ownWait.keys).associateWith { pkg ->
        listOf(this, wanted).filter { pkg in it.timed }.maxOfOrNull { it.waitOf(pkg) } ?: wanted.waitOf(pkg)
    },
    // Hours that still close something the wanted ones do not stay beside them.
    hours = wanted.hours + hours.filterNot { old -> old.apps.isEmpty() || wanted.hours.any { it.covers(old) } },
    blockedUntil = (blockedUntil.keys + wanted.blockedUntil.keys).associateWith { maxOf(blockedUntil[it] ?: 0, wanted.blockedUntil[it] ?: 0) },
    autoClose = autoClose || wanted.autoClose,
    slowToLoosen = slowToLoosen || wanted.slowToLoosen,
)

/** Whether [next] allows anything that these rules do not. */
fun Rules.loosenedBy(next: Rules): Boolean = strictestWith(next).bare() != next.bare()

/** Without what makes no difference, so that two ways to say the same thing are equal. */
private fun Rules.bare() = copy(
    budgets = budgets.filter { (pkg, minutes) -> minutes != (sharedBudget(pkg) ?: Hours.DAY) },
    ownWait = ownWait.filter { (pkg, seconds) -> pkg in timed && seconds != friction.wait },
    friction = if (block) friction else friction.copy(rest = 0),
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
