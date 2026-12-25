package app.plain.ui

import android.animation.ValueAnimator
import android.os.PowerManager
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.flow.collectLatest

private class Flake(random: Random) {
    val x = random.nextFloat()
    val y = random.nextFloat()
    // Squared so most flakes are small and far away, with a few large ones up close.
    val depth = random.nextFloat().let { it * it }
    val sway = random.nextFloat() * 2 * PI.toFloat()
}

/**
 * Falling snow. Every position is a pure function of time, so there is no state to update, and it
 * only redraws (never recomposes). Stops completely when home is not in front, in battery saver,
 * or when animations are turned off.
 */
@Composable
fun Snow(running: () -> Boolean, modifier: Modifier = Modifier, frozenAt: Long? = null) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val flakes = remember { Random(7).let { r -> List(54) { Flake(r) } } }
    val glyph = remember(density) { snowflake(density) }
    val ink = Ink.text
    val tint = remember(ink) { ColorFilter.tint(ink) }
    var time by remember { mutableLongStateOf(frozenAt ?: 0L) }

    if (frozenAt == null) LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!ValueAnimator.areAnimatorsEnabled()) return@repeatOnLifecycle
            if (context.getSystemService(PowerManager::class.java).isPowerSaveMode) return@repeatOnLifecycle
            snapshotFlow { running() }.collectLatest { visible ->
                if (!visible) return@collectLatest
                var last = 0L
                while (true) withFrameNanos { now ->
                    // Half rate on a 120 Hz screen: slow snow looks the same and costs half as much.
                    val step = now - last
                    if (step >= 15_000_000L) {
                        if (last != 0L) time += step.coerceAtMost(50_000_000L)
                        last = now
                    }
                }
            }
        }
    }

    Canvas(modifier) {
        val seconds = time / 1_000_000_000f
        for (flake in flakes) {
            val span = size.height + 40.dp.toPx()
            val fall = (14 + 26 * flake.depth).dp.toPx() * seconds
            val y = (flake.y * span + fall) % span - 20.dp.toPx()
            val drift = sin(seconds * 0.6f + flake.sway) * 8.dp.toPx()
            val x = flake.x * size.width + drift
            val side = (2.5f + 10f * flake.depth).dp.toPx()
            val alpha = (0.55f * (1f - y / size.height)).coerceIn(0f, 0.55f)
            if (alpha <= 0.01f) continue
            if (side < 4.dp.toPx()) {
                drawCircle(ink, side / 4, Offset(x, y), alpha)
            } else {
                val px = side.roundToInt()
                drawImage(
                    glyph,
                    dstOffset = IntOffset((x - side / 2).roundToInt(), (y - side / 2).roundToInt()),
                    dstSize = IntSize(px, px),
                    alpha = alpha,
                    colorFilter = tint,
                )
            }
        }
    }
}

private fun snowflake(density: Density): ImageBitmap {
    val px = with(density) { 16.dp.roundToPx() }.coerceAtLeast(16)
    val bitmap = ImageBitmap(px, px)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap), Size(px.toFloat(), px.toFloat())) {
        repeat(6) { arm -> rotate(arm * 60f) { arm(px) } }
    }
    return bitmap
}

private fun DrawScope.arm(px: Int) {
    val c = px / 2f
    val width = px * 0.075f
    drawLine(Color.White, Offset(c, c), Offset(c, px * 0.05f), width, StrokeCap.Round)
    drawLine(Color.White, Offset(c, px * 0.24f), Offset(c - px * 0.11f, px * 0.12f), width, StrokeCap.Round)
    drawLine(Color.White, Offset(c, px * 0.24f), Offset(c + px * 0.11f, px * 0.12f), width, StrokeCap.Round)
}
