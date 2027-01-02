package app.lessphone.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lessphone.R
import app.lessphone.core.Act
import app.lessphone.core.Prefs
import app.lessphone.core.Trigger

/** The swipes there are to try: those that do something. */
fun Prefs.practice(): List<Trigger> =
    listOf(Trigger.SwipeUp, Trigger.SwipeLeft, Trigger.SwipeRight, Trigger.SwipeDown).filter { action(it).act != Act.None }

/** Each swipe is tried once and ticked off. Nothing opens, and it can be left at any time. */
@Composable
fun PracticePage(prefs: Prefs, appName: (String) -> String?, onDone: () -> Unit) {
    val triggers = remember { prefs.practice() }
    var tried by remember { mutableStateOf(emptySet<Trigger>()) }
    val all = tried.containsAll(triggers)
    val scope = rememberCoroutineScope()
    val panes = remember { PaneState(scope) }
    val haptics = LocalHapticFeedback.current
    Column(
        Modifier.fillMaxSize().background(Ink.back)
            // Told apart exactly as on home. Lock stands for "something that happens once", so nothing opens.
            .pointerInput(Unit) {
                homeSwipes(panes, { Act.Lock }, { false }) {
                    if (it in triggers && it !in tried) {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        tried = tried + it
                    }
                }
            }
            .sidePadding().readable().navigationBarsPadding(),
    ) {
        val short = androidx.compose.ui.platform.LocalWindowInfo.current.containerDpSize.height < 640.dp
        Column(Modifier.weight(1f).fillMaxWidth().padding(top = if (short) topBarClearance(48.dp) else topBarClearance(108.dp))) {
            Label(
                stringResource(R.string.practice_title), Modifier.padding(horizontal = Grid.edge).semantics { heading() },
                size = 28.sp, weight = FontWeight.Light, maxLines = 2, lineHeight = 35.sp,
            )
            Label(
                stringResource(if (all) R.string.practice_done else R.string.practice_note),
                Modifier.padding(horizontal = Grid.edge).padding(top = 12.dp), size = Type.note, color = Ink.dim, maxLines = 4, lineHeight = 22.sp,
            )
            Spacer(Modifier.height(28.dp))
            triggers.forEach { trigger ->
                val done = trigger in tried
                val state = if (done) stringResource(R.string.done) else ""
                Row(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) { stateDescription = state }
                        .padding(horizontal = Grid.edge, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Label(triggerName(trigger), maxLines = 2)
                        Label(actionName(prefs.action(trigger), appName), Modifier.padding(top = 4.dp), size = 14.sp, color = Ink.dim)
                    }
                    Box(Modifier.size(20.dp)) { if (done) Tick() }
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 8.dp, bottom = 16.dp)) {
            if (all) PillButton(stringResource(R.string.setup_next), Modifier.fillMaxWidth(), onClick = onDone)
            else OutlineButton(stringResource(R.string.skip), Modifier.fillMaxWidth(), onClick = onDone)
        }
    }
}

@Composable
private fun Tick() {
    val ink = Ink.text
    Canvas(Modifier.size(20.dp)) {
        val w = 1.75.dp.toPx()
        val corner = Offset(size.width * .4f, size.height * .75f)
        drawLine(ink, Offset(size.width * .1f, size.height * .45f), corner, w, StrokeCap.Round)
        drawLine(ink, corner, Offset(size.width * .9f, size.height * .25f), w, StrokeCap.Round)
    }
}
