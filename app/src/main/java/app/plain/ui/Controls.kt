package app.plain.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plain.R
import kotlin.math.roundToInt

/** Content melts into the background at the edges instead of being cut off. */
@Composable
fun Modifier.fadingEdges(top: Dp = 20.dp, bottom: Dp = 40.dp): Modifier {
    val back = Ink.back
    return drawWithContent {
        drawContent()
        if (top > 0.dp) drawRect(Brush.verticalGradient(listOf(back, back.copy(alpha = 0f)), 0f, top.toPx()), size = Size(size.width, top.toPx()))
        val b = bottom.toPx()
        if (b > 0f) drawRect(
            Brush.verticalGradient(listOf(back.copy(alpha = 0f), back), size.height - b, size.height),
            topLeft = Offset(0f, size.height - b), size = Size(size.width, b),
        )
    }
}

@Composable
fun BackArrow(onClick: () -> Unit) {
    val ink = Ink.text
    val label = stringResource(R.string.back)
    Box(Modifier.size(48.dp).quietClick(onClick = onClick).semantics { contentDescription = label }, Alignment.Center) {
        Canvas(Modifier.size(20.dp)) {
            val w = 1.75.dp.toPx()
            val m = size.height / 2
            drawLine(ink, Offset(0f, m), Offset(size.width, m), w, StrokeCap.Round)
            drawLine(ink, Offset(0f, m), Offset(size.width * .36f, m - size.width * .36f), w, StrokeCap.Round)
            drawLine(ink, Offset(0f, m), Offset(size.width * .36f, m + size.width * .36f), w, StrokeCap.Round)
        }
    }
}

/** Two sliders, drawn with the same thin line as everything else. */
@Composable
fun TuneIcon(label: String) {
    val ink = Ink.text
    Canvas(Modifier.size(22.dp).semantics { contentDescription = label }) {
        val w = 1.75.dp.toPx()
        val r = 3.dp.toPx()
        for ((y, x) in listOf(size.height * .3f to size.width * .68f, size.height * .7f to size.width * .32f)) {
            drawLine(ink, Offset(w, y), Offset(x - r, y), w, StrokeCap.Round)
            drawLine(ink, Offset(x + r, y), Offset(size.width - w, y), w, StrokeCap.Round)
            drawCircle(ink, r, Offset(x, y), style = Stroke(w))
        }
    }
}

@Composable
fun CloseIcon(label: String) {
    val ink = Ink.text
    Canvas(Modifier.size(16.dp).semantics { contentDescription = label }) {
        val w = 1.75.dp.toPx()
        drawLine(ink, Offset(w, w), Offset(size.width - w, size.height - w), w, StrokeCap.Round)
        drawLine(ink, Offset(size.width - w, w), Offset(w, size.height - w), w, StrokeCap.Round)
    }
}

@Composable
fun PageTop(title: String, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 36.dp)) {
        Box(Modifier.padding(start = 10.dp)) { BackArrow(onBack) }
        Label(title, Modifier.padding(horizontal = Grid.edge, vertical = 10.dp).semantics { heading() }, size = 32.sp, weight = FontWeight.Light)
    }
}

@Composable
fun ScrollPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Ink.back)) {
        PageTop(title, onBack)
        Column(
            Modifier.fillMaxSize().fadingEdges(12.dp).verticalScroll(rememberScrollState()).navigationBarsPadding(),
        ) {
            Spacer(Modifier.height(8.dp))
            content()
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
fun Section(title: String) {
    Label(
        title, Modifier.padding(start = Grid.edge, end = Grid.edge, top = 28.dp, bottom = 6.dp).semantics { heading() },
        size = 13.sp, color = Ink.dim,
    )
}

/** A setting that leads somewhere. The value sits underneath, so long ones never fight the title. */
@Composable
fun NavRow(label: String, value: String? = null, onClick: () -> Unit) {
    val dim = Ink.dim
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).quietClick(onClick = onClick).padding(horizontal = Grid.edge, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Label(label, maxLines = 2)
            if (value != null) Label(value, Modifier.padding(top = 3.dp), size = 14.sp, color = dim, maxLines = 2)
        }
        Canvas(Modifier.padding(start = 16.dp).size(6.dp, 11.dp)) {
            val w = 1.5.dp.toPx()
            drawLine(dim, Offset.Zero, Offset(size.width, size.height / 2), w, StrokeCap.Round)
            drawLine(dim, Offset(size.width, size.height / 2), Offset(0f, size.height), w, StrokeCap.Round)
        }
    }
}

@Composable
fun SwitchRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).pressFade(source)
            .toggleable(on, source, null, role = Role.Switch) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                onChange(it)
            }
            .padding(horizontal = Grid.edge, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(label, Modifier.weight(1f).padding(end = 16.dp), maxLines = 2)
        Toggle(on)
    }
}

@Composable
private fun Toggle(on: Boolean) {
    val t by animateFloatAsState(if (on) 1f else 0f, tween(160), label = "toggle")
    val text = Ink.text
    val dim = Ink.dim
    val back = Ink.back
    Canvas(Modifier.size(42.dp, 24.dp)) {
        val r = size.height / 2
        val w = 1.5.dp.toPx()
        drawRoundRect(text.copy(alpha = t), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r))
        drawRoundRect(
            dim.copy(alpha = 1f - t), Offset(w / 2, w / 2), Size(size.width - w, size.height - w),
            androidx.compose.ui.geometry.CornerRadius(r), Stroke(w),
        )
        val x = r + (size.width - 2 * r) * t
        drawCircle(androidx.compose.ui.graphics.lerp(dim, back, t), r - 5.dp.toPx(), Offset(x, r))
    }
}

/** All options in view, the chosen one filled. One tap, no cycling. */
@Composable
fun <T> Choices(
    title: String?,
    options: List<Pair<T, String>>,
    selected: T,
    modifier: Modifier = Modifier,
    family: (T) -> androidx.compose.ui.text.font.FontFamily? = { null },
    onSelect: (T) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Column(modifier.fillMaxWidth().padding(horizontal = Grid.edge, vertical = 10.dp)) {
        if (title != null) Label(title, Modifier.padding(bottom = 10.dp), size = 14.sp, color = Ink.dim)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, name) ->
                val on = value == selected
                val fill by animateColorAsState(if (on) Ink.text else Ink.panel, tween(140), label = "chip")
                val ink by animateColorAsState(if (on) Ink.back else Ink.text, tween(140), label = "chipText")
                Box(
                    Modifier.clip(CircleShape).background(fill).heightIn(min = 44.dp).widthIn(min = 52.dp)
                        .selectable(on, role = Role.RadioButton) {
                            if (!on) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            onSelect(value)
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    Alignment.Center,
                ) {
                    val look = LocalLook.current
                    androidx.compose.runtime.CompositionLocalProvider(LocalLook provides look.copy(family = family(value) ?: look.family)) {
                        Label(name, size = 15.sp, color = ink)
                    }
                }
            }
        }
    }
}

@Composable
fun SliderRow(title: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    val text = Ink.text
    val line = Ink.line
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    Column(Modifier.fillMaxWidth().padding(horizontal = Grid.edge, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Label(title, Modifier.weight(1f), size = 14.sp, color = Ink.dim)
            Label(value.toString(), size = 14.sp, color = Ink.dim, tabular = true)
        }
        Canvas(
            Modifier.fillMaxWidth().height(44.dp)
                .semantics {
                    contentDescription = title
                    progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.first.toFloat()..range.last.toFloat(), range.last - range.first - 1)
                    setProgress { change(it.roundToInt().coerceIn(range)); true }
                }
                .pointerInput(range) {
                    val inset = 10.dp.toPx()
                    fun set(x: Float) {
                        val f = ((x - inset) / (size.width - 2 * inset)).coerceIn(0f, 1f)
                        val v = (range.first + f * (range.last - range.first)).roundToInt()
                        if (v != current) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            change(v)
                        }
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        // Wait for a sideways move or a tap, so scrolling the page never changes a value.
                        var sliding = false
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!sliding && c.isConsumed) break
                            val d = c.position - down.position
                            if (!sliding && kotlin.math.abs(d.x) > viewConfiguration.touchSlop / 2 && kotlin.math.abs(d.x) > kotlin.math.abs(d.y)) sliding = true
                            if (sliding) { c.consume(); set(c.position.x) }
                            if (!c.pressed) { if (!sliding) set(c.position.x); break }
                        }
                    }
                },
        ) {
            val inset = 10.dp.toPx()
            val y = size.height / 2
            val f = (value - range.first) / (range.last - range.first).toFloat()
            val x = inset + f * (size.width - 2 * inset)
            drawLine(line, Offset(inset, y), Offset(size.width - inset, y), 2.dp.toPx(), StrokeCap.Round)
            drawLine(text, Offset(inset, y), Offset(x, y), 2.dp.toPx(), StrokeCap.Round)
            drawCircle(text, 9.dp.toPx(), Offset(x, y))
        }
    }
}

@Composable
fun PillButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val fill by animateColorAsState(if (enabled) Ink.text else Ink.line, tween(200), label = "pill")
    val ink by animateColorAsState(if (enabled) Ink.back else Ink.dim, tween(200), label = "pillText")
    Box(
        modifier.pressFade(source).clip(CircleShape).background(fill).heightIn(min = 54.dp)
            .clickable(source, null, enabled, role = Role.Button, onClick = onClick).padding(horizontal = 28.dp, vertical = 12.dp),
        Alignment.Center,
    ) { Label(text, size = 17.sp, color = ink, weight = FontWeight.Medium) }
}

/** A list line with a tick when chosen. */
@Composable
fun PickRow(label: String, chosen: Boolean, detail: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = if (enabled) Ink.text else Ink.dim
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).quietClick(enabled, Role.Button, onClick = onClick)
            .semantics { selected = chosen }
            .padding(horizontal = Grid.edge, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Label(label, size = 18.sp, color = ink)
            if (detail != null) Label(detail, Modifier.padding(top = 2.dp), size = 14.sp, color = Ink.dim)
        }
        if (chosen) Canvas(Modifier.padding(start = 16.dp).size(16.dp, 12.dp)) {
            val w = 2.dp.toPx()
            drawLine(ink, Offset(0f, size.height * .55f), Offset(size.width * .36f, size.height), w, StrokeCap.Round)
            drawLine(ink, Offset(size.width * .36f, size.height), Offset(size.width, 0f), w, StrokeCap.Round)
        } else Spacer(Modifier.width(32.dp))
    }
}
