package app.lessphone.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lessphone.R
import app.lessphone.core.AppItem
import app.lessphone.core.Spent

class MenuChoice(val label: String, val enabled: Boolean = true, val value: String? = null, val onClick: () -> Unit)

/** Clear of the edges, the keyboard and the system bars, even the status bar while it is hidden: it can slide back in. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Modifier.cardMargins(): Modifier =
    windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility).navigationBarsPadding().imePadding().padding(12.dp)

/** How far everything behind a question goes out of focus. Phones before Android 12 only dim it. */
val SOFT = 14.dp

/** The one container for everything that comes up over a page: questions, menus, renaming, blocking. */
@Composable
fun CardFrame(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Column(
        modifier.padding(horizontal = 8.dp).widthIn(max = 400.dp).fillMaxWidth().clip(RoundedCornerShape(34.dp)).background(Ink.card)
            // Taps between rows must not fall through.
            .pointerInput(Unit) { detectTapGestures { } }
            .animateContentSize(spring(Spring.DampingRatioNoBouncy, 500f))
            .verticalScroll(scroll, enabled = scroll.maxValue > 0),
        content = content,
    )
}

/**
 * A card in the middle of the screen, over whatever is there. Nothing comes up from the bottom.
 * A tap beside it is the same as leaving. Keeps its last content while it goes.
 */
@Composable
fun <T : Any> CenterCard(value: T?, onDismiss: () -> Unit, content: @Composable (T) -> Unit) {
    var last by remember { mutableStateOf(value) }
    if (value != null) last = value
    LaunchedEffect(value) {
        if (value == null) {
            delay(180)
            last = null
        }
    }
    // A tap while the card is already leaving must not close what is under it or fire card buttons again.
    val dismiss by rememberUpdatedState { if (value != null) onDismiss() }
    val active by rememberUpdatedState(value != null)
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
            val blockExiting = Modifier.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (!active) event.changes.forEach { it.consume() }
                    }
                }
            }
            CardFrame(Modifier.cardMargins().then(blockExiting)) { last?.let { key(it) { content(it) } } }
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

/** An empty field shows the [original] name, and saving it brings that name back unless [requireText] is set. */
@Composable
fun RenameForm(
    title: String,
    name: String,
    original: String,
    done: String = stringResource(R.string.save),
    keyboard: KeyboardType = KeyboardType.Text,
    requireText: Boolean = false,
    validate: ((String) -> String?)? = null,
    onSave: (String) -> Unit,
) {
    val field = rememberTextFieldState(name)
    val focus = remember { FocusRequester() }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(field.text) { error = null }
    val canSave = !requireText || field.text.isNotBlank()
    fun submit() {
        if (!canSave) return
        val value = field.text.toString()
        val message = validate?.invoke(value)
        if (message != null) {
            error = message
            return
        }
        onSave(value)
    }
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
                keyboardOptions = KeyboardOptions(if (keyboard == KeyboardType.Uri) KeyboardCapitalization.None else KeyboardCapitalization.Sentences, keyboardType = keyboard, imeAction = ImeAction.Done),
                onKeyboardAction = { submit() },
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
        if (error != null) Label(
            error!!,
            Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            size = 14.sp,
            color = Ink.text,
            maxLines = 3,
            lineHeight = 20.sp,
        )
        PillButton(done, Modifier.fillMaxWidth().padding(top = 20.dp), enabled = canSave, onClick = ::submit)
    }
}
