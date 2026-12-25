package app.plain.core

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Serializable enum class Theme { Auto, Black, Graphite, Paper }
@Serializable enum class Face { System, Figtree, Jost, Lora, Mono }
@Serializable enum class Weight { Light, Regular, Medium }
@Serializable enum class Align { Left, Center, Right }
@Serializable enum class Place { Top, Middle, Bottom }
@Serializable enum class ClockStyle { Ring, Large, Small, Off }
@Serializable enum class Snow { Off, December, Always }

/** Everything a gesture, tap or corner can do. */
@Serializable
enum class Act {
    None, Search, Apps, App, Notifications, QuickSettings, Lock, Recents, Settings, Clock, Calendar, Phone, Camera;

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

@Immutable
@Serializable
data class Prefs(
    /** App ids, top to bottom. */
    val favourites: List<String> = emptyList(),
    val renamed: Map<String, String> = emptyMap(),
    val hidden: Set<String> = emptySet(),
    /** Package names that ask "How long?" before opening. */
    val timed: Set<String> = emptySet(),
    /** The last choice per package, offered first next time. */
    val lastMinutes: Map<String, Int> = emptyMap(),
    val pauseSeconds: Int = 0,

    val theme: Theme = Theme.Black,
    val face: Face = Face.System,
    val weight: Weight = Weight.Regular,
    val textSp: Int = 22,
    val spacing: Int = 57,
    val align: Align = Align.Left,
    val place: Place = Place.Top,
    val lowercase: Boolean = false,
    val clock: ClockStyle = ClockStyle.Ring,
    val showDate: Boolean = true,
    val showBattery: Boolean = true,
    val snow: Snow = Snow.December,
    val statusBar: Boolean = false,
    val letterIndex: Boolean = true,
    val haptics: Boolean = true,

    /** Only what differs from the defaults, by [Trigger] name. */
    val actions: Map<String, Action> = emptyMap(),
) {
    fun action(trigger: Trigger): Action = actions[trigger.name] ?: Action(trigger.default)

    fun withAction(trigger: Trigger, action: Action): Prefs = copy(actions = actions + (trigger.name to action))

    /** False when no gesture or corner leads to the app list; home then shows a button for it. */
    val canReachList: Boolean get() = Trigger.entries.any { action(it).act.opensList && isUsable(it) }

    private fun isUsable(trigger: Trigger) = when (trigger) {
        Trigger.TapClock -> clock != ClockStyle.Off
        Trigger.TapDate -> clock != ClockStyle.Off && showDate
        else -> true
    }

    fun withFavourite(id: String): Prefs = if (id in favourites) this else copy(favourites = favourites + id)

    fun withoutFavourite(id: String): Prefs = copy(favourites = favourites - id)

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

    fun toggledTimed(pkg: String): Prefs = copy(timed = if (pkg in timed) timed - pkg else timed + pkg)

    /** Back to the original look, keeping apps, gestures and time limits. */
    fun withDefaultLook(): Prefs = Prefs().let { d ->
        copy(
            theme = d.theme, face = d.face, weight = d.weight, textSp = d.textSp, spacing = d.spacing, align = d.align,
            place = d.place, lowercase = d.lowercase, clock = d.clock, showDate = d.showDate, showBattery = d.showBattery,
            snow = d.snow, statusBar = d.statusBar, letterIndex = d.letterIndex,
        )
    }

    companion object {
        const val MAX_FAVOURITES = 10
        val TEXT_RANGE = 16..34
        val SPACING_RANGE = 40..76
    }
}
