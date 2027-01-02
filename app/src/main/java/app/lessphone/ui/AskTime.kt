package app.lessphone.ui

import android.text.format.DateFormat
import androidx.compose.animation.Crossfade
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lessphone.R
import app.lessphone.core.AppDay
import app.lessphone.core.Cap
import app.lessphone.core.Friction
import app.lessphone.core.Prompt
import app.lessphone.core.Extensions
import app.lessphone.core.Spent
import app.lessphone.core.offerAfter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** How much of the wait is left, from 1 to 0. Counted in real frames, so turning animations off cannot skip it. */
@Composable
internal fun waitLeft(seconds: Int): FloatState {
    val left = remember(seconds) { mutableFloatStateOf(if (seconds > 0) 1f else 0f) }
    LaunchedEffect(seconds) {
        var before = withFrameNanos { it }
        while (left.floatValue > 0f) {
            val now = withFrameNanos { it }
            // Time out of sight does not count.
            val passed = (now - before).coerceAtMost(250_000_000L)
            left.floatValue = (left.floatValue - passed / (seconds * 1e9f)).coerceAtLeast(0f)
            before = now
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
    use: AppDay,
    lastMinutes: Int?,
    /** Minutes left of the daily limit, if there is one. */
    leftToday: Int?,
    /** The most minutes at once, if that is less than an hour. */
    longest: Int?,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
    /** Minutes after midnight at which what is used up today starts over. */
    dayStart: Int = 0,
    extensions: Extensions = Extensions(),
) = Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 32.dp, bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    val asking = prompt is Prompt.Ask
    val extra = extensions.available(use.extended)
    val left = waitLeft(waitSeconds)
    val waiting by remember(left) { derivedStateOf { left.floatValue > 0f } }
    var dial by remember { mutableStateOf(false) }

    FitLabel(if (asking) appName else stopTitle(prompt, dayStart), Modifier.semantics { heading() }, size = 32.sp)
    val facts = usedToday(use, leftToday.takeIf { asking })
    if (facts.isNotEmpty()) Label(
        facts.joinToString(" · "), Modifier.padding(top = 6.dp), size = Type.note, color = Ink.dim, maxLines = 2, align = TextAlign.Center,
    )
    // The same height before and after the wait, so nothing moves when the bar has run out.
    if (prompt is Prompt.Blocked) Spacer(Modifier.height(28.dp))
    else if (!asking && extra == 0) {
        Label(
            stringResource(if (extensions.daily == 0) R.string.extensions_off else R.string.extensions_used),
            Modifier.padding(vertical = 22.dp), size = Type.note, color = Ink.dim, maxLines = 3, align = TextAlign.Center,
        )
    } else Box(Modifier.fillMaxWidth().padding(top = if (dial) 18.dp else 24.dp, bottom = 4.dp).heightIn(min = if (asking) 116.dp else 84.dp), Alignment.Center) {
        Crossfade(waiting, animationSpec = tween(420), label = "wait") { wait ->
            Box(Modifier.fillMaxWidth(), Alignment.Center) {
                when {
                    wait -> WaitBar(left, waitSeconds)
                    asking -> TimeOffer(lastMinutes, minOf(leftToday ?: Friction.MOST, longest ?: Friction.MOST), dial, { dial = true }, onPick)
                    else -> SoftButton(pluralStringResource(R.plurals.more_minutes, extra, extra), Modifier.fillMaxWidth()) { onPick(extra * 60) }
                }
            }
        }
    }
    PillButton(if (asking) stringResource(R.string.not_now) else stringResource(R.string.close_app, appName), Modifier.fillMaxWidth(), onClick = onClose)
}

@Composable
fun stopTitle(prompt: Prompt, dayStart: Int): String = when (prompt) {
    // After midnight "tomorrow" would be a day too late if the new one only begins in the morning.
    is Prompt.Blocked -> (prompt.until ?: dayStart.takeIf { it > 0 })?.let { stringResource(R.string.closed_until, minuteTime(it)) } ?: stringResource(R.string.until_tomorrow)
    is Prompt.LimitUp -> stringResource(
        when (prompt.cap) {
            Cap.Time -> R.string.limit_is_up
            Cap.Together -> R.string.together_is_up
            Cap.Opens -> R.string.visits_are_up
        },
    )
    is Prompt.Closed -> when {
        prompt.far != null -> stringResource(R.string.closed_until, momentText(prompt.far, remember(prompt) { System.currentTimeMillis() }))
        prompt.until != null -> stringResource(R.string.closed_until, minuteTime(prompt.until))
        else -> stringResource(R.string.closed_always)
    }
    else -> stringResource(R.string.time_is_up)
}

/** Plain facts, no judgement. Nothing on the first visit of the day. */
@Composable
private fun usedToday(use: AppDay, leftToday: Int?): List<String> = listOfNotNull(
    if (use.opens > 0) pluralStringResource(R.plurals.opened_today, use.opens, use.opens) else null,
    when {
        leftToday != null -> leftToday.coerceAtLeast(1).let { pluralStringResource(R.plurals.minutes_left, it, it) }
        use.ms < 60_000 -> null
        use.opens > 0 -> duration(use.ms)
        else -> stringResource(R.string.time_today, duration(use.ms))
    },
)

/** One time to say yes to, never longer than the last one. Any other is behind a second tap, on the dial. */
@Composable
private fun TimeOffer(lastMinutes: Int?, longest: Int, dial: Boolean, onDial: () -> Unit, onPick: (Int) -> Unit) {
    val most = longest.coerceIn(1, Friction.MOST)
    var minutes by remember { mutableIntStateOf(offerAfter(lastMinutes).coerceIn(1, most)) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (dial) Dial(minutes, 208.dp, most, 60, { "$it" to pluralStringResource(R.plurals.minutes_word, it) }) { minutes = it }
        SoftButton(
            pluralStringResource(R.plurals.open_for, minutes, minutes), Modifier.fillMaxWidth().padding(top = if (dial) 18.dp else 0.dp, bottom = if (dial) 6.dp else 0.dp),
        ) { onPick(minutes * 60) }
        if (!dial && most > 1) Column(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).quietClick(onClick = onDial).padding(top = 6.dp),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            Label(stringResource(R.string.other_time))
            Down(Modifier.padding(top = 7.dp))
        }
    }
}

/** A line of light that closes in on its middle. No numbers: there is nothing to count along with. */
@Composable
internal fun WaitBar(left: FloatState, seconds: Int) {
    val secondsLeft by remember(left, seconds) { derivedStateOf { ceil(left.floatValue * seconds).toInt() } }
    val label = stringResource(R.string.wait_seconds, secondsLeft)
    Canvas(Modifier.fillMaxWidth().height(40.dp).semantics { contentDescription = label }) {
        val thick = 6.dp.toPx()
        val part = left.floatValue
        drawLine(Ink.track, Offset(thick / 2, center.y), Offset(size.width - thick / 2, center.y), thick, StrokeCap.Round)
        val half = (size.width - thick) / 2 * part
        val from = Offset(center.x - half, center.y)
        val to = Offset(center.x + half, center.y)
        // The last bit fades instead of stopping as a dot.
        val light = (part / 0.05f).coerceAtMost(1f)
        for (step in GLOW downTo 1) drawLine(Ink.text, from, to, thick + step * 1.2.dp.toPx(), StrokeCap.Round, alpha = 0.011f * light)
        drawLine(Ink.text, from, to, thick, StrokeCap.Round, alpha = light)
    }
}

/** Many faint layers, so that the light has no edges. */
private const val GLOW = 24

@Composable
fun clockTime(at: Long): String {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val context = LocalContext.current
    val formatter = remember(config, context) { DateFormat.getTimeFormat(context) }
    return formatter.format(java.util.Date(at))
}

/** The prompt over an app that was opened from elsewhere: the same card, over the home clock. */
@Composable
fun PauseScreen(
    info: HomeInfo,
    appName: String,
    prompt: Prompt,
    waitSeconds: Int,
    use: AppDay,
    lastMinutes: Int?,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
    leftToday: Int? = null,
    longest: Int? = null,
    dayStart: Int = 0,
    extensions: Extensions = Extensions(),
) {
    val enter = remember(prompt) { Animatable(0f) }
    LaunchedEffect(enter) { enter.animateTo(1f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) }
    Box(Modifier.fillMaxSize().background(Ink.back)) {
        Box(Modifier.fillMaxSize().blur(SOFT).sidePadding().alpha(0.28f).clearAndSetSemantics { }) { Clock(info) { } }
        // Nothing underneath can be touched.
        Box(Modifier.fillMaxSize().pointerInput(Unit) { })
        CardFrame(
            Modifier.align(Alignment.Center).cardMargins().graphicsLayer {
                alpha = enter.value
                scaleX = 0.94f + 0.06f * enter.value
                scaleY = scaleX
            },
        ) {
            key(prompt) { PromptCard(appName, prompt, waitSeconds, use, lastMinutes, leftToday, longest, onPick, onClose, dayStart, extensions) }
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

/** One turn has [turn] steps, of which [most] can be reached. Drag anywhere on it, or tap a point. [face] writes a step out. */
@Composable
internal fun Dial(step: Int, diameter: Dp, most: Int, turn: Int, face: @Composable (Int) -> Pair<String, String>, onChange: (Int) -> Unit) {
    val text = Ink.text
    val line = Ink.track
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(step)
    val change by rememberUpdatedState(onChange)
    var dragging by remember { mutableStateOf(false) }
    val shown by animateFloatAsState(
        step.toFloat(), if (dragging) snap() else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow), label = "dial",
    )
    val knob by animateFloatAsState(if (dragging) 1f else 0f, tween(140), label = "knob")
    val label = stringResource(R.string.how_long)
    val said = face(step).let { "${it.first} ${it.second}" }
    Box(
        Modifier.size(diameter)
            .semantics {
                contentDescription = label
                stateDescription = said
                progressBarRangeInfo = ProgressBarRangeInfo(step.toFloat(), 1f..most.toFloat().coerceAtLeast(2f), (most - 2).coerceAtLeast(0))
                setProgress { change(it.roundToInt().coerceIn(1, most)); true }
            }
            .pointerInput(most, turn) {
                fun at(p: Offset): Int {
                    val part = atan2(p.x - size.width / 2f, size.height / 2f - p.y) / (2 * PI)
                    val m = ((if (part < 0) part + 1 else part) * turn).roundToInt()
                    return if (m == 0) turn else m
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
                    var value = at(down.position).coerceAtMost(most)
                    set(value)
                    try {
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            dragging = true
                            val m = at(c.position)
                            // Stop at the top instead of jumping between 1 and the upper end, and never lock past [most].
                            value = if (most < turn) {
                                if (abs(m - value) > turn / 2) {
                                    if (value <= most / 2) 1 else most
                                } else {
                                    m.coerceAtMost(most)
                                }
                            } else {
                                if (abs(m - value) > turn / 2) (if (value > turn / 2) turn else 1) else m
                            }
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
            val sweep = shown / turn * 360f
            drawArc(text, -90f, sweep, false, Offset(pad, pad), area, style = Stroke(w, cap = StrokeCap.Round))
            val a = (sweep - 90f) * PI.toFloat() / 180f
            val r = area.width / 2
            drawCircle(text, (8 + 3 * knob).dp.toPx(), Offset(size.width / 2 + r * cos(a), size.height / 2 + r * sin(a)))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val (number, unit) = face(shown.roundToInt().coerceIn(1, turn))
            Label(number, size = 56.sp, weight = FontWeight.Light, tabular = true)
            Label(unit, size = 15.sp, color = Ink.dim)
        }
    }
}
