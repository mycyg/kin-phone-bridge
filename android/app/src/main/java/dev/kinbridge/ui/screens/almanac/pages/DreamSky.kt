package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import dev.kinbridge.ui.art.litMoon
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/** The frame of the picture in its own measure: how [high] it is, and where the ground lies. The moon stands at the upper right. */
private class Frame(val wide: Float, val high: Float, val foot: Float) {
    val moonX = wide - 62f
}

private const val MoonY = 60f
private const val MoonR = 23f

/**
 * A dream on the sky of its own night, drawn with light only.
 *
 * @param isCover at the head of the open page: there no words stand on its ground.
 */
@Composable
internal fun DreamSky(id: String, text: String, night: Night, modifier: Modifier = Modifier, isCover: Boolean = false) {
    val colors = LivingGlassTheme.colors
    Spacer(modifier.drawWithCache { dream(colors, night, id, text, isCover) })
}

private class Star(val at: Offset, val radius: Float, val alpha: Float)

private fun CacheDrawScope.dream(colors: LivingGlassColors, night: Night, id: String, text: String, isCover: Boolean): DrawResult {
    val high = if (isCover) 236f else 342f
    val scale = size.height / high
    val frame = Frame(size.width / scale, high, if (isCover) 184f else 236f)
    val sky = Brush.verticalGradient(
        0f to mix(colors.depth, night.top, 0.72f), 0.78f to mix(colors.depth, night.low, 0.70f), 1f to mix(colors.depth, night.low, 0.52f),
    )
    val haze = Brush.radialGradient(
        listOf(colors.spec.copy(alpha = 0.20f), colors.spec.copy(alpha = 0f)), Offset(size.width * 0.80f, size.height * 0.18f), size.width * 0.6f,
    )
    val ground = Brush.verticalGradient(0.46f to night.top.copy(alpha = 0f), 0.90f to night.top.copy(alpha = 0.80f), 1f to night.top.copy(alpha = 0.80f))
    val light = mix(colors.lum, colors.spec, 0.74f)
    val dice = Dice(id)
    val stars = List(44) { Star(Offset(dice.roll() * frame.wide, dice.roll() * frame.high * 0.62f), 0.5f + dice.roll() * 0.9f, 0.25f + dice.roll() * 0.7f) }
    val picture = when {
        stairsIn.containsMatchIn(text) -> stairs(frame)
        booksIn.containsMatchIn(text) -> books(frame)
        else -> constellation(id, frame)
    }
    val moon = litMoon(night.shownMoon)
    val glow = Brush.radialGradient(listOf(colors.spec.copy(alpha = 0.34f), colors.spec.copy(alpha = 0f)), Offset(frame.moonX, MoonY), MoonR * 2.6f)
    return onDrawBehind {
        drawRect(sky)
        drawRect(haze)
        scale(scale, Offset.Zero) {
            stars.forEach { drawCircle(light, it.radius, it.at, it.alpha) }
            picture.draw(this, light)
            drawCircle(glow, MoonR * 2.6f, Offset(frame.moonX, MoonY))
            withTransform({
                translate(frame.moonX - MoonR, MoonY - MoonR)
                scale(MoonR / 6f, MoonR / 6f, Offset.Zero)
            }) {
                drawCircle(colors.spec.copy(alpha = 0.22f), 5f, Offset(6f, 6f))
                drawPath(moon, colors.spec)
            }
        }
        if (!isCover) drawRect(ground)
    }
}

/** What a dream was about, as lines and points of light. */
private class Lines(val strokes: List<Pair<Path, Stroke>>, val points: List<Star>, val alpha: Float, val halo: Boolean = false) {
    fun draw(scope: DrawScope, light: Color) = with(scope) {
        strokes.forEach { (path, stroke) -> drawPath(path, light, alpha, stroke) }
        points.forEach {
            if (halo) drawCircle(light, it.radius * 3.4f, it.at, 0.12f)
            drawCircle(light, it.radius, it.at, it.alpha)
        }
    }
}

private val stairsIn = Regex("楼梯|台阶|阶梯|琴|音阶")
private val booksIn = Regex("图书馆|书架|书店|一本书|书房")
private fun lerp(from: Float, to: Float, share: Float) = from + (to - from) * share

/** Each step is a key of its own, and none is quite in tune; the last one leads to the moon. */
private fun stairs(frame: Frame): Lines {
    val off = floatArrayOf(0f, 2f, -3f, 1f, -2f, 3f, 0f, -3f, 2f, 1f, -2f, 0f)
    val steps = min(12, (frame.wide / 43f).roundToInt())
    val at = List(steps) { i ->
        val share = i / (steps - 1f)
        Offset(lerp(28f, frame.moonX - 18f, share), lerp(frame.foot, MoonY + MoonR + 9f, share) + if (i < steps - 1) off[i] else 0f)
    }
    val treads = Path().apply { at.forEach { moveTo(it.x, it.y); relativeLineTo(36f, 0f) } }
    val notes = at.dropLast(1).filterIndexed { i, _ -> i % 2 == (steps - 1) % 2 }
    val stems = Path().apply { notes.forEach { moveTo(it.x + 17f, it.y - 7f); relativeLineTo(0f, -19f) } }
    return Lines(
        listOf(treads to Stroke(1.6f, cap = StrokeCap.Round), stems to Stroke(1.4f)), notes.map { Star(Offset(it.x + 13f, it.y - 7f), 4f, 0.8f) }, 0.85f,
    )
}

/** Width, height and lean of each spine. */
private val spines = arrayOf(
    intArrayOf(22, 118, 0), intArrayOf(30, 142, 0), intArrayOf(18, 104, 0), intArrayOf(26, 130, -7), intArrayOf(34, 150, 0), intArrayOf(20, 112, 0),
    intArrayOf(26, 138, 9), intArrayOf(30, 124, 0), intArrayOf(20, 146, 0), intArrayOf(28, 116, 0), intArrayOf(24, 136, -6), intArrayOf(32, 148, 0),
)

/** Spines on a shelf, with their eyes closed. */
private fun books(frame: Frame): Lines {
    val foot = frame.foot
    val scale = (foot - 34f) / 172f
    val all = Path().apply { moveTo(22f, foot); relativeLineTo(frame.wide - 44f, 0f) }
    var x = 36f
    for ((i, spine) in spines.withIndex()) {
        val (wide, high, lean) = spine
        if (x + wide > frame.wide - 34f) break
        val tall = high * scale
        if (lean < 0) x += 13f
        val book = Path().apply {
            addRoundRect(RoundRect(Rect(Offset(x, foot - tall), Size(wide.toFloat(), tall)), CornerRadius(3.5f)))
            moveTo(x + wide / 2f - 6f, foot - tall * 0.62f)
            relativeQuadraticTo(2.5f, 3f, 5f, 0f)
            relativeMoveTo(2f, 0f)
            relativeQuadraticTo(2.5f, 3f, 5f, 0f)
            if (i % 3 == 0) { moveTo(x + 5f, foot - 13f); relativeLineTo(wide - 10f, 0f) }
        }
        if (lean != 0) book.transform(Matrix().apply { translate(x + wide / 2f, foot); rotateZ(lean.toFloat()); translate(-x - wide / 2f, -foot) })
        all.addPath(book)
        x += wide + 5f + if (lean > 0) 17f else 0f
    }
    return Lines(listOf(all to Stroke(1.5f, cap = StrokeCap.Round)), emptyList(), 0.85f)
}

/** A constellation of its own: nobody else has dreamt this one. It wanders towards the moon and never reaches it. */
private fun constellation(id: String, frame: Frame): Lines {
    val dice = Dice(id)
    val count = 7 + floor(dice.roll() * 3f).toInt()
    val stars = List(count) { i ->
        val share = i / (count - 1f)
        val x = lerp(38f, frame.moonX - 74f, share) + (dice.roll() - 0.5f) * 46f
        val y = lerp(frame.foot - 26f, MoonY + 30f, share) + (dice.roll() - 0.5f) * frame.foot * 0.39f
        Star(Offset(x, y), 1.7f + dice.roll() * 1.9f, 0.95f)
    }
    val branch = stars[count / 2].at
    val tip = Star(Offset(branch.x + 46f + dice.roll() * 40f, min(frame.foot, branch.y + 52f + dice.roll() * 26f)), 2.2f, 0.95f)
    val way = Path().apply {
        stars.forEachIndexed { i, star -> if (i == 0) moveTo(star.at.x, star.at.y) else lineTo(star.at.x, star.at.y) }
        moveTo(branch.x, branch.y)
        lineTo(tip.at.x, tip.at.y)
    }
    return Lines(listOf(way to Stroke(1f)), stars + tip, 0.42f, halo = true)
}
