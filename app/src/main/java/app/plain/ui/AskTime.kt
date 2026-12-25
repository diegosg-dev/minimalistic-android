package app.plain.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import app.plain.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

private val presets = listOf(1, 5, 10, 20, 45)
private const val EXTENSION = 5

/** The ring from home becomes a dial: set how long, then open. Remembers the last choice. */
@Composable
fun AskTime(
    appName: String,
    timeUp: Boolean,
    pauseSeconds: Int,
    lastMinutes: Int?,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var minutes by remember(appName, timeUp) { mutableIntStateOf((lastMinutes ?: 10).coerceIn(1, 60)) }
    var left by remember(appName, timeUp) { mutableIntStateOf(pauseSeconds) }
    LaunchedEffect(appName, timeUp) {
        while (left > 0) {
            delay(1000)
            left--
        }
    }
    val ready = left == 0
    val enter = remember(appName, timeUp) { Animatable(0f) }
    LaunchedEffect(enter) { enter.animateTo(1f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) }
    val look = LocalLook.current
    val name = look.appName(appName)

    // The empty pointer input stops touches from reaching home underneath.
    BoxWithConstraints(modifier.fillMaxSize().background(Ink.back).pointerInput(Unit) { }.navigationBarsPadding()) {
        val dial = min(264.dp, min(maxWidth * 0.74f, maxHeight * 0.42f))
        Column(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = 0.96f + 0.04f * enter.value
                scaleY = scaleX
            }.padding(horizontal = Grid.edge),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(0.8f))
            Label(name, Modifier.widthIn(max = 280.dp), size = 26.sp, align = TextAlign.Center)
            if (timeUp) Spacer(Modifier.height(36.dp))
            else Label(stringResource(R.string.how_long), Modifier.padding(top = 6.dp, bottom = 32.dp), size = 16.sp, color = Ink.dim)
            if (timeUp) {
                Ring(0f, diameter = dial) {
                    Label(
                        stringResource(R.string.time_is_up), Modifier.widthIn(max = dial * 0.8f),
                        size = 32.sp, weight = FontWeight.Light, align = TextAlign.Center, maxLines = 2, lineHeight = 40.sp,
                    )
                }
                Spacer(Modifier.weight(1f))
                PillButton(stringResource(R.string.close_app, name), Modifier.fillMaxWidth(), onClick = onClose)
                TextButton(
                    if (ready) pluralStringResource(R.plurals.more_minutes, EXTENSION, EXTENSION)
                    else stringResource(R.string.wait_seconds, left),
                    enabled = ready,
                ) { onPick(EXTENSION) }
            } else {
                Dial(minutes, dial) { minutes = it }
                Row(Modifier.padding(top = 26.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    presets.forEach { preset ->
                        val label = pluralStringResource(R.plurals.minutes, preset, preset)
                        Box(
                            Modifier.size(52.dp, 48.dp).quietClick { minutes = preset }.semantics { contentDescription = label },
                            Alignment.Center,
                        ) {
                            Label(preset.toString(), size = 18.sp, color = if (preset == minutes) Ink.text else Ink.dim, tabular = true)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                PillButton(
                    if (ready) stringResource(R.string.open_app, name) else stringResource(R.string.wait_seconds, left),
                    Modifier.fillMaxWidth(), enabled = ready,
                ) { onPick(minutes) }
                TextButton(stringResource(R.string.not_now), onClick = onClose)
            }
            Spacer(Modifier.padding(bottom = 12.dp))
        }
    }
}

@Composable
private fun TextButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).quietClick(enabled, onClick = onClick), Alignment.Center) {
        Label(text, size = 16.sp, color = Ink.dim)
    }
}

/** One turn is an hour. Drag anywhere on it, or tap a point. */
@Composable
private fun Dial(minutes: Int, diameter: Dp, onChange: (Int) -> Unit) {
    val text = Ink.text
    val line = Ink.line
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(minutes)
    val change by rememberUpdatedState(onChange)
    var dragging by remember { mutableStateOf(false) }
    val shown by animateFloatAsState(
        minutes.toFloat(), if (dragging) snap() else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow), label = "dial",
    )
    val knob by animateFloatAsState(if (dragging) 1f else 0f, tween(140), label = "knob")
    val label = stringResource(R.string.how_long)
    Box(
        Modifier.size(diameter)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(minutes.toFloat(), 1f..60f, 58)
                setProgress { change(it.roundToInt().coerceIn(1, 60)); true }
            }
            .pointerInput(Unit) {
                fun at(p: Offset): Int {
                    val turn = atan2(p.x - size.width / 2f, size.height / 2f - p.y) / (2 * PI)
                    val m = ((if (turn < 0) turn + 1 else turn) * 60).roundToInt()
                    return if (m == 0) 60 else m
                }
                fun set(m: Int) {
                    if (m == current) return
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                    change(m)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val centre = Offset(size.width / 2f, size.height / 2f)
                    if ((down.position - centre).getDistance() < size.width * 0.22f) return@awaitEachGesture
                    down.consume()
                    var value = at(down.position)
                    set(value)
                    try {
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            dragging = true
                            val m = at(c.position)
                            // Stop at the top instead of jumping between 1 and 60.
                            value = if (abs(m - value) > 30) (if (value > 30) 60 else 1) else m
                            set(value)
                        }
                    } finally {
                        dragging = false
                    }
                }
            },
        Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 3.dp.toPx()
            val pad = 12.dp.toPx()
            val area = Size(size.width - 2 * pad, size.height - 2 * pad)
            drawArc(line, 0f, 360f, false, Offset(pad, pad), area, style = Stroke(w))
            val sweep = shown / 60f * 360f
            drawArc(text, -90f, sweep, false, Offset(pad, pad), area, style = Stroke(w, cap = StrokeCap.Round))
            val a = (sweep - 90f) * PI.toFloat() / 180f
            val r = area.width / 2
            drawCircle(text, (9 + 3 * knob).dp.toPx(), Offset(size.width / 2 + r * cos(a), size.height / 2 + r * sin(a)))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Label(shown.roundToInt().coerceAtLeast(1).toString(), size = 76.sp, weight = FontWeight.Light, tabular = true)
            Label(pluralStringResource(R.plurals.minutes_word, minutes), size = 15.sp, color = Ink.dim)
        }
    }
}
