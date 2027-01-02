package shim

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.lessphone.*
import java.util.Locale
import kotlin.io.encoding.Base64

// ---- What JavaScript does better: dates in words, time zones and sorting ----

internal expect fun jsNow(): Double
internal expect fun jsIso(ms: Double): String
internal expect fun jsParse(text: String): Double
internal expect fun jsWall(ms: Double): Double
internal expect fun jsFromWall(ms: Double): Double
internal expect fun jsFormat(ms: Double, tag: String, options: String, utc: Boolean): String
internal expect fun jsNfd(text: String): String
internal expect fun jsCompare(a: String, b: String): Int
internal expect fun jsPlural(tag: String, n: Int): String
internal expect fun jsFont(): String
expect fun jsListen(f: (String, String) -> Unit)
expect fun jsTell(state: String)
expect fun jsFailed(text: String)
expect fun jsCopy(text: String): Boolean
expect fun startViewport(content: @Composable () -> Unit)

object Js {
    fun isoDate(ms: Double) = jsIso(ms)
    fun parseUtc(text: String) = jsParse(text)
    fun toWall(ms: Double) = jsWall(ms)
    fun fromWall(ms: Double) = jsFromWall(ms)
    fun formatUtc(ms: Double, tag: String, options: String) = jsFormat(ms, tag, options, true)
    fun formatLocal(ms: Double, tag: String, options: String) = jsFormat(ms, tag, options, false)
    fun decompose(text: String) = jsNfd(text)
    fun compare(a: String, b: String) = jsCompare(a, b)
    fun pluralKind(tag: String, n: Int) = jsPlural(tag, n)
}

/** The phone's clock. It runs like the real one, and can be moved ahead. */
object System {
    var ahead = 0L
    fun currentTimeMillis(): Long = jsNow().toLong() + ahead
}

// ---- Android's context, as far as the screens ask for it ----

object Context { val assets = Assets }
object Assets { fun open(name: String) = Reader }
object Reader {
    fun bufferedReader() = this
    fun <T> use(block: (Reader) -> T) = block(this)
    fun readText() = figtreeLicence
}

// ---- Words in five languages ----

object Words {
    val locales = listOf(Locale("en", "en-US"), Locale("es", "es-ES"), Locale("pt", "pt-BR"), Locale("de", "de-DE"), Locale("fr", "fr-FR"))
    var locale by mutableStateOf(locales[0])

    private val strings get() = when (locale.language) { "es" -> strings_es; "pt" -> strings_pt; "de" -> strings_de; "fr" -> strings_fr; else -> strings_en }
    private val plurals get() = when (locale.language) { "es" -> plurals_es; "pt" -> plurals_pt; "de" -> plurals_de; "fr" -> plurals_fr; else -> plurals_en }

    fun string(id: Int, vararg args: Any): String = (strings[id] ?: strings_en[id]!!).let { if (args.isEmpty()) it else it.format(*args) }

    fun plural(id: Int, count: Int, vararg args: Any): String {
        val forms = plurals[id] ?: plurals_en[id]!!
        val text = forms[Js.pluralKind(locale.tag, count)] ?: forms.getValue("other")
        return if (args.isEmpty()) text else text.format(*args)
    }
}

private val slot = Regex("%(?:(\\d+)\\$)?(0?)(\\d*)([ds%])")

fun String.format(vararg args: Any): String {
    var next = 0
    return slot.replace(this) { m ->
        val (place, zero, width, kind) = m.destructured
        if (kind == "%") return@replace "%"
        val text = args[if (place.isEmpty()) next++ else place.toInt() - 1].toString()
        if (width.isEmpty()) text else text.padStart(width.toInt(), if (zero == "0") '0' else ' ')
    }
}

fun Char.titlecase(locale: Locale): String = titlecase()

private val figtreeBytes by lazy { Base64.decode(jsFont()) }

fun Font(
    resId: Int, weight: FontWeight = FontWeight.Normal, style: FontStyle = FontStyle.Normal,
    loadingStrategy: FontLoadingStrategy = FontLoadingStrategy.Blocking, variationSettings: FontVariation.Settings = FontVariation.Settings(),
) = androidx.compose.ui.text.platform.Font("figtree-${weight.weight}", figtreeBytes, weight, style, variationSettings)

// ---- The back button ----

object Back {
    class Handler { var enabled = false; var act: () -> Unit = {} }
    val handlers = mutableListOf<Handler>()
    /** False if nothing was there to go back from. */
    fun press(): Boolean = handlers.lastOrNull { it.enabled }?.act?.invoke() != null
}

// ---- Bars and the keyboard of the simulated phone ----

object Bars {
    val statusHeight = 28.dp
    val navHeight = 20.dp
    val keyboardHeight = 250.dp
}

val WindowInsets.Companion.navigationBars get() = WindowInsets(0.dp, 0.dp, 0.dp, Bars.navHeight)
val WindowInsets.Companion.statusBarsIgnoringVisibility get() = WindowInsets(0.dp, Bars.statusHeight, 0.dp, 0.dp)
val WindowInsets.Companion.safeDrawing get() = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp)
val WindowInsets.Companion.imeAnimationTarget get() = WindowInsets(0.dp, 0.dp, 0.dp, if (Keyboard.shown) Bars.keyboardHeight else 0.dp)
@Composable fun Modifier.navigationBarsPadding() = windowInsetsPadding(WindowInsets.navigationBars)
/** Bars that were already allowed for are not counted twice. */
@Composable fun Modifier.imePadding() = windowInsetsPadding(
    WindowInsets(0.dp, 0.dp, 0.dp, if (Keyboard.shown) (Bars.keyboardHeight - Bars.navHeight).coerceAtLeast(0.dp) else 0.dp),
)

/** The field that is being typed in. A real keyboard writes into it as well. */
object Keyboard : SoftwareKeyboardController {
    class Target(val field: TextFieldState, val done: () -> Unit)
    var target by mutableStateOf<Target?>(null)
    private var hidden by mutableStateOf(false)
    val shown get() = target != null && !hidden
    override fun show() { hidden = false }
    override fun hide() { hidden = true }
}

@Composable
fun BasicTextField(
    state: TextFieldState, modifier: Modifier = Modifier, keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null, lineLimits: TextFieldLineLimits = TextFieldLineLimits.Default,
    textStyle: TextStyle = TextStyle.Default, cursorBrush: Brush, decorator: TextFieldDecorator? = null,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val act by rememberUpdatedState(onKeyboardAction)
    androidx.compose.runtime.LaunchedEffect(source) {
        source.interactions.collect {
            if (it is androidx.compose.foundation.interaction.PressInteraction.Release) Keyboard.show()
        }
    }
    if (focused) DisposableEffect(state) {
        val mine = Keyboard.Target(state) { act?.onKeyboardAction { } }
        Keyboard.target = mine
        Keyboard.show()
        onDispose { if (Keyboard.target === mine) Keyboard.target = null }
    }
    androidx.compose.foundation.text.BasicTextField(
        state = state, modifier = modifier, textStyle = textStyle, keyboardOptions = keyboardOptions, onKeyboardAction = onKeyboardAction,
        lineLimits = lineLimits, cursorBrush = cursorBrush, decorator = decorator, interactionSource = source,
    )
}
