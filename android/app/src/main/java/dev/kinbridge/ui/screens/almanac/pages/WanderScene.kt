package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.max

/**
 * A place she wandered to, at nine in the evening of that day. Which of the four it is hangs on the
 * page, so that it is the same each time. [isCover]: at the head of the open page, where words do not
 * stand on it.
 */
@Composable
internal fun WanderScene(id: String, night: Night, modifier: Modifier = Modifier, isCover: Boolean = false) {
    val colors = LivingGlassTheme.colors
    Spacer(modifier.drawWithCache { scene(Scenery(colors, night), id, isCover) })
}

/** The colours of the evening there. */
private class Scenery(colors: LivingGlassColors, night: Night) {
    val top = mix(colors.depth, night.top, 0.66f)
    val low = mix(colors.depth, night.low, 0.62f)
    val land = mix(colors.plane, mix(colors.depth, night.low, 0.50f), 0.60f)
    val spec = colors.spec
    val lum = colors.lum
}

private fun CacheDrawScope.scene(s: Scenery, id: String, isCover: Boolean): DrawResult {
    val sky = Brush.verticalGradient(0f to s.top, 0.62f to s.low, 1f to s.low)
    val ground = Brush.verticalGradient(0.42f to s.land.copy(alpha = 0f), 0.76f to s.land.copy(alpha = 0.92f), 1f to s.land.copy(alpha = 0.92f))
    val drawing = when ((Dice.seedOf(id) % 4).toInt()) { 0 -> lighthouse(s); 1 -> ridge(s); 2 -> harbour(s); else -> road(s) }
    // As a picture is cut to its frame: it fills it, and its middle stays in the middle.
    val (from, whole) = if (isCover) Offset(-150f, 14f) to Size(620f, 230f) else Offset.Zero to Size(320f, 340f)
    val scale = max(size.width / whole.width, size.height / whole.height)
    val shift = Offset((size.width - whole.width * scale) / 2f - from.x * scale, (size.height - whole.height * scale) / 2f - from.y * scale)
    return onDrawBehind {
        drawRect(sky)
        withTransform({
            translate(shift.x, shift.y)
            scale(scale, scale, Offset.Zero)
        }) { drawing() }
        if (!isCover) drawRect(ground)
    }
}

private fun path(data: String): Path = PathParser().parsePathString(data).toPath()

private fun lighthouse(s: Scenery): DrawScope.() -> Unit {
    val beam = Brush.horizontalGradient(listOf(s.spec.copy(alpha = 0.9f), s.lum.copy(alpha = 0f)), 92f, 470f)
    val cone = path("M92 91 470 -6v176z")
    val tower = path("M80 210 85 104h14l5 106zM83 104h18v-6H83zM86 98h12V84H86zM84 84h16l-8-9z")
    val shore = path("M-150 214c60-12 110-6 150-8 60-10 104 2 160-6s110-10 160 0 80 6 150 10v140h-620z")
    return {
        drawPath(cone, beam)
        drawPath(tower, s.land)
        drawPath(shore, s.land)
        drawCircle(s.spec, 4.5f, Offset(92f, 91f))
    }
}

private fun ridge(s: Scenery): DrawScope.() -> Unit {
    val far = path("M-150 190 -60 120 10 168 96 88 176 170 236 128 330 196 470 140v220h-620z")
    val near = path("M-150 232c70-44 118-52 168-26 54 28 96-40 154-36 66 4 92 48 158 34 50-10 90-28 140-20v160h-620z")
    val way = path("M66 214c26-10 36 12 62 6s24-26 52-28 34 14 58 10")
    val dots = Stroke(1.6f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, 7f)))
    return {
        moon(s.spec, Offset(238f, 74f), 21f)
        drawPath(far, s.land, 0.5f)
        drawPath(near, s.land)
        drawPath(way, s.lum, 0.9f, dots)
        drawRoundRect(s.spec, Offset(236f, 190f), Size(7f, 8f), CornerRadius(1.5f))
    }
}

private fun harbour(s: Scenery): DrawScope.() -> Unit {
    val water = path("M-150 178h620v170h-620z")
    val shine = path("M80 190h34M70 200h22M100 200h24M84 210h30M92 220h16")
    val boat = path("M184 178h62l-10 17h-42zM213 176V122l30 48zM209 172v-42l-20 42z")
    return {
        drawPath(water, s.land, 0.62f)
        moon(s.spec, Offset(96f, 92f), 24f)
        drawPath(shine, s.spec, 0.7f, Stroke(2f, cap = StrokeCap.Round))
        drawPath(boat, s.land)
        drawCircle(s.spec, 2.6f, Offset(213f, 119f))
    }
}

/** A lamp on the road: where it stands, and how high it is so far away. */
private val lamps = arrayOf(floatArrayOf(36f, 214f, 74f), floatArrayOf(104f, 196f, 52f), floatArrayOf(152f, 184f, 37f), floatArrayOf(186f, 176f, 26f), floatArrayOf(210f, 170f, 18f))

private fun road(s: Scenery): DrawScope.() -> Unit {
    val land = path("M-150 172c90-18 150-10 220-14s150 8 230-2 110-2 170 2v180h-620z")
    val way = path("M-40 344 226 166h6L150 344z")
    val posts = lamps.map { (x, foot, high) ->
        Path().apply { moveTo(x, foot); relativeLineTo(0f, -high); relativeQuadraticTo(0f, -6f, high * 0.12f, -6f) } to Stroke(max(1.4f, high / 22f))
    }
    return {
        drawPath(land, s.land)
        drawPath(way, s.lum, 0.14f)
        posts.forEachIndexed { i, (post, line) ->
            val (x, foot, high) = lamps[i]
            val lamp = Offset(x + high * 0.13f, foot - high - 5f)
            drawPath(post, s.land, style = line)
            drawCircle(s.spec, high * 0.24f, lamp, 0.16f)
            drawCircle(s.spec, max(1.5f, high / 20f), lamp)
        }
    }
}

private fun DrawScope.moon(light: Color, at: Offset, radius: Float) {
    drawCircle(light, radius * 2.2f, at, 0.12f)
    drawCircle(light, radius, at, 0.92f)
}
