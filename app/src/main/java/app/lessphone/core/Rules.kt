package app.lessphone.core

import androidx.compose.runtime.Immutable
import java.time.DayOfWeek
import java.time.LocalDate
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
    /** Minutes a day for all [timed] apps together. */
    val together: Int? = null,
    /** Visits a day for each of the [timed] apps that has no number of its own. */
    val opensEach: Int? = null,
    /** Visits a day, by package name. [ANY] leaves an app out of [opensEach]. */
    val opens: Map<String, Int> = emptyMap(),
    /** Whether the wait gets longer with every visit of the day. */
    val growing: Boolean = false,
    /** What is different on Saturday and Sunday. */
    val weekend: Weekend = Weekend(),
    /** Minutes after midnight at which a new day begins for everything that is counted by the day. */
    val dayStart: Int = 0,
    /** Use today's visits, time and extensions together to adjust the wait. */
    val adaptive: Boolean = false,
    val extensions: Extensions = Extensions(),
) {
    /** The rules as they are on [day], with the weekend worked into them. */
    fun on(day: LocalDate): Rules = on(day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY)

    internal fun on(free: Boolean): Rules = when {
        weekend == Weekend() -> this
        !free -> copy(weekend = Weekend())
        else -> copy(
            budgets = budgets + weekend.budgets,
            friction = friction.copy(daily = (weekend.daily ?: friction.daily)?.takeIf { it < Hours.DAY }),
            together = (weekend.together ?: together)?.takeIf { it < Hours.DAY },
            weekend = Weekend(),
        )
    }

    fun withOpens(pkg: String, most: Int?): Rules = copy(opens = if (most == null) opens - pkg else opens + (pkg to most))

    fun withWeekend(pkg: String, minutes: Int?): Rules =
        copy(weekend = weekend.copy(budgets = if (minutes == null) weekend.budgets - pkg else weekend.budgets + (pkg to minutes)))

    /** Visits a day for [pkg]. Null without a limit. */
    fun mostOpens(pkg: String): Int? = (opens[pkg] ?: sharedOpens(pkg))?.takeIf { it < ANY }

    fun sharedOpens(pkg: String): Int? = opensEach.takeIf { pkg in timed }

    /** Everything that has a limit by the day of its own, on any day. */
    val daily: Set<String> get() = on(true).let { free ->
        (budgets.keys + weekend.budgets.keys + opens.keys + timed).filterTo(LinkedHashSet()) { budget(it) != null || free.budget(it) != null || mostOpens(it) != null }
    }

    fun withBudget(pkg: String, minutes: Int?): Rules =
        copy(budgets = if (minutes == null) budgets - pkg else budgets + (pkg to minutes))

    fun withWait(pkg: String, seconds: Int?): Rules =
        copy(ownWait = if (seconds == null) ownWait - pkg else ownWait + (pkg to seconds))

    fun waitOf(pkg: String): Int = ownWait[pkg] ?: friction.wait

    /** Minutes a day for [pkg]: its own, or those every slowed app gets. Null without a limit. */
    fun budget(pkg: String): Int? = (budgets[pkg] ?: sharedBudget(pkg))?.takeIf { it < Hours.DAY }

    /** What [pkg] gets without a number of its own. */
    fun sharedBudget(pkg: String): Int? = friction.daily.takeIf { pkg in timed }

    /** Whether anything rests on what was counted today. */
    val hasBudgets: Boolean get() = budgets.values.any { it < Hours.DAY } ||
        weekend.budgets.values.any { it < Hours.DAY } ||
        opens.values.any { it < ANY } ||
        (extensions.daily ?: 0) > 0 || timed.isNotEmpty() && (
            growing || adaptive ||
                listOf(friction.daily, together, weekend.daily, weekend.together).any { it != null && it < Hours.DAY } ||
                (opensEach != null && opensEach < ANY)
        )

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
            opens = opens.moved(), weekend = weekend.copy(budgets = weekend.budgets.moved()),
        )
    }

    /** Everything any of these rules touches. */
    val limited: Set<String> get() = timed + budgets.keys + weekend.budgets.keys + opens.keys + blockedUntil.keys + hours.flatMap { it.apps }

    /** Fit to be shown and counted with, whatever a file said. A typo in one must not shut an app for years. */
    fun checked(): Rules = copy(
        budgets = budgets.mapValues { it.value.coerceIn(0, Hours.DAY) },
        friction = friction.checked(),
        extensions = extensions.checked(),
        ownWait = ownWait.mapValues { it.value.coerceIn(1, Friction.MOST) },
        hours = hours.map { it.checked() }.distinctBy { it.key },
        together = together?.coerceIn(1, Hours.DAY),
        opensEach = opensEach?.coerceIn(1, ANY),
        opens = opens.mapValues { it.value.coerceIn(1, ANY) },
        weekend = Weekend(weekend.budgets.mapValues { it.value.coerceIn(0, Hours.DAY) }, weekend.daily?.coerceIn(1, Hours.DAY), weekend.together?.coerceIn(1, Hours.DAY)),
        dayStart = dayStart.coerceIn(0, LATEST_DAY_START),
    )

    fun toggledTimed(pkg: String): Rules = copy(timed = if (pkg in timed) timed - pkg else timed + pkg)

    companion object {
        /** What the wait offers before any time was chosen. */
        const val SESSION = 10
        /** A time this short is offered again as it is. */
        const val SHORT = 15
        /** As many visits as one likes. */
        const val ANY = 1_000
        /** Seconds that each visit adds to the next wait, if it grows. */
        const val GROWS = 5
        const val LATEST_DAY_START = 6 * 60
        const val LONGEST_BLOCK_MS = 7 * 24 * 60 * 60_000L
    }
}

/** Limits by the day that are not the same on Saturday and Sunday. What is not named here is; [Hours.DAY] is no limit at all. */
@Immutable
@Serializable
data class Weekend(
    val budgets: Map<String, Int> = emptyMap(),
    /** Instead of [Friction.daily]. */
    val daily: Int? = null,
    val together: Int? = null,
)

/** Optional extra time after a pause. Each app, feed or website has its own daily count. */
@Immutable
@Serializable
data class Extensions(val minutes: Int = 5, val daily: Int? = null) {
    fun available(used: Int): Int = if (daily == null || used < daily) minutes else 0

    fun checked() = Extensions(minutes.coerceIn(1, MAX_MINUTES), daily?.coerceIn(0, MAX_COUNT))

    companion object {
        const val MAX_MINUTES = 15
        const val MAX_COUNT = 10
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
    fun checked() = Friction(wait.coerceIn(1, MOST), longest?.coerceIn(1, MOST), daily?.coerceIn(1, Hours.DAY), rest.coerceIn(1, MAX_REST))

    companion object {
        /** Maximum base pause in seconds and visit length in minutes. */
        const val MOST = 60
        const val MAX_REST = 4 * 60
    }
}

/** Ready-made answers to "how much?". Each one only fills in what can also be set by hand. */
enum class Level(val friction: Friction, val block: Boolean = false) {
    /** Only a moment to think again. */
    Light(Friction()),
    /** A longer moment, and an end to every visit and every day. */
    Medium(Friction(wait = 20, longest = 45, daily = 60)),
    /** Short visits with a rest after each. */
    Strict(Friction(wait = 30, longest = 15, daily = 30, rest = 30), block = true),
}

private fun least(a: Int?, b: Int?): Int? = if (a == null || b == null) a ?: b else minOf(a, b)

/** The stricter of the two in every respect; what holds while a looser [wanted] is still waiting. */
fun Rules.strictestWith(wanted: Rules): Rules {
    val days = strictestDay(wanted)
    if (weekend == Weekend() && wanted.weekend == Weekend()) return days
    val free = on(true).strictestDay(wanted.on(true))
    return days.copy(weekend = Weekend(free.budgets, free.friction.daily ?: Hours.DAY, free.together ?: Hours.DAY))
}

/** The same for one kind of day: neither weekend is looked at. */
private fun Rules.strictestDay(wanted: Rules): Rules = Rules(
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
    hours = heldHours(wanted.hours, hours),
    blockedUntil = (blockedUntil.keys + wanted.blockedUntil.keys).associateWith { maxOf(blockedUntil[it] ?: 0, wanted.blockedUntil[it] ?: 0) },
    autoClose = autoClose || wanted.autoClose,
    slowToLoosen = slowToLoosen || wanted.slowToLoosen,
    together = leastForAll(wanted) { it.together },
    opensEach = leastForAll(wanted) { it.opensEach },
    opens = (opens.keys + wanted.opens.keys).associateWith { pkg ->
        listOfNotNull(opens[pkg] ?: sharedOpens(pkg), wanted.opens[pkg] ?: wanted.sharedOpens(pkg)).min()
    },
    growing = growing || wanted.growing,
    adaptive = adaptive || wanted.adaptive,
    extensions = Extensions(minOf(extensions.minutes, wanted.extensions.minutes), least(extensions.daily, wanted.extensions.daily)),
    // Neither early nor late is stricter, but moving it can bring a fresh day sooner.
    dayStart = if (hasBudgets) dayStart else wanted.dayStart,
)

/**
 * A pending edit may both open some hours and close others. Keep the union until the deadline.
 * A retained schedule needs its own key so it survives validation and can be edited if the wait is cancelled.
 */
internal fun heldHours(chosen: List<Hours>, previous: List<Hours>): List<Hours> {
    val retained = previous.filterNot { old -> old.apps.isEmpty() || chosen.any { it.covers(old) } }
    if (retained.isEmpty()) return chosen
    val current = chosen.filterNot { next -> retained.any { it.key == next.key && it.covers(next) } }
    val keys = current.mapTo(mutableSetOf()) { it.key }
    return current + retained.map { old ->
        var key = old.key
        while (!keys.add(key)) key += "-held"
        if (key == old.key) old else old.copy(key = key)
    }
}

/** Like friction, a number for all of the slowed apps counts for nothing while there are none. */
private fun Rules.leastForAll(wanted: Rules, number: (Rules) -> Int?): Int? = when {
    timed.isEmpty() -> number(wanted)
    wanted.timed.isEmpty() -> number(this)
    else -> least(number(this), number(wanted))
}

/** Whether [next] allows anything that these rules do not. */
fun Rules.loosenedBy(next: Rules): Boolean = strictestWith(next).let { strict ->
    listOf(false, true).any { free -> strict.on(free).bare() != next.on(free).bare() }
}

/** Without what makes no difference, so that two ways to say the same thing are equal. */
private fun Rules.bare() = copy(
    budgets = budgets.filter { (pkg, minutes) -> minutes != (sharedBudget(pkg) ?: Hours.DAY) },
    ownWait = ownWait.filter { (pkg, seconds) -> pkg in timed && seconds != friction.wait },
    friction = if (block) friction else friction.copy(rest = 0),
    together = together.takeIf { timed.isNotEmpty() },
    opensEach = opensEach.takeIf { timed.isNotEmpty() },
    opens = opens.filter { (pkg, most) -> most != (sharedOpens(pkg) ?: Rules.ANY) },
    growing = growing && !adaptive && timed.isNotEmpty(),
    adaptive = adaptive && timed.isNotEmpty(),
    extensions = if (extensions.daily == 0) Extensions(daily = 0) else extensions,
    dayStart = if (hasBudgets) dayStart else 0,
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
