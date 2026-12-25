package app.plain.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The side the app list slides in from. */
enum class Side { Bottom, Top, Left, Right }

/** How far the app list is open: 0 is home, 1 is the list. Follows the finger, then settles. */
@Stable
class PaneState(private val scope: CoroutineScope) {
    var progress by mutableFloatStateOf(0f)
        private set

    /** Where things are heading, known before the animation ends so the keyboard can start early. */
    var open by mutableStateOf(false)
        private set

    /** Only changes while the list is fully open or closed, when it makes no visible difference. */
    var side by mutableStateOf(Side.Bottom)
        private set

    /** Whether this opening should bring up the keyboard. */
    var keyboard = true
        private set

    private var settling: Job? = null

    fun openWith(keyboard: Boolean) {
        this.keyboard = keyboard
        enterFrom(Side.Bottom)
        animateTo(true)
    }

    fun prepare(keyboard: Boolean, from: Side) {
        this.keyboard = keyboard
        enterFrom(from)
    }

    fun enterFrom(from: Side) {
        if (progress == 0f || progress == 1f) side = from
    }

    fun dragBy(delta: Float) {
        settling?.cancel()
        progress = (progress + delta).coerceIn(0f, 1f)
    }

    /** [velocity] is in progress per second. A flick always wins; otherwise a quarter of the way is enough. */
    fun settle(velocity: Float) {
        val shouldOpen = when {
            velocity > FLICK -> true
            velocity < -FLICK -> false
            else -> progress > if (open) 0.78f else 0.22f
        }
        animateTo(shouldOpen, velocity)
    }

    fun animateTo(open: Boolean, velocity: Float = 0f) {
        this.open = open
        settling?.cancel()
        settling = scope.launch {
            animate(
                initialValue = progress,
                targetValue = if (open) 1f else 0f,
                initialVelocity = velocity,
                animationSpec = spring(Spring.DampingRatioNoBouncy, stiffness = 620f, visibilityThreshold = 0.002f),
            ) { value, _ -> progress = value.coerceIn(0f, 1f) }
        }
    }

    fun snapHome() {
        settling?.cancel()
        open = false
        progress = 0f
    }

    private companion object {
        const val FLICK = 0.4f
    }
}
