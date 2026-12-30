package dev.kinbridge.ui.glass

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.SurfaceMode
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The rim angle when the light stands straight above: brightest along the top. */
const val DefaultRimAngleDeg: Float = 180f

/** What parts one thing from the next where a gap is not enough. */
val LivingGlassColors.hair: Color get() = spec.copy(alpha = 0.11f)

/**
 * The angle of the light along a glass rim, for a sun at [sunX], [sunY] on the picture (0..1, y
 * down). Same convention as a CSS linear gradient: 180 runs from top to bottom, and the bright end
 * is always on the side of the sun.
 */
fun computeRimAngleDeg(sunX: Float, sunY: Float): Float =
    (Math.toDegrees(atan2((sunX - 0.5f).toDouble(), (0.62f - sunY).toDouble())) + 180.0).toFloat()

/** Words that stand on moving light, or on the place itself, carry a breath of shade with them. */
@Composable
@ReadOnlyComposable
fun TextStyle.onLight(): TextStyle =
    copy(shadow = Shadow(LivingGlassTheme.colors.void.copy(alpha = 0.55f), Offset.Zero, 9f * LocalDensity.current.density))

/** A hairline of light around the glass, brightest where the sun is. */
fun Modifier.livingGlassRim(
    colors: LivingGlassColors,
    rimAngleDeg: Float,
    cornerRadius: Dp,
    strokeWidth: Dp = 1.dp,
): Modifier = drawWithCache {
    val line = EdgeLine(size, cornerRadius.toPx(), strokeWidth.toPx())
    val brush = rimBrush(colors, rimAngleDeg, size)
    onDrawWithContent {
        drawContent()
        line.draw(this, brush)
    }
}

/** A pane of glass: the tint of the place, light falling across it, and a rim. */
fun Modifier.livingGlassSurface(
    colors: LivingGlassColors,
    surfaceMode: SurfaceMode,
    rimAngleDeg: Float,
    cornerRadius: Dp,
    isFloating: Boolean = false,
): Modifier = clip(RoundedCornerShape(cornerRadius))
    .glassFill(colors, surfaceFill(colors, surfaceMode, isFloating), rimAngleDeg)
    .livingGlassRim(colors, rimAngleDeg, cornerRadius)

/** A hollow in the glass, for what one writes in or pours into. Darker under its upper lip. */
fun Modifier.glassWell(colors: LivingGlassColors, cornerRadius: Dp): Modifier =
    clip(RoundedCornerShape(cornerRadius)).drawWithCache {
        val lip = 3.5.dp.toPx()
        val shade = Brush.verticalGradient(
            listOf(colors.void.copy(alpha = 0.30f), colors.void.copy(alpha = 0f)), startY = 0f, endY = lip,
        )
        val line = EdgeLine(size, cornerRadius.toPx(), 1.dp.toPx())
        onDrawBehind {
            drawRect(colors.void.copy(alpha = 0.30f))
            drawRect(shade, size = Size(size.width, lip))
            line.draw(this, colors.hair)
        }
    }

/** A key that stands a little above the glass. */
fun Modifier.glassKey(colors: LivingGlassColors, cornerRadius: Dp): Modifier =
    clip(RoundedCornerShape(cornerRadius)).drawWithCache {
        val body = Brush.verticalGradient(listOf(colors.spec.copy(alpha = 0.13f), colors.spec.copy(alpha = 0.06f)))
        val edge = topLight(colors.spec.copy(alpha = 0.29f), colors.spec.copy(alpha = 0.13f))
        val line = EdgeLine(size, cornerRadius.toPx(), 1.dp.toPx())
        onDrawBehind {
            drawRect(body)
            line.draw(this, edge)
        }
    }

/** The drop of light that marks what is chosen. One per group; it slides, it is never repeated. */
fun Modifier.glassLens(colors: LivingGlassColors, cornerRadius: Dp): Modifier =
    lightBelow(colors.lum, cornerRadius, 0.34f).clip(RoundedCornerShape(cornerRadius)).drawWithCache {
        val body = Brush.verticalGradient(listOf(colors.lum.copy(alpha = 0.30f), colors.lum.copy(alpha = 0.14f)))
        val edge = topLight(lerp(colors.lum, colors.spec, 0.60f).copy(alpha = 0.72f), colors.lum.copy(alpha = 0.46f))
        val line = EdgeLine(size, cornerRadius.toPx(), 1.dp.toPx())
        onDrawBehind {
            drawRect(body)
            line.draw(this, edge)
        }
    }

/**
 * The lens under one line of a list: there while the line is touched. [light] is 0..1 and read while
 * drawing; above 1 it flares, for the moment in which the choice is made.
 */
internal fun Modifier.rowLens(colors: LivingGlassColors, cornerRadius: Dp, isDanger: Boolean = false, light: () -> Float): Modifier = drawWithCache {
    val hue = if (isDanger) colors.danger else colors.lum
    val body = Brush.verticalGradient(listOf(hue.copy(alpha = if (isDanger) 0.22f else 0.30f), hue.copy(alpha = if (isDanger) 0.18f else 0.14f)))
    val edge = topLight(lerp(hue, colors.spec, if (isDanger) 0.2f else 0.6f).copy(alpha = 0.66f), hue.copy(alpha = 0.42f))
    val line = EdgeLine(size, cornerRadius.toPx(), 1.dp.toPx())
    val round = CornerRadius(insetRadius(cornerRadius.toPx(), size, 0f))
    onDrawBehind {
        val shown = light()
        if (shown <= 0.01f) return@onDrawBehind
        val alpha = shown.coerceAtMost(1f)
        drawRoundRect(body, cornerRadius = round, alpha = alpha)
        if (shown > 1f) drawRoundRect(hue, cornerRadius = round, alpha = (shown - 1f) * 0.22f)
        line.draw(this, edge, alpha)
    }
}

/** The one solid action on a screen: a key full of the light of the place. */
fun Modifier.glassSolidAction(colors: LivingGlassColors, cornerRadius: Dp): Modifier =
    lightBelow(colors.lum, cornerRadius, 0.42f).clip(RoundedCornerShape(cornerRadius)).drawWithCache {
        val body = Brush.verticalGradient(listOf(lerp(colors.spec, colors.lum, 0.62f), lerp(colors.depth, colors.lum, 0.90f)))
        val edge = topLight(colors.spec.copy(alpha = 0.85f), colors.spec.copy(alpha = 0.18f))
        val line = EdgeLine(size, cornerRadius.toPx(), 1.dp.toPx())
        onDrawBehind {
            drawRect(body)
            line.draw(this, edge)
        }
    }

/** What a pane is filled with. A sheet lets less through than a pane, since one reads on it. */
internal fun surfaceFill(
    colors: LivingGlassColors,
    mode: SurfaceMode,
    isFloating: Boolean,
    clearAlpha: Float = if (isFloating) 0.58f else 0.46f,
): Color = when (mode) {
    SurfaceMode.CLEAR -> colors.plane.copy(alpha = clearAlpha)
    SurfaceMode.FROSTED -> colors.plane.copy(alpha = if (isFloating) 0.76f else 0.68f)
    SurfaceMode.SOLID -> colors.opaqueSheetColor().copy(alpha = 0.98f)
}

/** [fill], with light falling across it from the side of the sun. */
internal fun Modifier.glassFill(colors: LivingGlassColors, fill: Color, rimAngleDeg: Float): Modifier = drawWithCache {
    val sheen = directionalBrush(
        size, rimAngleDeg,
        0.00f to colors.lum.copy(alpha = 0.11f),
        0.46f to colors.lum.copy(alpha = 0f),
        1.00f to colors.lum.copy(alpha = 0f),
    )
    onDrawBehind {
        drawRect(fill)
        drawRect(sheen)
    }
}

internal fun rimBrush(colors: LivingGlassColors, rimAngleDeg: Float, size: Size): Brush = directionalBrush(
    size,
    rimAngleDeg,
    0.00f to lerp(colors.lum, colors.spec, 0.62f),
    0.22f to colors.spec.copy(alpha = 0.26f),
    0.55f to colors.spec.copy(alpha = 0.09f),
    1.00f to colors.lum.copy(alpha = 0.24f),
)

/** A linear gradient laid out as CSS does it: the ends touch the corners whatever the angle. */
internal fun directionalBrush(size: Size, angleDeg: Float, vararg stops: Pair<Float, Color>): Brush {
    val radians = Math.toRadians(angleDeg.toDouble())
    val dx = sin(radians).toFloat()
    val dy = -(cos(radians).toFloat())
    val half = (abs(size.width * dx) + abs(size.height * dy)) / 2f
    val middle = Offset(size.width / 2f, size.height / 2f)
    val reach = Offset(dx * half, dy * half)
    return Brush.linearGradient(*stops, start = middle - reach, end = middle + reach)
}

/** Keeps a stroke drawn inside an edge concentric with that edge, pills included. */
internal fun insetRadius(radiusPx: Float, size: Size, insetPx: Float): Float =
    (min(radiusPx, min(size.width, size.height) / 2f) - insetPx).coerceAtLeast(0f)

/** Light that catches the upper edge and runs out within a few dp. */
private fun topLight(top: Color, rest: Color): Brush = Brush.verticalGradient(0f to top, 0.18f to rest, 1f to rest)

/** The light a bright piece of glass throws under itself. */
private fun Modifier.lightBelow(colour: Color, cornerRadius: Dp, strength: Float): Modifier = drawWithCache {
    val spread = 12.dp.toPx()
    val glow = Brush.radialGradient(
        0f to colour.copy(alpha = strength), 0.62f to colour.copy(alpha = strength * 0.5f), 1f to colour.copy(alpha = 0f),
        center = Offset.Zero, radius = 1f,
    )
    val round = minOf(cornerRadius.toPx(), size.height / 2f)
    onDrawBehind {
        withTransform({
            translate(size.width / 2f, size.height / 2f + round * 0.28f)
            scale(size.width / 2f + spread, size.height / 2f + spread, Offset.Zero)
        }) { drawCircle(glow, 1f, Offset.Zero) }
    }
}

/** A line just inside a rounded edge, measured once per size. */
internal class EdgeLine(bounds: Size, radiusPx: Float, widthPx: Float) {
    private val topLeft = Offset(widthPx / 2f, widthPx / 2f)
    private val size = Size((bounds.width - widthPx).coerceAtLeast(0f), (bounds.height - widthPx).coerceAtLeast(0f))
    private val corner = CornerRadius(insetRadius(radiusPx, bounds, widthPx / 2f))
    private val stroke = Stroke(widthPx)

    fun draw(scope: DrawScope, brush: Brush, alpha: Float = 1f) = scope.drawRoundRect(brush, topLeft, size, corner, alpha, stroke)

    fun draw(scope: DrawScope, colour: Color) = scope.drawRoundRect(colour, topLeft, size, corner, stroke)
}
