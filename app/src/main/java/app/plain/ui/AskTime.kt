package app.plain.ui

import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plain.R
import app.plain.core.Prompt
import app.plain.core.Spent
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

/** One tap each. Anything else is on the dial. */
private val presets = listOf(1, 5, 10, 20)
private val extensions = listOf(1, 5, 15)

/** Counts down in whole seconds. Not an animation, so turning animations off cannot skip the wait. */
@Composable
private fun secondsLeft(seconds: Int): Int {
    var left by remember(seconds) { mutableIntStateOf(seconds) }
    LaunchedEffect(seconds) {
        while (left > 0) {
            delay(1000)
            left--
        }
    }
    return left
}

/** Everything that can stand between the user and an app. The bright button is always the way out. */
@Composable
fun PromptCard(
    appName: String,
    prompt: Prompt,
    waitSeconds: Int,
    spent: Spent?,
    lastMinutes: Int?,
    /** Minutes left of the daily limit, if there is one. */
    leftToday: Int?,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
) = if (prompt is Prompt.Ask) AskCard(appName, spent, waitSeconds, lastMinutes, leftToday, onPick, onClose)
else StopCard(appName, prompt, spent, waitSeconds, onPick, onClose)

/** Before a timed app opens. A time is one tap, so that leaving stays the easiest thing to do. */
@Composable
private fun AskCard(
    appName: String, spent: Spent?, waitSeconds: Int, lastMinutes: Int?, leftToday: Int?, onPick: (Int) -> Unit, onClose: () -> Unit,
) {
    val left = secondsLeft(waitSeconds)
    val most = (leftToday ?: 60).coerceIn(1, 60)
    var dial by remember { mutableStateOf(false) }
    var minutes by remember { mutableIntStateOf((lastMinutes ?: 30).coerceIn(1, most)) }

    Column(Modifier.padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 18.dp)) {
        CardTitle(appName)
        if (spent != null) SpentRow(spent, Modifier.padding(top = 14.dp))
        Label(
            if (leftToday == null) stringResource(R.string.how_long) else pluralStringResource(R.plurals.how_long_left, most, most),
            Modifier.padding(top = 20.dp, bottom = 12.dp), size = Type.note, color = Ink.dim, maxLines = 2,
        )
        when {
            left > 0 -> Box(Modifier.fillMaxWidth().heightIn(min = 72.dp), Alignment.Center) { Countdown(left, waitSeconds) }
            dial -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Dial(minutes, 208.dp, most) { minutes = it }
                OutlineButton(
                    pluralStringResource(R.plurals.open_for, minutes, minutes), Modifier.fillMaxWidth().padding(top = 18.dp),
                ) { onPick(minutes * 60) }
            }
            else -> Column {
                if (waitSeconds > 0) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (seconds in listOf(15, 30, 45)) {
                            OutlineButton(stringResource(R.string.seconds_short, seconds), Modifier.weight(1f)) { onPick(seconds) }
                        }
                    }
                }
                Times(presets.filter { it <= most }, lastMinutes, onPick) { dial = true }
            }
        }
        PillButton(stringResource(R.string.not_now), Modifier.fillMaxWidth().padding(top = if (dial) 10.dp else 18.dp), onClick = onClose)
    }
}

/** When the chosen time or the day's limit has run out. */
@Composable
private fun StopCard(appName: String, prompt: Prompt, spent: Spent?, waitSeconds: Int, onPick: (Int) -> Unit, onClose: () -> Unit) {
    val left = secondsLeft(waitSeconds)
    val name = appName
    Column(Modifier.padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 10.dp)) {
        CardTitle(
            when (prompt) {
                is Prompt.Blocked -> prompt.until?.let { stringResource(R.string.closed_until, minuteTime(it)) }
                    ?: stringResource(R.string.until_tomorrow)
                is Prompt.LimitUp -> stringResource(R.string.limit_is_up)
                is Prompt.Closed -> prompt.until?.let { stringResource(R.string.closed_until, minuteTime(it)) } ?: stringResource(R.string.closed_always)
                else -> stringResource(R.string.time_is_up)
            },
        )
        if (spent != null) SpentRow(spent, Modifier.padding(top = 14.dp))
        PillButton(stringResource(R.string.close_app, name), Modifier.fillMaxWidth().padding(top = 22.dp), onClick = onClose)
        if (prompt is Prompt.Blocked) return@Column
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(
                if (left > 0) stringResource(R.string.more_time_in, left) else stringResource(R.string.more_time),
                Modifier.weight(1f), size = Type.note, color = Ink.dim, tabular = true,
            )
            extensions.forEach { m ->
                val label = pluralStringResource(R.plurals.minutes, m, m)
                Box(
                    Modifier.size(52.dp, 48.dp).alpha(if (left > 0) 0.35f else 1f).quietClick(left == 0) { onPick(m * 60) }
                        .semantics { contentDescription = label },
                    Alignment.Center,
                ) { Label("+$m", size = Type.body, color = Ink.dim, tabular = true) }
            }
        }
    }
}

@Composable
fun clockTime(at: Long): String = DateFormat.getTimeFormat(LocalContext.current).format(java.util.Date(at))

/** The prompt over an app that was opened from elsewhere: the same card, under the home clock. */
@Composable
fun PauseScreen(
    info: HomeInfo,
    appName: String,
    prompt: Prompt,
    waitSeconds: Int,
    spent: Spent?,
    lastMinutes: Int?,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
    leftToday: Int? = null,
) {
    val enter = remember(prompt) { Animatable(0f) }
    LaunchedEffect(enter) { enter.animateTo(1f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) }
    Box(Modifier.fillMaxSize().background(Ink.back)) {
        Box(Modifier.sidePadding().alpha(0.4f).clearAndSetSemantics { }) { Clock(info) { } }
        // Nothing underneath can be touched.
        Box(Modifier.fillMaxSize().pointerInput(Unit) { })
        CardFrame(
            Modifier.align(Alignment.BottomCenter).cardMargins().graphicsLayer {
                alpha = enter.value
                translationY = (1f - enter.value) * 40.dp.toPx()
            },
        ) {
            key(prompt) { PromptCard(appName, prompt, waitSeconds, spent, lastMinutes, leftToday, onPick, onClose) }
        }
    }
}

@Composable
fun CardTitle(text: String, modifier: Modifier = Modifier) = Label(text, modifier.semantics { heading() }, size = Type.title, maxLines = 2)

/** Plain facts, no judgement. */
@Composable
fun SpentRow(spent: Spent, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        listOf(R.string.spent_today to spent.today, R.string.spent_week to spent.week).forEach { (label, ms) ->
            Column(Modifier.semantics(mergeDescendants = true) { }) {
                Label(stringResource(label), size = 13.sp, color = Ink.dim)
                Label(duration(ms), Modifier.padding(top = 2.dp), size = Type.body, tabular = true)
            }
        }
    }
}

@Composable
private fun Countdown(left: Int, of: Int) {
    val fraction by animateFloatAsState((left - 1f) / of, tween(1000, easing = LinearEasing), label = "countdown")
    val label = stringResource(R.string.wait_seconds, left)
    Ring(fraction, Modifier.semantics(mergeDescendants = true) { contentDescription = label }, diameter = 72.dp, animated = false) {
        Label(left.toString(), Modifier.clearAndSetSemantics { }, size = 24.sp, weight = FontWeight.Light, tabular = true)
    }
}

/** The times side by side in one frame. The last choice is lit, so repeating it needs no thought. */
@Composable
private fun Times(options: List<Int>, last: Int?, onPick: (Int) -> Unit, onOther: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val line = Ink.line
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).border(1.dp, line, shape)) {
        options.forEach { m ->
            val label = pluralStringResource(R.plurals.minutes, m, m)
            Column(
                Modifier.weight(1f).heightIn(min = 72.dp).fillMaxHeight().background(if (m == last) line else Ink.panel)
                    .quietClick { onPick(m * 60) }.semantics { contentDescription = label },
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                Label(m.toString(), size = 24.sp, weight = FontWeight.Light, tabular = true)
                Label(stringResource(R.string.min), size = 12.sp, color = Ink.dim)
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(line))
        }
        Box(
            Modifier.weight(1f).heightIn(min = 72.dp).fillMaxHeight()
                .background(if (last != null && last !in options) line else Ink.panel).quietClick(onClick = onOther),
            Alignment.Center,
        ) { FitLabel(stringResource(R.string.other), size = 15.sp) }
    }
}

/** One turn is an hour. Drag anywhere on it, or tap a point. */
@Composable
private fun Dial(minutes: Int, diameter: Dp, most: Int, onChange: (Int) -> Unit) {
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
                progressBarRangeInfo = ProgressBarRangeInfo(minutes.toFloat(), 1f..most.toFloat().coerceAtLeast(2f), (most - 2).coerceAtLeast(0))
                setProgress { change(it.roundToInt().coerceIn(1, most)); true }
            }
            .pointerInput(most) {
                fun at(p: Offset): Int {
                    val turn = atan2(p.x - size.width / 2f, size.height / 2f - p.y) / (2 * PI)
                    val m = ((if (turn < 0) turn + 1 else turn) * 60).roundToInt()
                    return if (m == 0) 60 else m
                }
                fun set(wished: Int) {
                    val m = wished.coerceAtMost(most)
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
            val w = 2.dp.toPx()
            val pad = 12.dp.toPx()
            val area = Size(size.width - 2 * pad, size.height - 2 * pad)
            drawArc(line, 0f, 360f, false, Offset(pad, pad), area, style = Stroke(w))
            val sweep = shown / 60f * 360f
            drawArc(text, -90f, sweep, false, Offset(pad, pad), area, style = Stroke(w, cap = StrokeCap.Round))
            val a = (sweep - 90f) * PI.toFloat() / 180f
            val r = area.width / 2
            drawCircle(text, (8 + 3 * knob).dp.toPx(), Offset(size.width / 2 + r * cos(a), size.height / 2 + r * sin(a)))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Label(shown.roundToInt().coerceAtLeast(1).toString(), size = 56.sp, weight = FontWeight.Light, tabular = true)
            Label(pluralStringResource(R.plurals.minutes_word, minutes), size = 15.sp, color = Ink.dim)
        }
    }
}
