package local.sebastianrojas.hoy.ui

import android.graphics.BlurMaskFilter
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.sebastianrojas.hoy.R
import local.sebastianrojas.hoy.data.DaySummary

const val SHORT_MS = 150
const val LONG_MS = 250
val OutCubic = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
val OutBack = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)

/** A shadow that only shows outside a translucent shape, like Kirigami.ShadowedRectangle. */
fun Modifier.outerShadow(size: Dp, corner: Dp, color: Color = Color.Black): Modifier = drawWithCache {
    val radius = corner.toPx()
    val paint = android.graphics.Paint().apply {
        isAntiAlias = true
        this.color = color.copy(alpha = 0.6f).toArgb()
        maskFilter = BlurMaskFilter(size.toPx(), BlurMaskFilter.Blur.NORMAL)
    }
    val shape = Path().apply { addRoundRect(RoundRect(0f, 0f, this@drawWithCache.size.width, this@drawWithCache.size.height, CornerRadius(radius))) }
    onDrawBehind {
        clipPath(shape, ClipOp.Difference) {
            drawIntoCanvas { it.nativeCanvas.drawRoundRect(0f, 0f, this.size.width, this.size.height, radius, radius, paint) }
        }
    }
}

/** qml/Island.qml: a translucent island with a 2 dp border drawn over the fill. */
@Composable
fun Island(
    modifier: Modifier = Modifier,
    focused: Boolean = false,
    padding: Dp = 6.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(look.radius)
    val border by animateColorAsState(
        if (focused) look.tint.copy(alpha = 0.6f) else look.islandBorder, tween(SHORT_MS), label = "border",
    )
    Box(
        modifier
            .outerShadow(look.shadow, look.radius)
            .clip(shape)
            .background(look.islandColor)
            .border(2.dp, border, shape)
            .padding(padding),
        content = content,
    )
}

@Composable
fun KdeIcon(@DrawableRes icon: Int, color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Image(
        painter = painterResource(icon),
        contentDescription = null,
        colorFilter = ColorFilter.tint(color),
        modifier = modifier.size(size),
    )
}

/** qml/IconButton.qml: a flat button whose icon takes the tint colour. */
@Composable
fun IconButton(
    @DrawableRes icon: Int,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = LocalLook.current.tint,
    size: Dp = 40.dp,
) {
    val look = LocalLook.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(if (pressed) look.pressed else Color.Transparent)
            .clickable(interaction, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .alpha(if (enabled) 1f else 0.35f),
        contentAlignment = Alignment.Center,
    ) {
        KdeIcon(icon, color)
    }
}

/** qml/TaskCheck.qml: a hollow circle that fills with the positive colour. */
@Composable
fun TaskCheck(done: Boolean, title: String, onToggle: (() -> Unit)?, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val fill by animateColorAsState(
        if (done) look.positive else if (pressed) look.hover else Color.Transparent, tween(LONG_MS), label = "fill",
    )
    val scale by animateFloatAsState(if (pressed) 0.86f else 1f, tween(SHORT_MS), label = "press")
    val markAlpha by animateFloatAsState(if (done) 1f else 0f, tween(LONG_MS), label = "mark")
    val markScale by animateFloatAsState(if (done) 1f else 0.4f, tween(LONG_MS, easing = OutBack), label = "markScale")
    val clickable = if (onToggle != null) {
        Modifier.clickable(interaction, null, role = Role.Checkbox, onClick = onToggle)
    } else Modifier
    Box(
        modifier
            .size(44.dp)
            .then(clickable)
            .semantics {
                contentDescription = title
                stateDescription = if (done) "Terminada" else "Pendiente"
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(20.dp)
                .scale(scale)
                .clip(CircleShape)
                .background(fill)
                .then(if (done) Modifier else Modifier.border(1.5.dp, look.tint.copy(alpha = if (pressed) 1f else 0.6f), CircleShape)),
            contentAlignment = Alignment.Center,
        ) {
            KdeIcon(
                R.drawable.kde_object_select, Color.Black.copy(alpha = 0.85f),
                Modifier.alpha(markAlpha).scale(markScale), size = 15.dp,
            )
        }
    }
}

@Composable
fun MonoText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    size: Float = 12f,
    weight: FontWeight = FontWeight.Normal,
    spacing: Float = 1f,
) {
    BasicText(
        text,
        modifier,
        style = TextStyle(fontFamily = Mono, fontSize = size.sp, fontWeight = weight, letterSpacing = spacing.sp, color = color),
        maxLines = 1,
    )
}

/** qml/ProgressMeter.qml: "done/total" and a thin bar. */
@Composable
fun ProgressMeter(done: Int, total: Int) {
    if (total <= 0) return
    val look = LocalLook.current
    val complete = done == total
    val color by animateColorAsState(if (complete) look.positive else look.tint, tween(LONG_MS), label = "meter")
    val fill by animateDpAsState(56.dp * (done.toFloat() / total), tween(LONG_MS, easing = OutCubic), label = "bar")
    Row(
        Modifier.semantics { contentDescription = "$done de $total completadas" },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonoText("$done/$total", color, spacing = 0f)
        Box(Modifier.width(56.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(look.track)) {
            Box(Modifier.width(fill).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(look.positive))
        }
    }
}

/** qml/DayDot.qml: green when every task of the day was finished, hollow when some stayed open. */
@Composable
fun DayDot(summary: DaySummary?, modifier: Modifier = Modifier, size: Dp = 6.dp) {
    val look = LocalLook.current
    val shown = summary?.hasTasks == true
    Box(
        modifier
            .size(size)
            .alpha(if (shown) 1f else 0f)
            .clip(CircleShape)
            .then(
                if (summary?.complete == true) Modifier.background(look.positive)
                else Modifier.border(1.dp, look.tint, CircleShape)
            )
    )
}

/** The text buttons of qml/SyncView.qml. */
@Composable
fun TextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true) {
    val look = LocalLook.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .height(44.dp)
            .clip(shape)
            .background(
                if (primary) look.accent.copy(alpha = if (pressed) 0.7f else 0.9f)
                else if (pressed) look.pressed else Color.Transparent
            )
            .then(if (primary) Modifier else Modifier.border(1.dp, look.track, shape))
            .clickable(interaction, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.5f)
            .padding(PaddingValues(horizontal = 12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        MonoText(text, if (primary) look.accentText else look.tint)
    }
}
