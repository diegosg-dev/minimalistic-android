package app.plain.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.plain.R
import app.plain.core.Align
import app.plain.core.Face
import app.plain.core.Prefs
import app.plain.core.Theme
import app.plain.core.Weight

@Immutable
data class Palette(val back: Color, val text: Color, val dim: Color, val line: Color, val panel: Color, val light: Boolean)

val BlackPalette = Palette(Color.Black, Color.White, Color(0xFF8E8E93), Color(0xFF2A2A2C), Color(0xFF111112), false)
val GraphitePalette = Palette(Color(0xFF17181B), Color(0xFFECECEE), Color(0xFF94969C), Color(0xFF34363B), Color(0xFF212327), false)
val PaperPalette = Palette(Color(0xFFF5F2EB), Color(0xFF1C1B19), Color(0xFF726E66), Color(0xFFDAD5CA), Color(0xFFFFFDF8), true)

fun paletteFor(theme: Theme, dark: Boolean): Palette = when (theme) {
    Theme.Auto -> if (dark) BlackPalette else PaperPalette
    Theme.Black -> BlackPalette
    Theme.Graphite -> GraphitePalette
    Theme.Paper -> PaperPalette
}

/** The user's look, resolved once per change. */
@Immutable
data class Look(
    val palette: Palette = BlackPalette,
    val family: FontFamily = FontFamily.Default,
    val weight: FontWeight = FontWeight.Normal,
    val appText: TextUnit = 22.sp,
    val row: Dp = 57.dp,
    val align: Align = Align.Left,
    val lowercase: Boolean = false,
) {
    fun appName(name: String) = if (lowercase) name.lowercase() else name
    val boxAlign: Alignment
        get() = when (align) {
            Align.Left -> Alignment.CenterStart
            Align.Center -> Alignment.Center
            Align.Right -> Alignment.CenterEnd
        }
    val horizontal: Alignment.Horizontal
        get() = when (align) {
            Align.Left -> Alignment.Start
            Align.Center -> Alignment.CenterHorizontally
            Align.Right -> Alignment.End
        }
}

val LocalLook = staticCompositionLocalOf { Look() }

object Ink {
    val back: Color @Composable get() = LocalLook.current.palette.back
    val text: Color @Composable get() = LocalLook.current.palette.text
    val dim: Color @Composable get() = LocalLook.current.palette.dim
    val line: Color @Composable get() = LocalLook.current.palette.line
    val panel: Color @Composable get() = LocalLook.current.palette.panel
}

/** Margins shared by every screen. */
object Grid {
    val edge = 24.dp
    val ring = 172.dp
}

@OptIn(ExperimentalTextApi::class)
private fun variable(id: Int) = FontFamily(
    listOf(FontWeight.Light, FontWeight.Normal, FontWeight.Medium).map {
        Font(id, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

private val figtree = variable(R.font.figtree)
private val jost = variable(R.font.jost)
private val lora = variable(R.font.lora)
private val mono = variable(R.font.mono)

fun familyFor(face: Face): FontFamily = when (face) {
    Face.System -> FontFamily.Default
    Face.Figtree -> figtree
    Face.Jost -> jost
    Face.Lora -> lora
    Face.Mono -> mono
}

@Composable
fun PlainTheme(prefs: Prefs, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val look = remember(
        prefs.theme, dark, prefs.face, prefs.weight, prefs.textSp, prefs.spacing, prefs.align, prefs.lowercase,
    ) {
        Look(
            palette = paletteFor(prefs.theme, dark),
            family = familyFor(prefs.face),
            weight = when (prefs.weight) {
                Weight.Light -> FontWeight.Light
                Weight.Regular -> FontWeight.Normal
                Weight.Medium -> FontWeight.Medium
            },
            appText = prefs.textSp.sp,
            row = prefs.spacing.dp,
            align = prefs.align,
            lowercase = prefs.lowercase,
        )
    }
    val real = LocalHapticFeedback.current
    val haptics = remember(real, prefs.haptics) { if (prefs.haptics) real else NoHaptics }
    val ink = look.palette.text
    val window = LocalActivity.current?.window
    if (window != null) SideEffect {
        window.decorView.setBackgroundColor(look.palette.back.toArgb())
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = look.palette.light
            isAppearanceLightNavigationBars = look.palette.light
        }
    }
    CompositionLocalProvider(
        LocalLook provides look,
        LocalHapticFeedback provides haptics,
        LocalTextSelectionColors provides remember(ink) { TextSelectionColors(ink, ink.copy(alpha = 0.3f)) },
        content = content,
    )
}

private object NoHaptics : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
}

@Composable
fun textStyle(size: TextUnit, color: Color = Ink.text, weight: FontWeight? = null): TextStyle {
    val look = LocalLook.current
    return TextStyle(color = color, fontSize = size, fontFamily = look.family, fontWeight = weight ?: look.weight)
}

@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 17.sp,
    color: Color = Ink.text,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = 1,
    lineHeight: TextUnit = TextUnit.Unspecified,
    weight: FontWeight? = null,
    /** Steady digits, so the clock never shifts sideways. */
    tabular: Boolean = false,
) {
    BasicText(
        text, modifier,
        style = textStyle(size, color, weight).copy(
            textAlign = align, lineHeight = lineHeight, fontFeatureSettings = if (tabular) "tnum" else null,
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Answers the finger at once, then eases back. */
@Composable
fun Modifier.pressFade(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val alpha by animateFloatAsState(if (pressed) 0.45f else 1f, tween(if (pressed) 40 else 220), label = "press")
    return graphicsLayer { this.alpha = alpha }
}

@Composable
fun Modifier.quietClick(enabled: Boolean = true, role: Role = Role.Button, label: String? = null, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    return pressFade(source).clickable(source, null, enabled, label, role, onClick)
}
