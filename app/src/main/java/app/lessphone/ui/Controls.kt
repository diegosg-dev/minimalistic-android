package app.lessphone.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lessphone.R
import app.lessphone.core.AppEntry

/** Content melts into the background at the edges instead of being cut off. */
@Composable
fun Modifier.fadingEdges(top: Dp = 20.dp, bottom: Dp = 40.dp): Modifier {
    val back = Ink.back
    return drawWithCache {
        val topPx = top.toPx()
        val bottomPx = bottom.toPx()
        val topBrush = if (topPx > 0f) Brush.verticalGradient(listOf(back, back.copy(alpha = 0f)), 0f, topPx) else null
        val bottomBrush = if (bottomPx > 0f) Brush.verticalGradient(listOf(back.copy(alpha = 0f), back), size.height - bottomPx, size.height) else null
        onDrawWithContent {
            drawContent()
            if (topBrush != null) drawRect(topBrush, size = Size(size.width, topPx))
            if (bottomBrush != null) drawRect(bottomBrush, topLeft = Offset(0f, size.height - bottomPx), size = Size(size.width, bottomPx))
        }
    }
}

/** Clears tall status bars and camera cutouts while preserving default visual spacing. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun topBarClearance(min: Dp = 36.dp): Dp {
    val density = LocalDensity.current
    val inset = with(density) { WindowInsets.statusBarsIgnoringVisibility.getTop(this).toDp() }
    return maxOf(min, inset + 8.dp)
}

/** Keeps clear of a camera cutout or navigation bar at the side in landscape. */
@Composable
fun Modifier.sidePadding(): Modifier = windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))

/** Pages stay a comfortable width on tablets, unfolded phones and in landscape. */
fun Modifier.readable(): Modifier = wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 640.dp).fillMaxWidth()

@Composable
fun BackArrow(onClick: () -> Unit) {
    val ink = Ink.text
    val label = stringResource(R.string.back)
    Box(Modifier.size(48.dp).quietClick(onClick = onClick).semantics { contentDescription = label }, Alignment.Center) {
        Canvas(Modifier.size(20.dp)) {
            val w = 1.75.dp.toPx()
            val m = size.height / 2
            val rtl = layoutDirection == LayoutDirection.Rtl
            val tip = if (rtl) size.width else 0f
            val wing = if (rtl) size.width * .64f else size.width * .36f
            drawLine(ink, Offset(0f, m), Offset(size.width, m), w, StrokeCap.Round)
            drawLine(ink, Offset(tip, m), Offset(wing, m - size.width * .36f), w, StrokeCap.Round)
            drawLine(ink, Offset(tip, m), Offset(wing, m + size.width * .36f), w, StrokeCap.Round)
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
fun CloseIcon(label: String, ink: Color = Ink.text) {
    Canvas(Modifier.size(14.dp).semantics { contentDescription = label }) {
        val w = 1.75.dp.toPx()
        drawLine(ink, Offset(w, w), Offset(size.width - w, size.height - w), w, StrokeCap.Round)
        drawLine(ink, Offset(size.width - w, w), Offset(w, size.height - w), w, StrokeCap.Round)
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier, color: Color = Ink.line) = Box(modifier.fillMaxWidth().height(1.dp).background(color))

/** Every page starts the same way: back, its name, a line. The first page of all has nowhere to go back to. */
@Composable
fun PageTop(title: String, onBack: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().padding(top = topBarClearance(36.dp))) {
        Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 10.dp)) {
            if (onBack != null) Box(Modifier.align(Alignment.CenterStart)) { BackArrow(onBack) }
            Label(
                title, Modifier.align(Alignment.Center).padding(horizontal = 50.dp).semantics { heading() },
                size = Type.title, align = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        Hairline(Modifier.padding(horizontal = Grid.edge))
    }
}

@Composable
fun ScrollPage(title: String, onBack: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(Ink.back).sidePadding().readable()) {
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
        title, Modifier.padding(start = Grid.edge, end = Grid.edge, top = 24.dp, bottom = 4.dp).semantics { heading() },
        size = 13.sp, color = Ink.dim,
    )
}

/** A setting that leads somewhere, with its value at the end of the line. A [note] is only for what needs explaining. */
@Composable
fun NavRow(label: String, value: String? = null, note: String? = null, onClick: () -> Unit) = Line(label, value, note, arrow = true, onClick)

/** Something that happens on the spot. No arrow, because it leads nowhere. */
@Composable
fun ActionRow(label: String, note: String? = null, onClick: () -> Unit) = Line(label, null, note, arrow = false, onClick)

@Composable
private fun Line(label: String, value: String?, note: String?, arrow: Boolean, onClick: () -> Unit) {
    val dim = Ink.dim
    Row(
        Modifier.fillMaxWidth().heightIn(min = Grid.line).quietClick(onClick = onClick)
            // Lines with an explanation need air, or they read as one block of text.
            .padding(horizontal = Grid.edge, vertical = if (note == null) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Label(label, maxLines = 2)
            if (note != null) Label(note, Modifier.padding(top = 4.dp), size = 14.sp, color = dim, maxLines = 8, lineHeight = 20.sp)
        }
        if (value != null) Label(value, Modifier.padding(start = 16.dp).widthIn(max = 150.dp), size = Type.note, color = dim)
        if (arrow) Chevron(Modifier.padding(start = 12.dp))
    }
}

/** Tells apart two apps with the same name. */
@Composable
fun ProfileTag(entry: AppEntry, modifier: Modifier = Modifier) {
    val tag = if (entry.work) R.string.work else if (entry.twin) R.string.twin else return
    Label(stringResource(tag), modifier, size = 13.sp, color = Ink.dim)
}

/** Leads to more. */
@Composable
fun Chevron(modifier: Modifier = Modifier) = Canvas(modifier.size(6.dp, 10.dp)) {
    val w = 1.5.dp.toPx()
    // The round end stays inside the margin.
    val rtl = layoutDirection == LayoutDirection.Rtl
    val edge = if (rtl) size.width - w / 2 else w / 2
    val tip = if (rtl) w / 2 else size.width - w / 2
    drawLine(Ink.dim, Offset(edge, 0f), Offset(tip, size.height / 2), w, StrokeCap.Round)
    drawLine(Ink.dim, Offset(tip, size.height / 2), Offset(edge, size.height), w, StrokeCap.Round)
}

/** Opens more right below. */
@Composable
fun Down(modifier: Modifier = Modifier) = Canvas(modifier.size(14.dp, 7.dp)) {
    val w = 1.6.dp.toPx()
    val tip = Offset(center.x, size.height - w / 2)
    drawLine(Ink.dim, Offset(w / 2, w / 2), tip, w, StrokeCap.Round)
    drawLine(Ink.dim, tip, Offset(size.width - w / 2, w / 2), w, StrokeCap.Round)
}

@Composable
fun SwitchRow(label: String, on: Boolean, edge: Dp = Grid.edge, height: Dp = Grid.line, note: String? = null, faint: Boolean = false, onChange: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = height).pressFade(source)
            .toggleable(on, source, null, role = Role.Switch) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                onChange(it)
            }
            .padding(horizontal = edge, vertical = if (note == null) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Label(label, maxLines = 2, color = if (faint) Ink.dim else Ink.text)
            if (note != null) Label(note, Modifier.padding(top = 4.dp), size = 14.sp, color = Ink.dim, maxLines = 8, lineHeight = 20.sp)
        }
        Box(Modifier.alpha(if (faint) 0.5f else 1f)) { Toggle(on) }
    }
}

/** An app with a switch at its end. The name leads to everything that can be set for it alone. */
@Composable
fun AppSwitchRow(label: String, on: Boolean, note: String?, faint: Boolean, onOpen: () -> Unit, onChange: () -> Unit) {
    val line = Ink.soft
    val source = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = Grid.line), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier.weight(1f).fillMaxHeight().quietClick(onClick = onOpen).padding(start = Grid.edge, end = 16.dp, top = 8.dp, bottom = 8.dp),
            Arrangement.Center,
        ) {
            Label(label, maxLines = 2, color = if (faint) Ink.dim else Ink.text)
            if (note != null) Label(note, Modifier.padding(top = 4.dp), size = 14.sp, color = Ink.dim, maxLines = 2, lineHeight = 20.sp)
        }
        Box(
            Modifier.fillMaxHeight().pressFade(source)
                .toggleable(on, source, null, role = Role.Switch) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                    onChange()
                }
                .semantics { contentDescription = label }
                // The name and the switch do different things, so there is a line between them.
                .drawBehind {
                    val x = if (layoutDirection == LayoutDirection.Rtl) size.width else 0f
                    drawLine(line, Offset(x, center.y - 12.dp.toPx()), Offset(x, center.y + 12.dp.toPx()), 1.dp.toPx())
                }
                .padding(start = 18.dp, end = Grid.edge),
            Alignment.Center,
        ) { Box(Modifier.alpha(if (faint) 0.5f else 1f)) { Toggle(on) } }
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

@Immutable
class Choice(val name: String, val on: Boolean, val onClick: () -> Unit)

/** All options in view in one frame, the chosen one lit. One tap, no cycling. */
@Composable
fun <T> Choices(title: String?, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) =
    ChoiceRow(title, options.map { (value, name) -> Choice(name, value == selected) { onSelect(value) } })

/** Never more than four, or it is no longer seen at a glance. */
@Composable
fun ChoiceRow(title: String?, choices: List<Choice>, note: String? = null) {
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = Grid.edge, vertical = 10.dp)) {
        if (title != null) Label(title, Modifier.padding(bottom = if (note == null) 10.dp else 4.dp))
        if (note != null) Label(note, Modifier.padding(bottom = 10.dp), size = 14.sp, color = Ink.dim, maxLines = 6, lineHeight = 20.sp)
        Row(Modifier.fillMaxWidth().selectableGroup().clip(shape).border(1.dp, Ink.line, shape).padding(3.dp)) {
            choices.forEach { choice ->
                val on = choice.on
                val fill by animateColorAsState(if (on) Ink.line else Ink.line.copy(alpha = 0f), tween(140), label = "segment")
                val ink by animateColorAsState(if (on) Ink.text else Ink.dim, tween(140), label = "segmentText")
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(11.dp)).background(fill)
                        .selectable(on, role = Role.RadioButton) {
                            if (!on) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            choice.onClick()
                        }
                        .padding(horizontal = 4.dp),
                    Alignment.Center,
                ) {
                    FitLabel(choice.name, size = Type.note, color = ink)
                }
            }
        }
    }
}

@Composable
fun PillButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val fill by animateColorAsState(if (enabled) Ink.text else Ink.line, tween(200), label = "pill")
    val ink by animateColorAsState(if (enabled) Ink.back else Ink.dim, tween(200), label = "pillText")
    Box(
        modifier.pressFade(source).clip(CircleShape).background(fill).heightIn(min = 52.dp)
            .clickable(source, null, enabled, role = Role.Button, onClick = onClick).padding(horizontal = 28.dp, vertical = 12.dp),
        Alignment.Center,
    ) { FitLabel(text, size = 16.sp, color = ink, weight = FontWeight.Medium) }
}

/** For what you may do, next to the [PillButton] for what you probably want. */
@Composable
fun OutlineButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(CircleShape).border(1.dp, Ink.line, CircleShape).heightIn(min = 52.dp).quietClick(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        Alignment.Center,
    ) { FitLabel(text, size = 16.sp) }
}

/** Like [OutlineButton], for a card that is lighter than the page. */
@Composable
fun SoftButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.quietClick(onClick = onClick).clip(CircleShape).background(Ink.track).heightIn(min = 52.dp).padding(horizontal = 24.dp, vertical = 12.dp),
        Alignment.Center,
    ) { FitLabel(text, size = 16.sp) }
}

/** A list line with a tick when chosen. */
@Composable
fun PickRow(label: String, chosen: Boolean, detail: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = if (enabled) Ink.text else Ink.dim
    Row(
        Modifier.fillMaxWidth().heightIn(min = Grid.line).quietClick(enabled, Role.Button, onClick = onClick)
            .semantics { selected = chosen }
            .padding(horizontal = Grid.edge, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Label(label, color = ink)
            if (detail != null) Label(detail, Modifier.padding(top = 2.dp), size = 14.sp, color = Ink.dim, maxLines = 8, lineHeight = 20.sp)
        }
        if (chosen) Canvas(Modifier.padding(start = 16.dp).size(16.dp, 12.dp)) {
            val w = 2.dp.toPx()
            drawLine(ink, Offset(0f, size.height * .55f), Offset(size.width * .36f, size.height), w, StrokeCap.Round)
            drawLine(ink, Offset(size.width * .36f, size.height), Offset(size.width - w / 2, 0f), w, StrokeCap.Round)
        } else Spacer(Modifier.width(32.dp))
    }
}
