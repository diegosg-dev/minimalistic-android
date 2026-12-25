package app.plain.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plain.R
import app.plain.core.AppItem
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

class MenuChoice(val label: String, val enabled: Boolean = true, val onClick: () -> Unit)

/** A panel from the bottom that can be flicked away. Keeps its last content while leaving. */
@Composable
fun <T : Any> Sheet(value: T?, onDismiss: () -> Unit, content: @Composable (T) -> Unit) {
    var last by remember { mutableStateOf(value) }
    if (value != null) last = value
    val scope = rememberCoroutineScope()
    val pull = remember { Animatable(0f) }
    LaunchedEffect(value != null) { if (value != null) pull.snapTo(0f) }
    val far = with(LocalDensity.current) { 90.dp.toPx() }

    AnimatedVisibility(value != null, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (LocalLook.current.palette.light) 0.32f else 0.62f))
                .clickable(null, null, onClick = onDismiss)
                .clearAndSetSemantics { },
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            value != null,
            enter = slideInVertically(spring(Spring.DampingRatioNoBouncy, 500f)) { it },
            exit = slideOutVertically(tween(170)) { it },
        ) {
            Column(
                Modifier
                    .offset { IntOffset(0, pull.value.roundToInt()) }
                    .draggable(
                        rememberDraggableState { d -> scope.launch { pull.snapTo((pull.value + d).coerceAtLeast(0f)) } },
                        Orientation.Vertical,
                        onDragStopped = { v ->
                            if (pull.value > far || v > 1200f) onDismiss()
                            else scope.launch { pull.animateTo(0f, spring(Spring.DampingRatioNoBouncy, 500f)) }
                        },
                    )
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                    .background(Ink.panel)
                    // Taps between rows must not fall through to the scrim.
                    .clickable(null, null) { }
                    .navigationBarsPadding()
                    .imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).clip(CircleShape).background(Ink.line))
                last?.let { content(it) }
            }
        }
    }
}

@Composable
fun AppMenu(app: AppItem, choices: List<MenuChoice>) {
    val scroll = rememberScrollState()
    // Only scrolls when it must; otherwise a drag moves the panel itself.
    Column(Modifier.fillMaxWidth().verticalScroll(scroll, enabled = scroll.maxValue > 0).padding(bottom = 14.dp)) {
        Label(LocalLook.current.appName(app.name), Modifier.padding(horizontal = Grid.edge, vertical = 12.dp), size = 24.sp)
        choices.forEach { choice ->
            Box(
                Modifier.fillMaxWidth().heightIn(min = 50.dp).quietClick(choice.enabled, onClick = choice.onClick)
                    .padding(horizontal = Grid.edge),
                Alignment.CenterStart,
            ) { Label(choice.label, size = 17.sp, color = if (choice.enabled) Ink.text else Ink.dim) }
        }
    }
}

@Composable
fun RenameForm(app: AppItem, onSave: (String) -> Unit) {
    val field = rememberTextFieldState(app.name, TextRange(0, app.name.length))
    val focus = remember { FocusRequester() }
    LaunchedEffect(app.id) { focus.requestFocus() }
    val label = stringResource(R.string.rename)
    val ink = Ink.text
    Column(Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 12.dp, bottom = 18.dp)) {
        Label(stringResource(R.string.rename_from, app.entry.label), size = 14.sp, color = Ink.dim)
        BasicTextField(
            state = field,
            lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = textStyle(24.sp),
            cursorBrush = SolidColor(ink),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            onKeyboardAction = { onSave(field.text.toString()) },
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 22.dp)
                .drawBehind {
                    val y = size.height + 8.dp.toPx()
                    drawLine(ink, Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx(), StrokeCap.Round)
                }
                .focusRequester(focus).semantics { contentDescription = label },
        )
        PillButton(stringResource(R.string.save), Modifier.fillMaxWidth()) { onSave(field.text.toString()) }
    }
}
