package app.plain.core

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/** Everything a gesture, tap or corner can do. */
@Serializable
enum class Act {
    None, Search, Apps, App, Notifications, QuickSettings, Lock, Recents, Settings, Clock, Calendar, Phone, Camera,
    Torch, Modes, Inbox, Today;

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
    LeftCorner(Act.Phone),
    RightCorner(Act.Camera),
}

/** A word on home that holds more apps. */
@Immutable
@Serializable
data class Folder(val key: String, val name: String, val apps: List<String> = emptyList()) {
    /** A folder takes a place on home like any app does. It has no package, so nothing can mistake it for one. */
    val entry: AppEntry get() = AppEntry(pkg = "", cls = key, user = 0, label = name)
    val id: String get() = entry.id
}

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
    val modes: List<Mode> = emptyList(),
    val slowToLoosen: Boolean = false,
    /** Looser limits that were asked for and start at [wantedAt], in wall-clock time. */
    val wanted: Rules? = null,
    val wantedAt: Long = 0,
    /** The mode the user started or stopped by hand. */
    val run: ModeRun? = null,
    val quiet: Quiet = Quiet(),
    /** The last choice per package, offered first next time. */
    val lastMinutes: Map<String, Int> = emptyMap(),
    val pauseSeconds: Int = 0,

    val statusBar: Boolean = false,
    val haptics: Boolean = true,
    /** A small dot beside home apps with something new. */
    val dots: Boolean = false,

    /** Only what differs from the defaults, by [Trigger] name. */
    val actions: Map<String, Action> = emptyMap(),
) {
    fun action(trigger: Trigger): Action = actions[trigger.name] ?: Action(trigger.default)

    fun withAction(trigger: Trigger, action: Action): Prefs = copy(actions = actions + (trigger.name to action))

    /** False when no gesture or corner leads to the app list; home then shows a button for it. */
    val canReachList: Boolean get() = Trigger.entries.any { action(it).act.opensList }

    fun withFavourite(id: String): Prefs = if (id in favourites) this else copy(favourites = favourites + id)

    fun withoutFavourite(id: String): Prefs = copy(favourites = favourites - id)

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

    val rules: Rules get() = Rules(timed, budgets, pauseSeconds, modes, slowToLoosen)

    /** What settings show: the limits as the user last chose them, even if they have not started yet. */
    val chosen: Rules get() = wanted ?: rules

    private fun with(r: Rules) = copy(
        timed = r.timed, budgets = r.budgets, pauseSeconds = r.pauseSeconds, modes = r.modes, slowToLoosen = r.slowToLoosen,
    )

    /**
     * Changes the limits. With [slowToLoosen] on, whatever is stricter starts now and the rest a day
     * later. The wait only starts over if this change loosens something new.
     */
    fun withRules(now: Long, change: (Rules) -> Rules): Prefs {
        val next = change(chosen)
        if (!slowToLoosen) return with(next).copy(wanted = null, wantedAt = 0)
        val strict = rules.strictestWith(next)
        if (strict == next) return with(next).copy(wanted = null, wantedAt = 0)
        val looserStill = wanted == null || wanted.strictestWith(next) != next
        return with(strict).copy(wanted = next, wantedAt = if (looserStill) now + LOOSEN_WAIT_MS else wantedAt)
    }

    /** Starts the looser limits once their time has come. */
    fun settled(now: Long): Prefs =
        if (wanted == null || now < wantedAt) this else with(wanted).copy(wanted = null, wantedAt = 0)

    fun withoutWanted(): Prefs = copy(wanted = null, wantedAt = 0)

    companion object {
        const val MAX_FAVOURITES = 10
        const val MAX_IN_FOLDER = 12
        const val LOOSEN_WAIT_MS = 24 * 60 * 60_000L
    }
}
