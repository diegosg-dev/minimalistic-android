package app.lessphone.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.lessphone.R
import app.lessphone.core.Extensions
import app.lessphone.core.Friction

private const val DAY = 24

/** What one turn of the dial goes through. Fine where a little matters, coarser further on. */
enum class Scale(val steps: List<Int>) {
    /** Seconds of waiting. */
    Seconds((1..60).toList()),
    /** Minutes of one visit, break or extension. */
    Minutes((1..60).toList()),
    Rest((1..60) + (75..Friction.MAX_REST step 15)),
    ExtraMinutes((1..Extensions.MAX_MINUTES).toList()),
    ExtraCount((1..Extensions.MAX_COUNT).toList()),
    /** Minutes in a day. */
    Daily((5..60 step 5) + (75..240 step 15)),
    /** Hours of a block, up to a week. */
    Hours((1 until DAY) + (1..7).map { it * DAY }),
    /** Visits in a day. */
    Visits((1..30).toList()),
}

/** A time as it stands in a row of choices. */
@Composable
fun Scale.name(value: Int): String = when (this) {
    Scale.Seconds -> stringResource(R.string.sec_short, value)
    Scale.Minutes, Scale.Rest, Scale.ExtraMinutes, Scale.Daily -> if (value % 60 == 0) duration(value * 60_000L) else stringResource(R.string.min_short, value)
    Scale.Visits, Scale.ExtraCount -> "$value"
    Scale.Hours -> if (value < DAY) stringResource(R.string.whole_hours, value) else (value / DAY).let { pluralStringResource(R.plurals.days, it, it) }
}

/** The same time in the middle of the dial: a number and what it counts. */
@Composable
private fun Scale.face(value: Int): Pair<String, String> = when {
    this == Scale.ExtraCount -> "$value" to pluralStringResource(R.plurals.extensions_word, value)
    this == Scale.Visits -> "$value" to pluralStringResource(R.plurals.visits_word, value)
    this == Scale.Seconds -> "$value" to pluralStringResource(R.plurals.seconds_word, value)
    this == Scale.Hours && value >= DAY -> (value / DAY).let { "$it" to pluralStringResource(R.plurals.days_word, it) }
    this == Scale.Hours -> "$value" to pluralStringResource(R.plurals.hours_word, value)
    value < 60 -> "$value" to pluralStringResource(R.plurals.minutes_word, value)
    value % 60 == 0 -> (value / 60).let { "$it" to pluralStringResource(R.plurals.hours_word, it) }
    else -> "%d:%02d".format(value / 60, value % 60) to pluralStringResource(R.plurals.hours_word, 2)
}

/** Any time that is not among the few on offer. [button] says what will happen, with the time in it. */
@Immutable
class Custom(val title: String, val scale: Scale, val value: Int, val button: Int = R.string.set_to, val onSet: (Int) -> Unit)

@Composable
fun CustomForm(custom: Custom, onSet: (Int) -> Unit) {
    val steps = custom.scale.steps
    var at by remember(custom) { mutableIntStateOf(steps.indexOfLast { it <= custom.value }.coerceAtLeast(0) + 1) }
    Column(Modifier.fillMaxWidth().padding(horizontal = Grid.edge).padding(top = 22.dp, bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CardTitle(custom.title, Modifier.padding(bottom = 18.dp))
        Dial(at, 208.dp, steps.size, steps.size, { custom.scale.face(steps[it - 1]) }) { at = it }
        PillButton(stringResource(custom.button, custom.scale.name(steps[at - 1])), Modifier.fillMaxWidth().padding(top = 22.dp)) { onSet(steps[at - 1]) }
    }
}

/** A few good times in one row, and one more for any other. That one shows the time once it is in use. */
@Composable
fun <T> Times(title: String?, options: List<Pair<T, String>>, selected: T, own: String, onCustom: () -> Unit, note: String? = null, onSelect: (T) -> Unit) {
    val other = options.none { it.first == selected }
    ChoiceRow(title, options.map { (value, name) -> Choice(name, value == selected) { onSelect(value) } } + Choice(if (other) own else stringResource(R.string.level_own), other, onCustom), note)
}
