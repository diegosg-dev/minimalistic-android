package app.plain.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import app.plain.R
import app.plain.core.Act
import app.plain.core.AppItem
import app.plain.core.Prefs
import app.plain.core.Trigger
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the home screen can ask for. */
class HomeActions(
    val launch: (AppItem) -> Unit = {},
    val options: (AppItem) -> Unit = {},
    val reorder: (List<String>) -> Unit = {},
    val trigger: (Trigger) -> Unit = {},
    val editShortcut: (Trigger) -> Unit = {},
    val settings: () -> Unit = {},
    val chooseApps: () -> Unit = {},
    val openList: () -> Unit = {},
)

/** One line at the bottom of home for something that needs the user, such as limits that are off. */
class Notice(val text: String, val onClick: () -> Unit)

@Composable
fun HomePane(
    info: HomeInfo,
    prefs: Prefs,
    favourites: List<AppItem>,
    appName: (String) -> String?,
    notice: Notice?,
    panes: PaneState,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    screenTime: Long? = null,
    /** How the week went, right under the clock, on the one day it is shown. */
    week: Notice? = null,
    /** Shown small beside an app, such as the minutes left of its session. */
    status: (AppItem) -> String? = { null },
    waiting: Set<String> = emptySet(),
) {
    val act by rememberUpdatedState(actions)
    val now by rememberUpdatedState(prefs)
    val haptics = LocalHapticFeedback.current
    Box(
        modifier
            .fillMaxSize()
            .pointerInput(panes) {
                homeSwipes(panes, { now.action(it).act }, { now.listKeyboard }) {
                    haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    act.trigger(it)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { act.trigger(Trigger.DoubleTap) },
                    onLongPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        act.settings()
                    },
                )
            },
    ) {
        val clock: @Composable () -> Unit = {
            Clock(info) { act.trigger(it) }
            if (week != null) Row(
                Modifier.heightIn(min = 48.dp).quietClick(onClick = week.onClick).padding(horizontal = Grid.edge),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label(week.text, Modifier.weight(1f, fill = false), size = Type.note, color = Ink.dim, maxLines = 2)
                Chevron(Modifier.padding(start = 10.dp))
            }
        }
        val window = LocalWindowInfo.current.containerSize
        val wide = window.width > window.height
        val apps: @Composable (Modifier) -> Unit = { modifier ->
            BoxWithConstraints(modifier) {
                val height = maxHeight
                if (favourites.isEmpty()) {
                    Box(Modifier.fillMaxSize(), Alignment.Center) { EmptyHome(Modifier) { act.chooseApps() } }
                } else {
                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Favourites(favourites, min(Grid.row, height / favourites.size), act, status, waiting)
                    }
                }
            }
        }
        Column(Modifier.fillMaxSize().sidePadding().navigationBarsPadding()) {
            if (wide) Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { clock() }
                apps(Modifier.weight(1f).fillMaxHeight().padding(top = 24.dp))
            } else {
                clock()
                apps(Modifier.weight(1f).fillMaxWidth())
            }
            if (notice != null) OutlineButton(
                notice.text, Modifier.align(Alignment.CenterHorizontally).padding(horizontal = Grid.edge, vertical = 8.dp), onClick = notice.onClick,
            )
            if (!prefs.canReachList) {
                val allApps = stringResource(R.string.act_apps)
                Label(
                    allApps, Modifier.align(Alignment.CenterHorizontally).quietClick { act.openList() }
                        .padding(horizontal = 20.dp, vertical = 14.dp).semantics { contentDescription = allApps },
                    size = 16.sp,
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (trigger in listOf(Trigger.LeftCorner, Trigger.BottomCenter, Trigger.RightCorner)) {
                    Box(Modifier.weight(1f)) {
                        Shortcut(trigger, prefs, appName, screenTime, act)
                    }
                }
            }
        }
    }
}

/** The first thing anyone sees of Plain. */
@Composable
private fun EmptyHome(modifier: Modifier, onChoose: () -> Unit) {
    Column(modifier.fillMaxWidth().padding(horizontal = Grid.edge)) {
        Label(stringResource(R.string.welcome_title), size = 28.sp, weight = FontWeight.Light, maxLines = 4, lineHeight = 35.sp)
        Label(
            stringResource(R.string.welcome_body), Modifier.padding(top = 14.dp), size = Type.note, color = Ink.dim, maxLines = 4, lineHeight = 22.sp,
        )
        PillButton(stringResource(R.string.choose_home_apps), Modifier.fillMaxWidth().padding(top = 28.dp), onClick = onChoose)
        Label(
            stringResource(R.string.hint_empty_home), Modifier.fillMaxWidth().padding(top = 18.dp), size = 14.sp, color = Ink.dim,
            align = TextAlign.Center, maxLines = 2,
        )
    }
}

@Composable
private fun Shortcut(
    trigger: Trigger, prefs: Prefs, appName: (String) -> String?, screenTime: Long?, act: HomeActions,
) {
    val action = prefs.action(trigger)
    if (action.act == Act.None) return
    val name = actionName(action, appName)
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).pressFade(source)
            .combinedClickable(
                interactionSource = source, indication = null, role = Role.Button,
                onLongClickLabel = stringResource(R.string.change_shortcut),
                onLongClick = { act.editShortcut(trigger) },
                onClick = { act.trigger(trigger) },
            ),
        when (trigger) {
            Trigger.LeftCorner -> Alignment.CenterStart
            Trigger.RightCorner -> Alignment.CenterEnd
            else -> Alignment.Center
        },
    ) {
        when (action.act) {
            Act.Phone, Act.Camera -> {
                val icon = if (action.act == Act.Phone) R.drawable.ic_phone else R.drawable.ic_camera
                Image(painterResource(icon), name, Modifier.padding(horizontal = 12.dp).size(24.dp), colorFilter = ColorFilter.tint(Ink.text))
            }
            Act.Today -> {
                val value = screenTime?.let { duration(it) } ?: name
                Row(
                    Modifier.semantics { contentDescription = if (screenTime == null) name else "$name, $value" },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Canvas(Modifier.size(18.dp)) {
                        val h = size.height
                        listOf(.4f, .9f, .65f).forEachIndexed { index, fraction ->
                            val x = size.width * (index + 1) / 4
                            drawLine(Ink.text, Offset(x, h * .95f), Offset(x, h * (.95f - fraction)), 1.7.dp.toPx(), StrokeCap.Round)
                        }
                    }
                    FitLabel(value, Modifier.padding(start = 6.dp), size = 15.sp)
                }
            }
            else -> FitLabel(name, Modifier.padding(horizontal = 8.dp), size = 15.sp)
        }
    }
}

// ---- Clock ----

@Composable
internal fun Clock(info: HomeInfo, onTrigger: (Trigger) -> Unit) {
    val short = LocalWindowInfo.current.containerDpSize.height < 640.dp
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = Grid.edge)
            .padding(top = if (short) 16.dp else 24.dp, bottom = if (short) 4.dp else 12.dp),
    ) {
        val scale = min(maxWidth / 3.75f, if (short) 60.dp else 83.dp)
        val digits = with(LocalDensity.current) { scale.toSp() }
        val gap = scale * .26f
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(
                info.time,
                Modifier.quietClick { onTrigger(Trigger.TapClock) }
                    .padding(end = scale * .12f)
                    .clearAndSetSemantics { text = AnnotatedString(info.time) },
                transitionSpec = { fadeIn(tween(360)) togetherWith fadeOut(tween(360)) }, label = "time",
            ) { time ->
                Box(Modifier.width(scale * 1.34f).height(scale * 2.08f)) {
                    FitLabel(
                        time.substringBefore(':').padStart(2, '0'), Modifier.align(Alignment.TopCenter),
                        size = digits, weight = FontWeight.Medium,
                    )
                    FitLabel(
                        time.substringAfter(':'), Modifier.align(Alignment.BottomCenter),
                        size = digits, weight = FontWeight.Light,
                    )
                }
            }
            Canvas(Modifier.width(1.dp).height(scale * 1.52f)) { drawRect(Ink.soft) }
            Column(Modifier.weight(1f)) {
                Column(
                    Modifier.fillMaxWidth().quietClick { onTrigger(Trigger.TapDate) }
                        .padding(start = gap, top = 8.dp, bottom = if (short || info.alarm != null) 0.dp else 12.dp)
                        .clearAndSetSemantics { text = AnnotatedString(info.date) },
                ) {
                    if (info.weekday.isNotEmpty()) Label(info.weekday, size = 23.sp)
                    Label(info.monthDay, Modifier.padding(top = 3.dp), size = 18.sp, color = Ink.dim, maxLines = 2)
                }
                if (info.alarm != null) NextAlarm(info.alarm, gap) { onTrigger(Trigger.TapClock) }
                val battery = stringResource(R.string.battery, info.battery)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).quietClick { onTrigger(Trigger.TapBattery) }
                        .padding(start = gap)
                        .clearAndSetSemantics { contentDescription = battery },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Label("${info.battery}%", size = 16.sp, color = Ink.dim, tabular = true)
                    Canvas(Modifier.padding(start = 14.dp, end = 8.dp).weight(1f).height(3.dp)) {
                        val end = Offset(size.width, center.y)
                        val start = Offset(0f, center.y)
                        drawLine(Ink.soft, start, end, size.height, StrokeCap.Round)
                        if (info.battery > 0) drawLine(
                            Ink.text, start, Offset(size.width * info.battery / 100, center.y), size.height, StrokeCap.Round,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NextAlarm(time: String, gap: Dp, onClick: () -> Unit) {
    val spoken = stringResource(R.string.next_alarm, time)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).quietClick(onClick = onClick).padding(start = gap).clearAndSetSemantics { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.ic_alarm), null, Modifier.size(12.dp), colorFilter = ColorFilter.tint(Ink.dim))
        Label(time, Modifier.padding(start = 4.dp), size = 12.sp, color = Ink.dim)
    }
}

/** The timer ring. Without a [fraction] only the faint track remains. */
@Composable
fun Ring(fraction: Float?, modifier: Modifier = Modifier, diameter: Dp = Grid.ring, animated: Boolean = true, content: @Composable () -> Unit) {
    val text = Ink.text
    val line = Ink.line
    val eased by animateFloatAsState(fraction ?: 0f, tween(500), label = "ring")
    val sweep = if (animated) eased else fraction ?: 0f
    Box(modifier.size(diameter), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 1.5.dp.toPx()
            val topLeft = Offset(w / 2, w / 2)
            val area = Size(size.width - w, size.height - w)
            drawArc(line, 0f, 360f, false, topLeft, area, style = Stroke(w))
            if (sweep > 0f) drawArc(text, -90f, 360f * sweep.coerceIn(0f, 1f), false, topLeft, area, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

// ---- Gestures ----

private const val FLICK_MS = 250L

/**
 * One gesture, one of four directions, fixed once the finger has clearly moved. A direction that
 * opens the app list follows the finger from the first pixel; the others fire once, part way.
 */
private suspend fun PointerInputScope.homeSwipes(
    panes: PaneState,
    actFor: (Trigger) -> Act,
    listKeyboard: () -> Boolean,
    fire: (Trigger) -> Unit,
) {
    val threshold = 44.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
        var over = Offset.Zero
        val start = awaitTouchSlopOrCancellation(down.id) { change, past ->
            over = past
            change.consume()
        } ?: return@awaitEachGesture
        val moved = start.position - down.position
        val trigger = when {
            abs(moved.y) >= abs(moved.x) -> if (moved.y < 0) Trigger.SwipeUp else Trigger.SwipeDown
            else -> if (moved.x < 0) Trigger.SwipeLeft else Trigger.SwipeRight
        }
        fun along(o: Offset) = when (trigger) {
            Trigger.SwipeUp -> -o.y
            Trigger.SwipeDown -> o.y
            Trigger.SwipeLeft -> -o.x
            else -> o.x
        }
        val act = actFor(trigger)
        val opens = act.opensList
        // The sheet moves exactly as far as the finger.
        val travel = (if (trigger == Trigger.SwipeUp || trigger == Trigger.SwipeDown) size.height else size.width).toFloat()
        if (opens) {
            panes.prepare(
                keyboard = act == Act.Search || listKeyboard(),
                from = when (trigger) {
                    Trigger.SwipeUp -> Side.Bottom
                    Trigger.SwipeDown -> Side.Top
                    Trigger.SwipeLeft -> Side.Right
                    else -> Side.Left
                },
            )
            panes.dragBy(along(over) / travel)
        }
        var fired = act == Act.None
        tracker.addPosition(start.uptimeMillis, start.position)
        val released = drag(start.id) { change ->
            tracker.addPosition(change.uptimeMillis, change.position)
            if (opens) panes.dragBy(along(change.position - change.previousPosition) / travel)
            else if (!fired && along(change.position - down.position) > threshold) {
                fired = true
                fire(trigger)
            }
            change.consume()
        }
        if (opens) {
            val v = tracker.calculateVelocity()
            var speed = if (released) along(Offset(v.x, v.y)) else 0f
            // A slow phone may report so few points of a quick flick that no speed can be read from them.
            val end = currentEvent.changes.firstOrNull { it.id == down.id }
            if (released && speed == 0f && end != null) {
                val ms = end.uptimeMillis - down.uptimeMillis
                if (ms in 1..FLICK_MS) speed = along(end.position - down.position) * 1000f / ms
            }
            panes.settle(speed / travel)
        }
    }
}

// ---- Favourites ----

/** Tap to open, hold for options, hold and move to reorder. */
@Composable
private fun BoxScope.Favourites(
    items: List<AppItem>, pitch: Dp, act: HomeActions, status: (AppItem) -> String?, waiting: Set<String>,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val pitchPx = with(density) { pitch.toPx() }
    var order by remember(items) { mutableStateOf(items.map { it.id }) }
    var held by remember { mutableStateOf<String?>(null) }
    var heldY by remember { mutableFloatStateOf(0f) }
    // Text must still fit when many favourites or a large font share a small screen.
    val textSize: TextUnit = with(density) {
        val limit = (pitch * 0.7f).toSp()
        if (limit.value < Type.app.value) limit else Type.app
    }

    fun move(id: String, by: Int) {
        val from = order.indexOf(id)
        val to = (from + by).coerceIn(order.indices)
        if (from >= 0 && from != to) act.reorder(order.toMutableList().apply { add(to, removeAt(from)) })
    }

    val upLabel = stringResource(R.string.move_up)
    val downLabel = stringResource(R.string.move_down)
    val optionsLabel = stringResource(R.string.options)

    Box(Modifier.fillMaxWidth().height(pitch * items.size)) {
        // Composition order stays fixed while dragging, so the row under the finger is never recreated.
        items.forEach { item ->
            key(item.id) {
                val slot = order.indexOf(item.id).coerceAtLeast(0) * pitchPx
                val y = remember { Animatable(slot) }
                val isHeld = held == item.id
                LaunchedEffect(slot, isHeld) {
                    if (!isHeld) y.animateTo(slot, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow))
                }
                val lift by animateFloatAsState(if (isHeld) 1f else 0f, spring(stiffness = Spring.StiffnessMedium), label = "lift")
                val fade by animateFloatAsState(if (held == null || isHeld) 1f else 0.35f, tween(160), label = "fade")
                val source = remember { MutableInteractionSource() }
                val current by rememberUpdatedState(item)
                val currentPitch by rememberUpdatedState(pitchPx)

                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .offset { IntOffset(0, (if (isHeld) heldY else y.value).roundToInt()) }
                        .graphicsLayer {
                            alpha = fade
                            scaleX = 1f + 0.06f * lift
                            scaleY = scaleX
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(
                                0f, 0.5f,
                            )
                        }
                        .height(pitch)
                        .widthIn(min = 132.dp)
                        .pressFade(source)
                        .clickable(source, indication = null, role = Role.Button) { act.launch(item) }
                        .pointerInput(item.id) {
                            var travelled = 0f
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    travelled = 0f
                                    heldY = order.indexOf(current.id) * currentPitch
                                    held = current.id
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    travelled += abs(amount.y)
                                    heldY = (heldY + amount.y).coerceIn(0f, order.lastIndex * currentPitch)
                                    val from = order.indexOf(current.id)
                                    val to = (heldY / currentPitch).roundToInt().coerceIn(order.indices)
                                    if (from >= 0 && from != to) {
                                        order = order.toMutableList().apply { add(to, removeAt(from)) }
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                                    }
                                },
                                onDragEnd = {
                                    held = null
                                    if (travelled < viewConfiguration.touchSlop) act.options(current)
                                    else act.reorder(order)
                                },
                                onDragCancel = {
                                    held = null
                                    order = items.map { it.id }
                                },
                            )
                        }
                        .semantics {
                            customActions = listOf(
                                CustomAccessibilityAction(optionsLabel) { act.options(item); true },
                                CustomAccessibilityAction(upLabel) { move(item.id, -1); true },
                                CustomAccessibilityAction(downLabel) { move(item.id, 1); true },
                            )
                        }
                        .padding(horizontal = Grid.edge),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label(item.name, Modifier.weight(1f, fill = false), size = textSize)
                        ProfileTag(item.entry, Modifier.padding(start = 10.dp))
                        item.inside?.let { inside ->
                            val count = pluralStringResource(R.plurals.apps, inside.size, inside.size)
                            Chevron(Modifier.padding(start = 12.dp).semantics { contentDescription = count })
                        }
                        if (item.entry.pkg in waiting || item.inside?.any { it.entry.pkg in waiting } == true) {
                            val ink = Ink.dim
                            val label = stringResource(R.string.something_new)
                            Canvas(Modifier.padding(start = 10.dp).size(6.dp).semantics { contentDescription = label }) { drawCircle(ink) }
                        }
                        status(item)?.let { Label(it, Modifier.padding(start = 10.dp), size = 13.sp, color = Ink.dim, tabular = true) }
                    }
                }
            }
        }
    }
}
