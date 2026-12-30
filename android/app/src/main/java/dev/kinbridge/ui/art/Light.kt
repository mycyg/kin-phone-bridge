package dev.kinbridge.ui.art

import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Mixes in plain sRGB, as the canvas of the prototype does. Compose's own lerp goes through Oklab and
 * lands on greener tones between warm and cool.
 */
internal fun mix(from: Color, to: Color, share: Float): Color = Color(
    red = from.red + (to.red - from.red) * share,
    green = from.green + (to.green - from.green) * share,
    blue = from.blue + (to.blue - from.blue) * share,
    alpha = from.alpha + (to.alpha - from.alpha) * share,
)

/** Ease in, ease out, for a share between 0 and 1. */
internal fun smooth(share: Float): Float {
    val t = share.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** [value] on its way from [low] to [high], eased, as in a shader. */
internal fun smoothBetween(low: Float, high: Float, value: Float): Float = smooth((value - low) / (high - low))

/** Paints in dp, so that the measures of the prototype stand in the code as they are. */
internal inline fun DrawScope.inDp(paint: DrawScope.(width: Float, height: Float) -> Unit) {
    val factor = density
    withTransform({ scale(factor, factor, Offset.Zero) }) { paint(size.width / factor, size.height / factor) }
}

/** A gradient made once for a length, or a radius, of one and then only moved: a frame makes nothing new. */
internal class MovableLight private constructor(private val made: Shader) : ShaderBrush() {
    private val place = Matrix()

    override fun createShader(size: Size): Shader = made

    fun along(fromX: Float, fromY: Float, toX: Float, toY: Float): MovableLight {
        val length = hypot(toX - fromX, toY - fromY).coerceAtLeast(0.001f)
        place.setScale(length, length)
        place.postRotate(Math.toDegrees(atan2(toY - fromY, toX - fromX).toDouble()).toFloat())
        place.postTranslate(fromX, fromY)
        made.setLocalMatrix(place)
        return this
    }

    fun around(x: Float, y: Float, radiusX: Float, radiusY: Float = radiusX): MovableLight {
        place.setScale(radiusX.coerceAtLeast(0.001f), radiusY.coerceAtLeast(0.001f))
        place.postTranslate(x, y)
        made.setLocalMatrix(place)
        return this
    }

    companion object {
        fun straight(vararg stops: Pair<Float, Color>, tileMode: TileMode = TileMode.Clamp): MovableLight = MovableLight(
            LinearGradientShader(Offset.Zero, Offset(1f, 0f), stops.map { it.second }, stops.map { it.first }, tileMode),
        )

        fun round(vararg stops: Pair<Float, Color>): MovableLight = MovableLight(
            RadialGradientShader(Offset.Zero, 1f, stops.map { it.second }, stops.map { it.first }),
        )
    }
}

/** A round light without an edge. Every lit point in these pictures is one of them. */
internal class Glow(colour: Color) {
    val brush: MovableLight = MovableLight.round(
        0.00f to colour,
        0.45f to colour.copy(alpha = colour.alpha * 0.4f),
        1.00f to colour.copy(alpha = 0f),
    )
}

internal fun DrawScope.drawGlow(
    glow: Glow,
    x: Float,
    y: Float,
    radius: Float,
    strength: Float = 1f,
    blendMode: BlendMode = BlendMode.SrcOver,
) {
    if (strength <= 0.003f || radius <= 0f) return
    drawCircle(glow.brush.around(x, y, radius), radius, Offset(x, y), strength.coerceAtMost(1f), blendMode = blendMode)
}

/** Many separate lines drawn in one call. */
internal class LineBatch(most: Int, round: Boolean = true) {
    private val points = FloatArray(most * 4)
    private var used = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT
    }

    val isEmpty: Boolean get() = used == 0

    fun clear() {
        used = 0
    }

    fun add(fromX: Float, fromY: Float, toX: Float, toY: Float) {
        if (used + 4 > points.size) return
        points[used++] = fromX
        points[used++] = fromY
        points[used++] = toX
        points[used++] = toY
    }

    fun draw(scope: DrawScope, colour: Color, width: Float) {
        if (used == 0 || colour.alpha <= 0.003f) return
        paint.color = colour.toArgb()
        paint.strokeWidth = width
        scope.drawContext.canvas.nativeCanvas.drawLines(points, 0, used, paint)
    }
}
