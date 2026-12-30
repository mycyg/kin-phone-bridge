package dev.kinbridge.ui.art

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import dev.kinbridge.ui.theme.LivingGlassColors

/** The colours of a day, two rows of pixels stretched over the tube: soft in both directions. */
private class SkyBrush(sky: DaySky, left: Float, width: Float, height: Float) : ShaderBrush() {
    private val shader: Shader

    init {
        val columns = sky.top.size
        val picture = Bitmap.createBitmap(sky.top + sky.low, columns, 2, Bitmap.Config.ARGB_8888)
        shader = ImageShader(picture.asImageBitmap())
        val place = Matrix()
        // From the middle of the first column to the middle of the last; above and below a little of plain colour.
        place.setTranslate(-0.5f, -0.3f)
        place.postScale(width / (columns - 1), height / 1.4f)
        place.postTranslate(left, 0f)
        shader.setLocalMatrix(place)
    }

    override fun createShader(size: Size): Shader = shader
}

/** Everything of one day that does not move: sky, the ends of the glass, stars. In dp. */
internal class TubeSky(day: TubeDay, private val plan: TubePlan) {
    private val sky = SkyBrush(day.sky, plan.pad, plan.width - 2f * plan.pad, plan.height)
    private val first = MovableLight.straight(0.14f to Color(day.sky.top.first()), 0.86f to Color(day.sky.low.first()))
        .along(0f, 0f, 0f, plan.height)
    private val last = MovableLight.straight(0.14f to Color(day.sky.top.last()), 0.86f to Color(day.sky.low.last()))
        .along(0f, 0f, 0f, plan.height)
    private val stars = starsOf(day.sky, plan)

    fun paint(scope: DrawScope, strength: Float) = with(scope) {
        val end = Size(plan.pad + 0.5f, plan.height)
        drawRect(first, Offset.Zero, end, strength)
        drawRect(last, Offset(plan.width - plan.pad - 0.5f, 0f), end, strength)
        drawRect(sky, Offset(plan.pad, 0f), Size(plan.width - 2f * plan.pad, plan.height), strength)
        for (i in stars.indices step 4) {
            drawCircle(Color.White, stars[i + 2], Offset(stars[i], stars[i + 1]), stars[i + 3] * strength)
        }
    }
}

/** x, y, radius and brightness of every star, always the same ones. */
internal fun starsOf(sky: DaySky, plan: TubePlan): FloatArray {
    val width = plan.width - 2f * plan.pad
    var seed = 7L
    fun next(): Float {
        seed = seed * 16807L % 2147483647L
        return seed / 2147483647f
    }
    val found = ArrayList<Float>()
    repeat((width / 5f).toInt()) {
        val x = next()
        val y = next() * 0.8f
        val light = sky.starlightAt(x) * (0.25f + 0.6f * next())
        if (light > 0.1f) {
            found += plan.pad + x * width
            found += y * plan.height
            found += 0.4f + 0.5f * next()
            found += light
        }
    }
    return found.toFloatArray()
}

/** The ways of sun and moon, the ground they rise from, and the wall of the tube with the light in it. */
internal class TubeGlass(private val colors: LivingGlassColors, private val plan: TubePlan) {
    private val sun = Path()
    private val moon = Path()
    private val sunLine = Stroke(1.25f)
    private val sunShade = Stroke(3f)
    private val dots = Stroke(1f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.5f, 5f)))
    private val dotShade = Stroke(2.2f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.5f, 5f)))

    private val shine = MovableLight.straight(
        0.040f to colors.spec.copy(alpha = 0f), 0.075f to colors.spec.copy(alpha = 0.26f),
        0.150f to colors.spec.copy(alpha = 0.06f), 0.300f to colors.spec.copy(alpha = 0f),
    ).along(0f, 0f, 0f, plan.height)
    private val base = MovableLight.straight(0f to colors.void.copy(alpha = 0.26f), 0.26f to colors.void.copy(alpha = 0f))
        .along(0f, plan.height, 0f, 0f)
    private val lip = MovableLight.straight(0f to colors.lum.copy(alpha = 0.46f), 0.22f to colors.lum.copy(alpha = 0f))
        .along(0f, plan.height, 0f, 0f)
    private val lipLine = Stroke(3f)
    /** The dark that gathers along the wall: many wide faint lines, so that none of them can be seen. */
    private val hollow = Array(9) { Stroke(3f + it * 3.2f) }
    private val ring = Stroke(2f)

    fun lay(from: TubeDay?, to: TubeDay, share: Float) {
        trace(sun, from?.sunHeights, to.sunHeights, share)
        trace(moon, from?.moonHeights, to.moonHeights, share)
    }

    private fun trace(path: Path, from: FloatArray?, to: FloatArray, share: Float) {
        path.rewind()
        for (i in to.indices) {
            val degrees = if (from == null) to[i] else from[i] + (to[i] - from[i]) * share
            val x = plan.x(i * 1440f / (to.size - 1))
            if (i == 0) path.moveTo(x, plan.y(degrees)) else path.lineTo(x, plan.y(degrees))
        }
    }

    fun paint(scope: DrawScope) = with(scope) {
        drawLine(colors.spec.copy(alpha = 0.34f), Offset(0f, plan.ground), Offset(plan.width, plan.ground), 1f)
        clipRect(0f, 0f, plan.width, plan.ground) {
            drawPath(moon, colors.void.copy(alpha = 0.16f), style = dotShade)
            drawPath(moon, colors.spec.copy(alpha = 0.52f), style = dots)
            drawPath(sun, colors.void.copy(alpha = 0.20f), style = sunShade)
            drawPath(sun, colors.spec.copy(alpha = 0.82f), style = sunLine)
        }
        val tube = Size(plan.width, plan.height)
        val round = CornerRadius(plan.height / 2f)
        drawRect(shine, size = tube)
        drawRect(base, size = tube)
        for (stroke in hollow) drawRoundRect(colors.void.copy(alpha = 0.034f), Offset.Zero, tube, round, stroke)
        drawRoundRect(lip, Offset.Zero, tube, round, style = lipLine)
        drawRoundRect(colors.void.copy(alpha = 0.22f), Offset.Zero, tube, round, ring)
    }
}

/** The line of the hour one looks at, with the sun on it at its height. It reaches out of the tube a little. */
internal class TubeEyePainter(private val colors: LivingGlassColors, private val plan: TubePlan) {
    private val bar = MovableLight.straight(0f to colors.spec, 0.6f to colors.spec, 1f to colors.spec.copy(alpha = 0.3f))
        .along(0f, -7f, 0f, plan.height + 5f)
    private val glow = Glow(colors.lum)

    fun paint(scope: DrawScope, x: Float, degrees: Float, strength: Float) = with(scope) {
        val top = -7f
        val length = plan.height + 12f
        drawCircle(glow.brush.around(x, top + length / 2f, 9f, length * 0.62f), length, Offset(x, top + length / 2f), 0.20f * strength)
        val round = CornerRadius(1f)
        drawRoundRect(colors.void.copy(alpha = 0.30f), Offset(x - 1.25f, top), Size(2.5f, length), round, alpha = strength)
        drawRoundRect(bar, Offset(x - 0.75f, top), Size(1.5f, length), round, strength)
        if (degrees > 0f) {
            val y = plan.y(degrees)
            drawGlow(glow, x, y, 17f, 0.75f * strength)
            drawCircle(colors.spec, 4f, Offset(x, y), strength)
        }
    }
}

/** A small lens of water: it gathers the light below and carries the sun above. All three kinds are 21 wide. */
internal class DewPainter(private val colors: LivingGlassColors) {
    private val middle = Offset(Radius, Radius)
    private val glint = colors.spec.copy(alpha = 0.88f)

    private val water = arrayOf(
        MovableLight.round(
            0f to colors.void.copy(alpha = 0.46f), 0.72f to colors.lum.copy(alpha = 0.40f), 1f to colors.spec.copy(alpha = 0.60f),
        ).around(Radius, Side * 0.34f, Side * 0.828f),
        fading(mix(colors.lum, colors.spec, 0.92f)).around(Side * 0.56f, Side * 0.88f, Side * 0.62f, Side * 0.46f),
        fading(glint).around(Side * 0.36f, Side * 0.25f, Side * 0.34f, Side * 0.24f),
    )
    private val air = arrayOf(
        fading(colors.spec.copy(alpha = 0.60f)).around(Side * 0.58f, Side * 0.92f, Side * 0.60f, Side * 0.30f),
        fading(glint).around(Side * 0.34f, Side * 0.24f, Side * 0.34f, Side * 0.24f),
    )
    private val full = MovableLight.round(0f to colors.spec, 0.64f to mix(colors.spec, colors.lum, 0.80f))
        .around(Side * 0.38f, Side * 0.28f, Side * 0.953f)
    val tail: MovableLight = MovableLight.straight(0f to colors.spec.copy(alpha = 0.20f), 1f to colors.spec)
    private val shade = Glow(colors.void)
    private val glow = Glow(colors.lum)
    private val thin = Stroke(1f)
    private val rim = Stroke(1.5f)
    private val seam = Stroke(0.5f)

    /** Yours: water with weight. */
    fun water(scope: DrawScope, lit: Float) = with(scope) {
        shadows(5f, 0.62f, lit)
        drawGlow(glow, Radius, Radius + 7f, 13f, 0.40f)
        for (light in water) drawCircle(light, Radius, middle)
        edge(thin, 0.76f + 0.24f * lit)
    }

    /** Hers: a bubble, nothing in it but air. */
    fun air(scope: DrawScope, lit: Float) = with(scope) {
        shadows(3f, 0.50f, lit)
        drawCircle(colors.spec.copy(alpha = 0.09f), Radius, middle)
        for (light in air) drawCircle(light, Radius, middle)
        edge(rim, 0.90f)
    }

    /** Done: it is full of light now. */
    fun full(scope: DrawScope, lit: Float) = with(scope) {
        shadows(4f, 0.45f, lit)
        drawCircle(full, Radius, middle)
    }

    private fun DrawScope.shadows(below: Float, strength: Float, lit: Float) {
        drawGlow(shade, Radius, Radius + below, 13f, strength)
        drawGlow(glow, Radius, Radius, 27f, 0.70f * lit)
    }

    private fun DrawScope.edge(stroke: Stroke, strength: Float) {
        drawCircle(colors.void.copy(alpha = 0.42f), Radius + 0.25f, middle, style = seam)
        drawCircle(colors.spec.copy(alpha = strength), Radius - stroke.width / 2f, middle, style = stroke)
    }

    private fun fading(colour: Color) = MovableLight.round(0f to colour, 1f to colour.copy(alpha = 0f))

    companion object {
        const val Side = 21f
        const val Radius = Side / 2f
    }
}
