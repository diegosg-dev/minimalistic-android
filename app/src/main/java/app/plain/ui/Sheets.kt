package app.plain.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.plain.R
import app.plain.core.AppItem
import app.plain.core.Spent
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

class MenuChoice(val label: String, val enabled: Boolean = true, val value: String? = null, val onClick: () -> Unit)

/** Clear of the edges, the keyboard and the system bars, even the status bar while it is hidden: it can slide back in. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Modifier.cardMargins(): Modifier =
    windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility).navigationBarsPadding().imePadding().padding(12.dp)

/** The one container for everything that comes up over a page: menus, renaming, time prompts. */
@Composable
fun CardFrame(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    val scroll = rememberScrollState()
    Column(
        modifier.widthIn(max = 420.dp).fillMaxWidth().clip(shape).background(Ink.panel).border(1.dp, Ink.line, shape)
            // Taps between rows must not fall through.
            .pointerInput(Unit) { detectTapGestures { } }
            .animateContentSize(spring(Spring.DampingRatioNoBouncy, 700f))
            // Only scrolls when it must; otherwise a drag moves the card itself.
            .verticalScroll(scroll, enabled = scroll.maxValue > 0),
        content = content,
    )
}

/** How far everything behind a question goes out of focus. Phones before Android 12 only dim it. */
val SOFT = 14.dp

/** The card that asks before an app opens, or says that its time is up. In the middle, where the app would have been. */
@Composable
fun PromptFrame(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Column(
        modifier.padding(horizontal = 8.dp).widthIn(max = 400.dp).fillMaxWidth().clip(RoundedCornerShape(34.dp)).background(Ink.card)
            .pointerInput(Unit) { detectTapGestures { } }
            .animateContentSize(spring(Spring.DampingRatioNoBouncy, 500f))
            .verticalScroll(scroll, enabled = scroll.maxValue > 0),
        content = content,
    )
}

/** Shows [content] in the middle of the screen, over whatever is there. A tap beside it is the same as leaving. */
@Composable
fun <T : Any> Question(value: T?, onDismiss: () -> Unit, content: @Composable (T) -> Unit) {
    var last by remember { mutableStateOf(value) }
    if (value != null) last = value
    val dismiss by rememberUpdatedState { if (value != null) onDismiss() }
    AnimatedVisibility(value != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f))
                .clickable(null, null, onClick = { dismiss() })
                .clearAndSetSemantics { },
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            value != null,
            enter = fadeIn(tween(200)) + scaleIn(spring(Spring.DampingRatioNoBouncy, 400f), 0.94f),
            exit = fadeOut(tween(130)) + scaleOut(tween(160), 0.97f),
        ) {
            PromptFrame(Modifier.cardMargins()) { last?.let { key(it) { content(it) } } }
        }
    }
}

/** A card over the dimmed page, within reach of the thumb. Keeps its last content while leaving. */
@Composable
fun <T : Any> Sheet(value: T?, onDismiss: () -> Unit, content: @Composable (T) -> Unit) {
    var last by remember { mutableStateOf(value) }
    if (value != null) last = value
    val scope = rememberCoroutineScope()
    val pull = remember { Animatable(0f) }
    LaunchedEffect(value != null) { if (value != null) pull.snapTo(0f) }
    // A tap while the card is already leaving must not close what is under it.
    val dismiss by rememberUpdatedState { if (value != null) onDismiss() }
    val far = with(LocalDensity.current) { 70.dp.toPx() }

    AnimatedVisibility(value != null, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f))
                .clickable(null, null, onClick = { dismiss() })
                .clearAndSetSemantics { },
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            value != null,
            enter = fadeIn(tween(140)) + slideInVertically(spring(Spring.DampingRatioNoBouncy, 600f)) { it / 4 },
            exit = fadeOut(tween(130)) + slideOutVertically(tween(150)) { it / 6 },
        ) {
            CardFrame(
                Modifier.cardMargins()
                    .offset { IntOffset(0, pull.value.roundToInt()) }
                    .draggable(
                        rememberDraggableState { d -> scope.launch { pull.snapTo((pull.value + d).coerceAtLeast(0f)) } },
                        Orientation.Vertical,
                        onDragStopped = { v ->
                            if (pull.value > far || v > 1200f) dismiss()
                            else scope.launch { pull.animateTo(0f, spring(Spring.DampingRatioNoBouncy, 500f)) }
                        },
                    ),
            ) {
                last?.let { key(it) { content(it) } }
            }
        }
    }
}

/** What you do often on top, the system's own business in a quiet row at the bottom. */
@Composable
fun AppMenu(
    app: AppItem,
    spent: Spent?,
    shortcuts: List<MenuChoice>,
    home: MenuChoice?,
    /** Null for apps that are never limited. */
    timed: Boolean?,
    onTimed: () -> Unit,
    choices: List<MenuChoice>,
    system: List<MenuChoice>,
) {
    Column(Modifier.fillMaxWidth()) {
        Label(
            app.name,
            Modifier.padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = if (spent == null) 8.dp else 14.dp).semantics { heading() }, size = Type.title,
        )
        if (spent != null) SpentRow(spent, Modifier.padding(horizontal = Grid.edge).padding(bottom = 10.dp))
        if (shortcuts.isNotEmpty()) {
            shortcuts.forEach { MenuRow(it) }
            Hairline(Modifier.padding(vertical = 6.dp))
        }
        if (home != null) MenuRow(home)
        if (timed != null) SwitchRow(stringResource(R.string.wait_first), timed, edge = Grid.edge, height = 50.dp) { onTimed() }
        choices.forEach { MenuRow(it) }
        Spacer(Modifier.height(6.dp))
        Hairline()
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            system.forEachIndexed { i, choice ->
                if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Ink.line))
                Box(
                    Modifier.weight(1f).heightIn(min = 52.dp).quietClick(onClick = choice.onClick).padding(horizontal = 8.dp),
                    Alignment.Center,
                ) { FitLabel(choice.label, size = Type.note, color = Ink.dim) }
            }
        }
    }
}

@Composable
private fun MenuRow(choice: MenuChoice) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 50.dp).quietClick(choice.enabled, onClick = choice.onClick).padding(horizontal = Grid.edge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(choice.label, Modifier.weight(1f), size = Type.body, color = if (choice.enabled) Ink.text else Ink.dim)
        if (choice.value != null) Label(choice.value, Modifier.padding(start = 16.dp), size = Type.note, color = Ink.dim)
    }
}

/** An empty field shows the [original] name, and saving it brings that name back. */
@Composable
fun RenameForm(title: String, name: String, original: String, onSave: (String) -> Unit) {
    val field = rememberTextFieldState(name)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val label = title
    val ink = Ink.text
    Column(Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 18.dp)) {
        Label(label, Modifier.clearAndSetSemantics { }, size = Type.note, color = Ink.dim)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                state = field,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = textStyle(Type.title),
                cursorBrush = SolidColor(ink),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                onKeyboardAction = { onSave(field.text.toString()) },
                modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = label },
                decorator = { inner ->
                    Box(Modifier.heightIn(min = 48.dp), Alignment.CenterStart) {
                        if (field.text.isEmpty()) Label(
                            original, Modifier.padding(start = 4.dp).clearAndSetSemantics { }, size = Type.title, color = Ink.dim,
                        )
                        inner()
                    }
                },
            )
            if (field.text.isNotEmpty()) Box(
                Modifier.offset(x = 16.dp).size(48.dp).quietClick { field.clearText() }, Alignment.Center,
            ) { CloseIcon(stringResource(R.string.clear), Ink.dim) }
        }
        Hairline(color = Ink.dim)
        PillButton(stringResource(R.string.save), Modifier.fillMaxWidth().padding(top = 20.dp)) { onSave(field.text.toString()) }
    }
}
