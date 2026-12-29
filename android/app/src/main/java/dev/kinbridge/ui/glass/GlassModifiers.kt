package dev.kinbridge.ui.glass

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.SurfaceMode
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The rim angle when the light stands straight above: brightest along the top. */
const val DefaultRimAngleDeg: Float = 180f

/**
 * The angle of the light along a glass rim, for a sun at [sunX], [sunY] on the picture (0..1, y
 * down). Same convention as a CSS linear gradient: 180 runs from top to bottom, and the bright end
 * is always on the side of the sun.
 */
fun computeRimAngleDeg(sunX: Float, sunY: Float): Float =
    (Math.toDegrees(atan2((sunX - 0.5f).toDouble(), (0.62f - sunY).toDouble())) + 180.0).toFloat()

/** A hairline of light around the glass, brightest where the sun is. */
fun Modifier.livingGlassRim(
    colors: LivingGlassColors,
    rimAngleDeg: Float,
    cornerRadius: Dp,
    strokeWidth: Dp = 1.dp,
): Modifier = drawWithCache {
    val width = strokeWidth.toPx()
    val brush = rimBrush(colors, rimAngleDeg, size)
    val stroke = Stroke(width)
    val inset = Offset(width / 2f, width / 2f)
    val inner = Size((size.width - width).coerceAtLeast(0f), (size.height - width).coerceAtLeast(0f))
    val corner = CornerRadius(insetRadius(cornerRadius.toPx(), size, width / 2f))
    onDrawWithContent {
        drawContent()
        drawRoundRect(brush = brush, topLeft = inset, size = inner, cornerRadius = corner, style = stroke)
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
    .glassFill(colors, surfaceFill(colors, surfaceMode, isFloating), surfaceMode, rimAngleDeg)
    .livingGlassRim(colors, rimAngleDeg, cornerRadius)

/** A hollow in the glass: tracks, inputs. Darker under its upper lip. */
fun Modifier.glassWell(colors: LivingGlassColors, cornerRadius: Dp): Modifier =
    clip(RoundedCornerShape(cornerRadius)).drawWithCache {
        val shade = Brush.verticalGradient(
            0.00f to colors.void.copy(alpha = 0.66f),
            0.30f to colors.void.copy(alpha = 0.44f),
            1.00f to colors.void.copy(alpha = 0.34f),
        )
        val hairline = HairlinePaint(size, cornerRadius.toPx(), 1.dp.toPx())
        val line = colors.spec.copy(alpha = 0.09f)
        onDrawBehind {
            drawRect(shade)
            drawRoundRect(line, hairline.topLeft, hairline.size, hairline.corner, hairline.stroke)
        }
    }

/** A key that stands a little above the glass. */
fun Modifier.glassKey(colors: LivingGlassColors, cornerRadius: Dp): Modifier =
    clip(RoundedCornerShape(cornerRadius)).drawWithCache {
        val body = lerp(colors.lifted, colors.depth, 0.18f).copy(alpha = 0.72f)
        val sheen = Brush.verticalGradient(
            0.00f to colors.spec.copy(alpha = 0.11f),
            0.42f to colors.spec.copy(alpha = 0.02f),
            1.00f to colors.spec.copy(alpha = 0f),
        )
        val hairline = HairlinePaint(size, cornerRadius.toPx(), 1.dp.toPx())
        val line = Brush.verticalGradient(
            0.00f to colors.spec.copy(alpha = 0.30f),
            0.55f to colors.spec.copy(alpha = 0.08f),
            1.00f to colors.lum.copy(alpha = 0.16f),
        )
        onDrawBehind {
            drawRect(body)
            drawRect(sheen)
            drawRoundRect(line, hairline.topLeft, hairline.size, hairline.corner, style = hairline.stroke)
        }
    }

/** The drop of light that marks what is chosen. One per group; it slides, it is never repeated. */
fun Modifier.glassLens(colors: LivingGlassColors, cornerRadius: Dp): Modifier =
    clip(RoundedCornerShape(cornerRadius)).drawWithCache {
        val body = Brush.verticalGradient(
            0.00f to lerp(colors.lum, colors.spec, 0.40f).copy(alpha = 0.24f),
            0.55f to colors.lum.copy(alpha = 0.13f),
            1.00f to colors.lum.copy(alpha = 0.22f),
        )
        val hairline = HairlinePaint(size, cornerRadius.toPx(), 1.dp.toPx())
        val line = Brush.verticalGradient(
            0.00f to colors.spec.copy(alpha = 0.52f),
            0.45f to colors.spec.copy(alpha = 0.12f),
            1.00f to colors.lum.copy(alpha = 0.40f),
        )
        onDrawBehind {
            drawRect(body)
            drawRoundRect(line, hairline.topLeft, hairline.size, hairline.corner, style = hairline.stroke)
        }
    }

/** The one solid action on a screen: a key with the light of the place in it. */
fun Modifier.glassSolidAction(colors: LivingGlassColors, cornerRadius: Dp): Modifier =
    clip(RoundedCornerShape(cornerRadius)).drawWithCache {
        val body = Brush.verticalGradient(
            0f to lerp(colors.spec, colors.lum, 0.62f),
            1f to lerp(colors.depth, colors.lum, 0.90f),
        )
        val hairline = HairlinePaint(size, cornerRadius.toPx(), 1.dp.toPx())
        val line = Brush.verticalGradient(
            0.00f to colors.spec.copy(alpha = 0.85f),
            0.50f to colors.spec.copy(alpha = 0.10f),
            1.00f to colors.spec.copy(alpha = 0.24f),
        )
        onDrawBehind {
            drawRect(body)
            drawRoundRect(line, hairline.topLeft, hairline.size, hairline.corner, style = hairline.stroke)
        }
    }

// ---- Shared with the other glass pieces --------------------------------------------------------------

/** What a pane is filled with. A sheet lets less through than a pane, since one reads on it. */
internal fun surfaceFill(
    colors: LivingGlassColors,
    mode: SurfaceMode,
    isFloating: Boolean,
    clearAlpha: Float = if (isFloating) 0.60f else 0.46f,
): Color = when (mode) {
    SurfaceMode.CLEAR -> colors.plane.copy(alpha = clearAlpha)
    SurfaceMode.FROSTED -> colors.plane.copy(alpha = if (isFloating) 0.76f else 0.68f)
    SurfaceMode.SOLID -> colors.opaqueSheetColor().copy(alpha = 0.98f)
}

/** [fill], with light falling across it from the side of the sun. */
internal fun Modifier.glassFill(
    colors: LivingGlassColors,
    fill: Color,
    mode: SurfaceMode,
    rimAngleDeg: Float,
): Modifier = drawWithCache {
    val strength = when (mode) {
        SurfaceMode.CLEAR -> 0.07f
        SurfaceMode.FROSTED -> 0.045f
        SurfaceMode.SOLID -> 0.025f
    }
    val sheen = directionalBrush(
        size,
        rimAngleDeg,
        0.00f to colors.spec.copy(alpha = strength),
        0.34f to colors.spec.copy(alpha = 0f),
        1.00f to colors.spec.copy(alpha = 0f),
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

/** The measurements of a line just inside a rounded edge, worked out once per size. */
private class HairlinePaint(bounds: Size, radiusPx: Float, widthPx: Float) {
    val topLeft = Offset(widthPx / 2f, widthPx / 2f)
    val size = Size((bounds.width - widthPx).coerceAtLeast(0f), (bounds.height - widthPx).coerceAtLeast(0f))
    val corner = CornerRadius(insetRadius(radiusPx, bounds, widthPx / 2f))
    val stroke = Stroke(widthPx)
}
