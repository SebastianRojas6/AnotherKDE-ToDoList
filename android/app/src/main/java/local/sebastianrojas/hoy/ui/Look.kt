package local.sebastianrojas.hoy.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import local.sebastianrojas.hoy.R
import kotlin.math.max
import kotlin.math.min

/**
 * The visual tokens of qml/PanelStyle.qml. The colours are the desktop's KDE colour scheme
 * (kdeglobals): the window colour behind, islands in the view colour.
 */
@Immutable
data class Look(
    val ink: Color = Color(0xFFDFE6EE),
    val highlight: Color = Color(0xFF4C4F52),
    val highlightedText: Color = Color(0xFFFFFFFF),
    val positive: Color = Color(0xFF31C193),
    val negative: Color = Color(0xFFFF6A9D),
    val background: Color = Color(0xFF13181C),
    val view: Color = Color(0xFF0B0F11),
) {
    val muted = ink.copy(alpha = 0.6f)
    // Panel Colorizer tints panel icons with the highlight hue at S 0.8, L 0.85.
    val tint: Color = hue(highlight)?.let { Color.hsl(it, 0.8f, 0.85f) } ?: ink
    val accent = highlight
    val accentText = highlightedText
    // Opaque islands over a solid background, with a darker border drawn over the fill.
    val islandColor = view
    val islandBorder = Color.Black.copy(alpha = 0.5f)
    val hover = ink.copy(alpha = 0.08f)
    val pressed = ink.copy(alpha = 0.14f)
    val track = ink.copy(alpha = 0.15f)
    val radius = 10.dp
    val gap = 8.dp
    val shadow = 6.dp

    private companion object {
        fun hue(color: Color): Float? {
            val hi = max(color.red, max(color.green, color.blue))
            val lo = min(color.red, min(color.green, color.blue))
            val delta = hi - lo
            if (delta < 1e-4f) return null
            val h = when (hi) {
                color.red -> ((color.green - color.blue) / delta).mod(6f)
                color.green -> (color.blue - color.red) / delta + 2f
                else -> (color.red - color.green) / delta + 4f
            }
            return h * 60f
        }
    }
}

val LocalLook = staticCompositionLocalOf { Look() }

val Mono = FontFamily(
    Font(R.font.adwaita_mono_regular, FontWeight.Normal),
    Font(R.font.adwaita_mono_bold, FontWeight.Bold),
)
