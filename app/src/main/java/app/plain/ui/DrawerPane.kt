package app.plain.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import app.plain.R
import app.plain.core.Align
import app.plain.core.AppItem
import app.plain.core.Catalog
import app.plain.core.search
import kotlin.math.ceil
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DrawerPane(
    catalog: Catalog,
    letterIndex: Boolean,
    panes: PaneState,
    onLaunch: (AppItem) -> Unit,
    onOptions: (AppItem) -> Unit,
    onSettings: () -> Unit,
    onSearchWeb: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val field = rememberTextFieldState()
    val query = field.text.toString()
    val results = remember(catalog, query) { search(catalog.apps, query) }
    val searching = query.isNotBlank()
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val width = window.width.toFloat()
    val height = window.height.toFloat()
    val look = LocalLook.current
    val ink = Ink.text

    LaunchedEffect(panes.open) {
        if (panes.open) {
            if (panes.keyboard) {
                // The pane must be on screen before it can take focus.
                withFrameNanos { }
                focus.requestFocus()
                keyboard?.show()
            }
        } else {
            keyboard?.hide()
            focusManager.clearFocus()
            field.clearText()
        }
    }
    // Start from the top for a new search, and again next time the list opens.
    LaunchedEffect(query, panes.open) { list.scrollToItem(0) }
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect { if (it is DragInteraction.Start) keyboard?.hide() }
    }

    val pullToClose = remember(panes, height) { PullToClose(panes, height) }
    // Jump straight to the final keyboard size: one layout instead of one per animation frame.
    val bottom = with(density) {
        maxOf(WindowInsets.imeAnimationTarget.getBottom(this), WindowInsets.navigationBars.getBottom(this)).toDp()
    }

    Column(
        modifier
            .fillMaxSize()
            .draggable(
                rememberDraggableState {
                    // Leaves towards the side it is pushed to.
                    panes.enterFrom(if (it > 0) Side.Right else Side.Left)
                    panes.dragBy((if (panes.side == Side.Left) it else -it) / width)
                },
                Orientation.Horizontal,
                onDragStopped = { panes.settle((if (panes.side == Side.Left) it else -it) / width) },
            )
            .nestedScroll(pullToClose),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 36.dp).height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val searchLabel = stringResource(R.string.search_apps)
            BasicTextField(
                state = field,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = textStyle(22.sp),
                cursorBrush = SolidColor(ink),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Go,
                ),
                onKeyboardAction = {
                    val first = results.firstOrNull()
                    if (searching && first != null) onLaunch(first)
                    else if (searching) onSearchWeb(query.trim())
                    else keyboard?.hide()
                },
                modifier = Modifier
                    .weight(1f)
                    .padding(start = Grid.edge)
                    .focusRequester(focus)
                    .semantics { contentDescription = searchLabel },
                decorator = { inner ->
                    val line = if (searching) ink else Ink.line
                    Box(
                        Modifier.height(48.dp).drawBehind {
                            val w = 1.5.dp.toPx()
                            drawLine(line, Offset(0f, size.height - w / 2), Offset(size.width, size.height - w / 2), w, StrokeCap.Round)
                        },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (field.text.isEmpty()) Label(searchLabel, Modifier.clearAndSetSemantics { }, size = 22.sp, color = Ink.dim)
                        inner()
                    }
                },
            )
            Box(
                Modifier.padding(start = 6.dp, end = 12.dp).size(48.dp)
                    .quietClick { if (query.isEmpty()) onSettings() else field.clearText() },
                contentAlignment = Alignment.Center,
            ) {
                if (query.isEmpty()) TuneIcon(stringResource(R.string.settings)) else CloseIcon(stringResource(R.string.clear))
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                Modifier.fillMaxSize().fadingEdges(14.dp, bottom + 28.dp),
                state = list,
                contentPadding = PaddingValues(top = 10.dp, bottom = bottom + 32.dp),
            ) {
                itemsIndexed(results, key = { _, app -> app.id }, contentType = { _, _ -> 0 }) { i, app ->
                    // While searching, only the app that Go will open is at full strength.
                    AppRow(app, strong = !searching || i == 0, onLaunch, onOptions)
                }
                if (searching && results.isEmpty()) item(key = "web") {
                    NavRow(stringResource(R.string.search_web, query.trim())) { onSearchWeb(query.trim()) }
                }
            }
            if (letterIndex && !searching && catalog.sections.size > 1) {
                val edge = if (look.align == Align.Right) Alignment.CenterStart else Alignment.CenterEnd
                LetterIndex(catalog, list, Modifier.align(edge).padding(bottom = bottom)) { keyboard?.hide() }
            }
        }
    }
}

@Composable
private fun AppRow(app: AppItem, strong: Boolean, onLaunch: (AppItem) -> Unit, onOptions: (AppItem) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val look = LocalLook.current
    val source = remember { MutableInteractionSource() }
    val ink by animateColorAsState(if (strong) Ink.text else Ink.dim, tween(120), label = "row")
    // The letter index lives on the empty side.
    val start = if (look.align == Align.Left) Grid.edge else 52.dp
    val end = if (look.align == Align.Right) Grid.edge else 52.dp
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = look.row.coerceIn(46.dp, 64.dp))
            .pressFade(source)
            .combinedClickable(
                source, indication = null,
                onLongClickLabel = stringResource(R.string.options),
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onOptions(app)
                },
                onClick = { onLaunch(app) },
            )
            .padding(start = start, end = end),
        horizontalArrangement = Arrangement.spacedBy(10.dp, look.horizontal),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(look.appName(app.name), Modifier.weight(1f, fill = false), size = look.appText, color = ink)
        if (app.entry.work) Label(stringResource(R.string.work), size = 13.sp, color = Ink.dim)
    }
}

/** Slide along the letters to jump. Shrinks to fit above the keyboard instead of being cut off. */
@Composable
private fun LetterIndex(catalog: Catalog, list: LazyListState, modifier: Modifier, onRelease: () -> Unit) {
    val sections = catalog.sections
    val measurer = rememberTextMeasurer(cacheSize = 96)
    val strong = Ink.text
    val dim = Ink.dim
    val small = textStyle(11.sp)
    val large = textStyle(56.sp, weight = FontWeight.Light)
    val mirrored = LocalLook.current.align == Align.Right
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val release by rememberUpdatedState(onRelease)
    var active by remember { mutableStateOf<Int?>(null) }
    val label = stringResource(R.string.app_index)

    BoxWithConstraints(modifier) {
        val height = min(maxHeight - 16.dp, 20.dp * sections.size)
        if (height > 60.dp) Box(
            Modifier
                .width(44.dp)
                .height(height)
                .systemGestureExclusion()
                .semantics { contentDescription = label }
                .pointerInput(sections) {
                    fun jump(y: Float) {
                        val i = (y / size.height * sections.size).toInt().coerceIn(sections.indices)
                        if (i == active) return
                        active = i
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        scope.launch { list.scrollToItem(sections[i].second) }
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        jump(down.position.y)
                        try {
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                if (!change.pressed) break
                                jump(change.position.y)
                            }
                        } finally {
                            active = null
                        }
                        release()
                    }
                }
                .drawBehind {
                    val pitch = size.height / sections.size
                    val every = ceil(12.dp.toPx() / pitch).toInt().coerceAtLeast(1)
                    val x = if (mirrored) 20.dp.toPx() else size.width - 20.dp.toPx()
                    sections.forEachIndexed { i, (letter, _) ->
                        val isActive = i == active
                        if (i % every != 0 && !isActive) return@forEachIndexed
                        val color = if (isActive) strong else dim
                        val text = measurer.measure(letter.toString(), small.copy(color = color))
                        val y = pitch * (i + 0.5f)
                        drawText(text, topLeft = Offset(x - text.size.width / 2f, y - text.size.height / 2f))
                        if (isActive) {
                            val big = measurer.measure(letter.toString(), large)
                            drawText(big, topLeft = Offset(x + (if (mirrored) 92 else -92).dp.toPx() - big.size.width / 2f, y - big.size.height / 2f))
                        }
                    }
                },
        )
    }
}

/** At the top of the list, pulling further down closes it, tracking the finger both ways. */
private class PullToClose(private val panes: PaneState, private val travel: Float) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || panes.progress >= 1f || available.y >= 0f) return Offset.Zero
        val before = panes.progress
        panes.dragBy(-available.y / travel)
        return Offset(0f, (before - panes.progress) * travel)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
        panes.enterFrom(Side.Bottom)
        panes.dragBy(-available.y / travel)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (panes.progress >= 1f || panes.progress <= 0f) return Velocity.Zero
        panes.settle(-available.y / travel)
        return available
    }
}
