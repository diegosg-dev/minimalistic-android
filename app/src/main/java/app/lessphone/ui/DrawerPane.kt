package app.lessphone.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lessphone.R
import app.lessphone.core.AppItem
import app.lessphone.core.Catalog
import app.lessphone.core.normalize
import app.lessphone.core.search
import kotlinx.coroutines.flow.first

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DrawerPane(
    catalog: Catalog,
    panes: PaneState,
    /** Whether a page or a card is on top. */
    covered: Boolean,
    onLaunch: (AppItem) -> Unit,
    onOptions: (AppItem) -> Unit,
    onSettings: () -> Unit,
    onSearchWeb: (String) -> Unit,
    onSystem: (SystemPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val field = rememberTextFieldState()
    val query = field.text.toString()
    val results = remember(catalog, query) { search(catalog.apps, query) }
    val searching = query.isNotBlank()
    val resources = LocalResources.current
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    /** What each page can be found by: any of its words, or its whole name. Read once, not for every letter. */
    val pageWords by remember(resources, locale) {
        lazy {
            SystemPage.entries.map { page ->
                val label = normalize(resources.getString(page.label))
                page to label.split(' ') + normalize(resources.getString(page.words)).split(' ') + label
            }
        }
    }
    val pages = remember(resources, locale, query) {
        val wanted = normalize(query.trim())
        if (wanted.length < 3) emptyList()
        else pageWords.filter { (_, words) -> words.any { it.startsWith(wanted) } }.map { it.first }.take(4)
    }
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val width = window.width.toFloat()
    val height = window.height.toFloat()
    val ink = Ink.text

    val typing = panes.open && !covered

    // Start from the top for a new search.
    LaunchedEffect(query) { list.scrollToItem(0) }
    LaunchedEffect(panes.open) {
        // The list leaves as it is. Filling it again on the way out would cost the movement its frames.
        if (!panes.open) snapshotFlow { panes.progress }.first { it == 0f }
        field.clearText()
        list.scrollToItem(0)
        if (panes.open && panes.keyboard) {
            // The pane must be on screen before it can take focus.
            withFrameNanos { }
            focus.requestFocus()
            keyboard?.show()
        }
    }
    // Whenever something else has the screen, the keyboard goes.
    LaunchedEffect(typing) {
        if (!typing) {
            focusManager.clearFocus()
            keyboard?.hide()
        }
    }
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect { if (it is DragInteraction.Start) keyboard?.hide() }
    }

    val pullToClose = remember(panes, height, list) { PullToClose(panes, height) { !list.canScrollBackward } }
    // If a pull-to-close nested scroll is cancelled without onPreFling, settle any halfway state once scrolling stops.
    LaunchedEffect(list.isScrollInProgress, pullToClose) {
        if (!list.isScrollInProgress) pullToClose.resetIfInterrupted()
    }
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
            .nestedScroll(pullToClose)
            .sidePadding()
            .readable(),
    ) {
        Row(
            Modifier.fillMaxWidth()
                // The search box does not scroll, but pulling it down is just as clear a way home.
                .draggable(
                    rememberDraggableState {
                        if (it > 0f) panes.enterFrom(Side.Bottom)
                        panes.dragBy(-it / height)
                    },
                    Orientation.Vertical,
                    onDragStopped = { panes.settle(-it / height) },
                )
                .padding(start = Grid.edge, end = Grid.edge, top = topBarClearance(36.dp), bottom = 10.dp)
                .background(Ink.panel, RoundedCornerShape(14.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SearchIcon(Modifier.padding(start = 16.dp).size(18.dp).quietClick { focus.requestFocus(); keyboard?.show() })
            val searchLabel = stringResource(R.string.search_apps)
            BasicTextField(
                state = field,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = textStyle(17.sp),
                cursorBrush = SolidColor(ink),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Go,
                ),
                onKeyboardAction = {
                    val first = results.firstOrNull()
                    if (searching && first != null) onLaunch(first)
                    else if (pages.isNotEmpty()) onSystem(pages.first())
                    else if (searching) onSearchWeb(query.trim())
                    else keyboard?.hide()
                },
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
                    .focusRequester(focus)
                    // Before Android 9 a cleared focus jumps straight back to the first field that would take it.
                    .focusProperties { canFocus = typing }
                    .semantics { contentDescription = searchLabel },
                decorator = { inner ->
                    Box(Modifier.height(50.dp), contentAlignment = Alignment.CenterStart) {
                        // Clear of the cursor.
                        if (field.text.isEmpty()) Label(searchLabel, Modifier.clearAndSetSemantics { }, size = 17.sp, color = Ink.dim)
                        inner()
                    }
                },
            )
            if (query.isNotEmpty()) {
                Box(Modifier.size(48.dp).quietClick { field.clearText() }, Alignment.Center) {
                    CloseIcon(stringResource(R.string.clear))
                }
            }
            Box(Modifier.size(48.dp).quietClick(onClick = onSettings), Alignment.Center) {
                TuneIcon(stringResource(R.string.settings))
            }
        }

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().fadingEdges(10.dp, bottom + 24.dp),
            state = list,
            contentPadding = PaddingValues(top = 10.dp, bottom = bottom + 32.dp),
        ) {
            itemsIndexed(results, key = { _, app -> app.id }, contentType = { _, _ -> 0 }) { i, app ->
                AppRow(app, strong = !searching || i == 0, onLaunch, onOptions)
            }
            items(pages, key = { "page-$it" }) { page ->
                NavRow(stringResource(page.label), stringResource(R.string.phone_settings)) { onSystem(page) }
            }
            if (searching && results.isEmpty()) item(key = "web") {
                NavRow(stringResource(R.string.search_web, query.trim())) { onSearchWeb(query.trim()) }
            }
        }
    }
}

@Composable
private fun AppRow(
    app: AppItem, strong: Boolean,
    onLaunch: (AppItem) -> Unit, onOptions: (AppItem) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val ink by animateColorAsState(if (strong) Ink.text else Ink.dim, tween(120), label = "row")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Grid.listRow)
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
            .padding(horizontal = Grid.edge),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(app.name, Modifier.weight(1f), size = 19.sp, color = ink)
        ProfileTag(app.entry)
    }
}

/**
 * Pulling down from the top of the list closes it, tracking the finger both ways. Only when the finger
 * came down at the top: scrolling back up through the list must not throw the user out of it.
 */
private class PullToClose(private val panes: PaneState, private val travel: Float, private val atTop: () -> Boolean) : NestedScrollConnection {
    /** Whether this gesture may close the list. Null between gestures. */
    private var fromTop: Boolean? = null

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && fromTop == null) fromTop = atTop()
        if (source != NestedScrollSource.UserInput || panes.progress >= 1f || available.y >= 0f) return Offset.Zero
        val before = panes.progress
        panes.dragBy(-available.y / travel)
        return Offset(0f, (before - panes.progress) * travel)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y <= 0f || fromTop != true) return Offset.Zero
        panes.enterFrom(Side.Bottom)
        panes.dragBy(-available.y / travel)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        fromTop = null
        if (panes.progress >= 1f || panes.progress <= 0f) return Velocity.Zero
        panes.settle(-available.y / travel)
        return available
    }

    fun resetIfInterrupted() {
        if (fromTop != null) {
            fromTop = null
            if (panes.progress > 0f && panes.progress < 1f) panes.settle(0f)
        }
    }
}
