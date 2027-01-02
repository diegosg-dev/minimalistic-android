package app.lessphone.core

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/** Everything a gesture, tap or corner can do. */
@Serializable
enum class Act {
    None, Search, Apps, App, Notifications, QuickSettings, Lock, Recents, Settings, Clock, Calendar, Phone, Camera,
    Torch, Inbox, Today, Battery, Google;

    val opensList: Boolean get() = this == Search || this == Apps
}

@Immutable
@Serializable
data class Action(val act: Act = Act.None, val app: String? = null)

/** Everything on the home screen that can be given an action. */
enum class Trigger(val default: Act) {
    SwipeUp(Act.Search),
    SwipeDown(Act.Notifications),
    SwipeLeft(Act.Apps),
    SwipeRight(Act.None),
    DoubleTap(Act.Lock),
    TapClock(Act.Clock),
    TapDate(Act.Calendar),
    TapBattery(Act.Battery),
    LeftCorner(Act.Phone),
    RightCorner(Act.Camera),
    BottomCenter(Act.Today),
}

/** A word on home that holds more apps. */
@Immutable
@Serializable
data class Folder(val key: String, val name: String, val apps: List<String> = emptyList()) {
    /** A folder takes a place on home like any app does. It has no package, so nothing can mistake it for one. */
    val entry: AppEntry get() = AppEntry(pkg = "", cls = key, user = 0, label = name)
    val id: String get() = entry.id
}

/** The pages of the first start, in order. Stored by place, so new ones may only be added with care. */
enum class SetupStep { Welcome, HomeApps, Distracting, Level, Access, DefaultHome, Finish }

/** Something about home that is told once, until it was done or dismissed. */
enum class Hint { HoldApp, HoldEmpty }

@Immutable
@Serializable
data class Prefs(
    /** App ids, top to bottom. */
    val favourites: List<String> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val renamed: Map<String, String> = emptyMap(),
    val hidden: Set<String> = emptySet(),
    /** The limits that hold right now. Stored flat, so files from older versions still load. */
    val timed: Set<String> = emptySet(),
    val budgets: Map<String, Int> = emptyMap(),
    val block: Boolean = false,
    val friction: Friction = Friction(),
    val ownWait: Map<String, Int> = emptyMap(),
    val hours: List<Hours> = emptyList(),
    val blockedUntil: Map<String, Long> = emptyMap(),
    val autoClose: Boolean = false,
    val slowToLoosen: Boolean = false,
    val together: Int? = null,
    val opensEach: Int? = null,
    val opens: Map<String, Int> = emptyMap(),
    val growing: Boolean = false,
    val weekend: Weekend = Weekend(),
    val dayStart: Int = 0,
    val adaptive: Boolean = false,
    val extensions: Extensions = Extensions(),
    /** Looser limits that were asked for and start at [wantedAt], in wall-clock time. */
    val wanted: Rules? = null,
    val wantedAt: Long = 0,
    val quiet: Quiet = Quiet(),
    /** The last choice per package, offered first next time. */
    val lastMinutes: Map<String, Int> = emptyMap(),
    /** The apps to slow down once that is switched on. Null until the user changed what LessPhone picked. */
    val picked: Set<String>? = null,
    /** A thin line at the top of an app that runs out with its time. */
    val timeLine: Boolean = true,

    val statusBar: Boolean = false,
    /** Whether the whole app list comes with the keyboard, like search does. */
    val listKeyboard: Boolean = true,
    val haptics: Boolean = true,
    /** A small dot beside home apps with something new. */
    val dots: Boolean = false,
    /** Preview: only the pauses and limits, beside a home screen of the user's own. */
    val keepHome: Boolean = false,

    /** Only what differs from the defaults, by [Trigger] name. */
    val actions: Map<String, Action> = emptyMap(),

    /** How far the first start has come, as the place of a [SetupStep]. Null in files from before there was one. */
    val setup: Int? = null,
    /** The hints still to show. Null until the first start is over, and for those who had it before there were hints. */
    val hints: Set<Hint>? = null,
) {
    /** The page of the first start to show, or null once it is over. */
    val setupStep: SetupStep? get() =
        if (setup == null) SetupStep.Welcome.takeIf { favourites.isEmpty() } else SetupStep.entries.getOrNull(setup)

    /** What the first start asks. Whoever keeps their home screen has none to set up. */
    val setupSteps: List<SetupStep> get() =
        if (keepHome) SetupStep.entries - setOf(SetupStep.HomeApps, SetupStep.DefaultHome) else SetupStep.entries

    /** The active steps along the user's current path through setup, omitting skipped optional steps. */
    fun setupRoute(
        step: SetupStep,
        slows: Boolean,
        asksAccess: Boolean = step.ordinal <= SetupStep.Level.ordinal || chosen.timed.isNotEmpty(),
    ): List<SetupStep> = setupSteps.filter {
        it == step || (slows || it != SetupStep.Level) && ((slows && asksAccess) || it != SetupStep.Access)
    }

    /** How strict to be is only asked if there are apps for it, and access only if limits were turned on. */
    fun setupBefore(step: SetupStep, slows: Boolean, asksAccess: Boolean = chosen.timed.isNotEmpty()): SetupStep {
        val asked = setupRoute(step, slows, asksAccess)
        return asked[(asked.indexOf(step) - 1).coerceAtLeast(0)]
    }

    /** Null ends it. */
    fun atSetup(step: SetupStep?): Prefs = copy(setup = step?.ordinal ?: SetupStep.entries.size)

    /** Ends the first start. Taking it again brings no hint back. */
    fun finishSetup(): Prefs = atSetup(null).copy(hints = hints ?: Hint.entries.toSet())

    fun learned(hint: Hint): Prefs = if (hints?.contains(hint) == true) copy(hints = hints - hint) else this

    fun action(trigger: Trigger): Action = actions[trigger.name] ?: Action(trigger.default)

    fun withAction(trigger: Trigger, action: Action): Prefs = copy(actions = actions + (trigger.name to action))

    /** Whether any configured gesture or shortcut opens the app list. */
    val canReachList: Boolean get() = Trigger.entries.any { action(it).act.opensList }

    fun withFavourite(id: String): Prefs = if (id in favourites) this else copy(favourites = favourites + id)

    fun withoutFavourite(id: String): Prefs = copy(favourites = favourites - id)

    /** The apps that wait before they open or, while none do, those that would. Only [installed] ones are suggested. */
    fun slowed(installed: Set<String>): Set<String> = chosen.timed.ifEmpty { picked ?: (distracting intersect installed) }

    /** Remembers [apps] for the switch. While the wait is on, the limits themselves are what counts. */
    fun withPicked(apps: Set<String>): Prefs = if (chosen.timed.isEmpty() || apps.isEmpty()) copy(picked = apps) else this

    fun folder(id: String): Folder? = folders.firstOrNull { it.id == id }

    fun withFolder(folder: Folder): Prefs = copy(folders = folders + folder).withFavourite(folder.id)

    fun withoutFolder(id: String): Prefs = copy(folders = folders.filterNot { it.id == id }).withoutFavourite(id)

    fun changedFolder(id: String, change: (Folder) -> Folder): Prefs =
        copy(folders = folders.map { if (it.id == id) change(it) else it })

    /** An app that goes into a folder leaves its own place on home. */
    fun toggledInFolder(id: String, app: String): Prefs {
        val inside = app in folder(id)?.apps.orEmpty()
        val next = changedFolder(id) { it.copy(apps = if (inside) it.apps - app else it.apps + app) }
        return if (inside) next else next.withoutFavourite(app)
    }

    /** [visible] is the new order of what is on screen; ids of missing apps keep their place at the end. */
    fun reordered(visible: List<String>): Prefs =
        copy(favourites = visible + favourites.filterNot(visible::contains))

    fun renamed(id: String, name: String, original: String): Prefs {
        val clean = name.trim()
        return copy(renamed = if (clean.isEmpty() || clean == original) renamed - id else renamed + (id to clean))
    }

    fun toggledHidden(id: String): Prefs =
        if (id in hidden) copy(hidden = hidden - id)
        else copy(hidden = hidden + id, favourites = favourites - id)

    val rules: Rules get() = Rules(
        timed, budgets, block, friction, ownWait, hours, blockedUntil, autoClose, slowToLoosen,
        together, opensEach, opens, growing, weekend, dayStart, adaptive, extensions,
    )

    /** What settings show: the limits as the user last chose them, even if they have not started yet. */
    val chosen: Rules get() = wanted ?: rules

    /** Puts [r] in force as it is. Changes by the user go through [withRules]. */
    fun with(r: Rules): Prefs = copy(
        timed = r.timed, budgets = r.budgets, block = r.block, friction = r.friction, ownWait = r.ownWait, hours = r.hours,
        adaptive = r.adaptive, extensions = r.extensions,
        blockedUntil = r.blockedUntil, autoClose = r.autoClose, slowToLoosen = r.slowToLoosen,
        together = r.together, opensEach = r.opensEach, opens = r.opens, growing = r.growing, weekend = r.weekend, dayStart = r.dayStart,
    )

    /**
     * Changes the limits. With [slowToLoosen] on, whatever is stricter starts now and the rest a day
     * later. The wait only starts over if this change loosens something new.
     */
    fun withRules(now: Long, change: (Rules) -> Rules): Prefs {
        // Settle any pending change whose deadline has already elapsed before comparing.
        val base = settled(now)
        val rules = base.rules
        val next = change(base.chosen.current(now)).current(now)
        if (!base.slowToLoosen) return base.with(next).copy(wanted = null, wantedAt = 0)
        if (!rules.loosenedBy(next)) return base.with(next).copy(wanted = null, wantedAt = 0)
        val looserStill = base.wanted == null || base.wanted.loosenedBy(next)
        return base.with(rules.strictestWith(next)).copy(wanted = next, wantedAt = if (looserStill) now + LOOSEN_WAIT_MS else base.wantedAt)
    }

    /** Starts the looser limits once their time has come. The wait is never longer than a day, even if the clock was wrong. */
    fun settled(now: Long): Prefs = when {
        wanted == null -> with(rules.current(now))
        now >= wantedAt -> with(wanted.current(now)).copy(wanted = null, wantedAt = 0)
        else -> with(rules.current(now)).copy(wantedAt = minOf(wantedAt, now + LOOSEN_WAIT_MS))
    }

    /** Everything that was chosen for [from], now under the name [to]. */
    fun moved(from: String, to: String): Prefs = with(rules.moved(from, to)).copy(
        wanted = wanted?.moved(from, to),
        picked = picked?.let { if (from in it) it - from + to else it },
        lastMinutes = lastMinutes[from]?.let { lastMinutes - from + (to to it) } ?: lastMinutes,
    )

    /**
     * What came from a file, made safe to use. Home is what everything else on the phone is reached from,
     * so nothing in a damaged or edited file may be able to crash it.
     */
    fun checked(): Prefs {
        // Older versions saved both sides of a pending hours edit under the same key.
        val pending = wanted?.checked()
        val active = rules.checked()
        val effective = if (pending == null || active.hours.size == hours.size) active
            else active.copy(hours = heldHours(pending.hours, hours.map { it.checked() }))
        return with(effective).copy(
            favourites = favourites.distinct(),
            folders = folders.distinctBy { it.id }.map { it.copy(apps = it.apps.distinct()) },
            wanted = pending,
            quiet = quiet.checked(),
        )
    }

    fun withoutWanted(): Prefs = copy(wanted = null, wantedAt = 0)

    companion object {
        const val MAX_FAVOURITES = 10
        const val MAX_IN_FOLDER = 12
        const val LOOSEN_WAIT_MS = 24 * 60 * 60_000L
    }
}
