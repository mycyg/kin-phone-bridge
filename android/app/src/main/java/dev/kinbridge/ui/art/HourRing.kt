package dev.kinbridge.ui.art

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.Season
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Something that belongs to an hour of the day (0..24). [label] is what it is, for those who listen. */
@Immutable
data class HourMark(val hour: Float, val id: String = "", val label: String = "")

/** The bead takes this share of the square it stands in; the ring and its marks need the rest. */
const val BeadShareInRing = 0.335f

/** The ring in shares of the bead's radius: where it runs, and the furthest anything on it reaches. */
internal const val RingAt = 1.24f

private const val DayMinutes = 1440f
private const val HalfTurn = PI.toFloat()

/** The angle of a minute of the day: midnight below, noon above, the morning on the left. */
internal fun ringAngle(minute: Float): Float = minute / DayMinutes * 2f * HalfTurn + HalfTurn / 2f

/** How brightly a tick still glows, [back] minutes after the light passed it. */
internal fun afterglow(back: Float): Float {
    val since = if (back < 0f) back + DayMinutes else back
    return if (since < 330f) 1f - since / 330f else 0f
}

/** How far a mark has opened while the place is exchanged: they close and open one after the other. */
internal fun openness(lost: Float, share: Float): Float =
    if (lost <= 0f) 1f else smooth(1.7f * (1f - lost) - 0.7f * share)

/** How far the season's mark of [minute] has gone when the light stands at [now]; more than 1 means it is no more. */
internal fun fallen(minute: Float, now: Float, takes: Float): Float = max(0f, now - minute) / takes

/**
 * The day as a ring around the bead: ninety-six ticks, and on them what the season grows. In spring
 * tufts, in summer drops, in autumn ginkgo leaves hang where the day has not been yet and go as the
 * light passes; in winter a needle of frost grows for every quarter of an hour that was lived.
 *
 * Fill the square the bead stands in; the bead itself has a radius of [BeadShareInRing] of its side.
 *
 * @param hour where the light stands, 0..24. Read while drawing, so a hand may turn it every frame.
 * @param now the hour of the clock: marks before it are filled, marks after it are open.
 */
@Composable
fun HourRing(
    hour: () -> Float,
    now: Float,
    season: Season,
    modifier: Modifier = Modifier,
    marks: List<HourMark> = emptyList(),
    strength: () -> Float = FullStrength,
) {
    val colors = LivingGlassTheme.colors
    val reduced = LocalReducedMotion.current
    var shown by remember { mutableStateOf(season) }
    val lost = remember { Animatable(0f) }
    LaunchedEffect(season) {
        if (season == shown) {
            lost.snapTo(0f)
            return@LaunchedEffect
        }
        if (!reduced) lost.animateTo(1f, tween(CloseMs, easing = LinearEasing))
        shown = season
        if (reduced) lost.snapTo(0f) else lost.animateTo(0f, tween(OpenMs, easing = LinearEasing))
    }
    // Frost does not sway.
    val time = rememberArtTime(framesPerSecond = 20, pace = if (shown == Season.WINTER) 0f else 1f)
    Spacer(
        modifier
            .keepsTime(time)
            .drawWithCache {
                val painter = RingPainter(colors, size.minDimension / density * BeadShareInRing, density)
                onDrawBehind {
                    painter.paint(
                        this, shown, (hour() * 60f).mod(DayMinutes), now * 60f, marks,
                        time.seconds, lost.value, strength(),
                    )
                }
            },
    )
}

private val FullStrength: () -> Float = { 1f }
private const val CloseMs = 380
private const val OpenMs = 820

/** Everything is measured from the middle of the bead, in dp. [bead] is its radius. */
internal class RingPainter(private val colors: LivingGlassColors, private val bead: Float, density: Float) {
    private val spec = colors.spec
    private val lum = colors.lum
    private val ring = bead * RingAt
    private val glow = Glow(lum)

    private val tufts = Array(7) { LineBatch(96 * 2) }
    private val flying = LineBatch(13)
    private val veilPath = Path()
    private val veil by lazy {
        val from = (ring + bead * 0.01f) / (ring + bead * 0.20f)
        MovableLight.round(
            0f to colors.void.copy(alpha = 0f),
            from to colors.void.copy(alpha = 0f),
            from + (1f - from) * 0.42f to colors.void.copy(alpha = 0.20f),
            1f to colors.void.copy(alpha = 0f),
        )
    }
    private var veilFrom = Float.NaN

    private val leaves by lazy { Array(48) { ginkgoLeaf(it) } }
    private val leafLight by lazy {
        MovableLight.round(
            0.00f to mix(colors.depth, lum, 0.35f).copy(alpha = 0.95f),
            0.55f to lum.copy(alpha = 0.96f),
            1.00f to mix(lum, spec, 0.45f).copy(alpha = 0.98f),
        )
    }
    private val leafVeins by lazy {
        LineBatch(5).apply {
            for (k in -2..2) add(0f, -0.05f, sin(k * 0.36f) * 0.72f, -cos(k * 0.36f) * 0.84f)
        }
    }

    private val stems = LineBatch(96)
    private val twigs = LineBatch(96 * 6)
    private var frostKey = Float.NaN

    private val drop by lazy { hangingDrop(colors, bead * 0.0443f, density) }
    private val openMark = Stroke(1.2f)

    fun paint(
        scope: DrawScope, season: Season, at: Float, now: Float, marks: List<HourMark>,
        time: Float, lost: Float, strength: Float,
    ) = with(scope) {
        inDp { width, height ->
            withTransform({ translate(width / 2f, height / 2f) }) {
                ticks(at, strength)
                when (season) {
                    Season.SPRING -> spring(at, time, lost, strength)
                    Season.SUMMER -> summer(at, lost, strength)
                    Season.AUTUMN -> autumn(at, time, lost, strength)
                    Season.WINTER -> winter(at, lost, strength)
                }
                for (i in marks.indices) mark(marks[i].hour * 60f, at, now, strength)
                light(at, strength)
            }
        }
    }

    private fun DrawScope.ticks(at: Float, strength: Float) {
        for (i in 0 until 96) {
            val angle = ringAngle(i * 15f)
            val isHour = i % 4 == 0
            val lit = afterglow(at - i * 15f)
            val reach = ring + bead * if (isHour) 0.052f else 0.026f
            val colour = if (lit > 0f) mix(spec, lum, 0.4f) else spec
            drawLine(
                colour.copy(alpha = (0.16f + lit * 0.72f + if (isHour) 0.08f else 0f) * strength),
                Offset(cos(angle) * ring, sin(angle) * ring),
                Offset(cos(angle) * reach, sin(angle) * reach),
                strokeWidth = if (isHour) 1.4f else 1f,
                cap = StrokeCap.Round,
            )
        }
    }

    /** White tufts; the ones the light has just passed are blown away. */
    private fun DrawScope.spring(at: Float, time: Float, lost: Float, strength: Float) {
        shadeBehindTufts(at, strength * (1f - lost))
        for (batch in tufts) batch.clear()
        for (i in 0 until 96) {
            val minute = i * 15f
            val gone = fallen(minute, at, takes = 50f)
            if (gone > 1f) continue
            val open = openness(lost, i / 96f)
            val angle = ringAngle(minute) + sin(time * 0.9f + i) * 0.004f
            val base = ring + bead * 0.055f + gone * bead * 0.55f
            val drift = gone * bead * 0.5f
            val x = cos(angle) * base + drift
            val y = sin(angle) * base - drift * 0.5f
            for (k in -6..6) {
                val turn = angle + k * 0.155f * open + gone * 0.5f
                val length = bead * (0.098f - abs(k) * 0.0035f) * open
                val batch = if (gone > 0f) flying else tufts[abs(k)]
                batch.add(x, y, x + cos(turn) * length, y + sin(turn) * length)
                if (gone > 0f) {
                    flying.draw(this, spec.copy(alpha = tuftAlpha(k) * (1f - gone * 0.75f) * strength), 0.7f)
                    flying.clear()
                }
            }
        }
        for (k in tufts.indices) tufts[k].draw(this, spec.copy(alpha = tuftAlpha(k) * strength), 0.7f)
    }

    private fun tuftAlpha(k: Int): Float = 0.62f - abs(k) * 0.045f

    /** Where they pass over white flowers the tufts need a little shade behind them. */
    private fun DrawScope.shadeBehindTufts(at: Float, strength: Float) {
        val outer = ring + bead * 0.20f
        if (veilFrom != at) {
            veilFrom = at
            val inner = ring + bead * 0.01f
            val start = Math.toDegrees(ringAngle(at).toDouble()).toFloat()
            val sweep = (DayMinutes - at) / DayMinutes * 360f
            veilPath.rewind()
            veilPath.arcTo(Rect(Offset.Zero, outer), start, sweep, true)
            veilPath.arcTo(Rect(Offset.Zero, inner), start + sweep, -sweep, false)
            veilPath.close()
        }
        drawPath(veilPath, veil.around(0f, 0f, outer), strength)
    }

    /** Drops still hanging: the hours are large, the halves small. */
    private fun DrawScope.summer(at: Float, lost: Float, strength: Float) {
        for (i in 0 until 48) {
            val minute = i * 30f
            val gone = fallen(minute, at, takes = 30f)
            if (gone > 1f) continue
            val radius = bead * (if (i % 2 == 1) 0.025f else 0.041f) *
                (0.92f + 0.16f * abs(sin(i * 1.7f))) * openness(lost, i / 48f)
            if (radius < 0.5f) continue
            val angle = ringAngle(minute)
            val from = ring + bead * 0.068f
            val x = cos(angle) * from
            val y = sin(angle) * from + gone * gone * bead * 0.9f
            val side = radius * 3f
            withTransform({
                translate(x - side / 2f, y - side / 2f * 1.08f)
                scale(side / drop.width, side / drop.height, Offset.Zero)
            }) { drawImage(drop, alpha = (1f - gone * 0.6f) * strength, filterQuality = FilterQuality.Medium) }
        }
    }

    /** The half hours to come are leaves still on the ring. */
    private fun DrawScope.autumn(at: Float, time: Float, lost: Float, strength: Float) {
        for (i in 0 until 48) {
            val minute = i * 30f
            val gone = fallen(minute, at, takes = 45f)
            if (gone > 1f) continue
            val side = bead * 0.108f * openness(lost, i / 48f)
            if (side < 0.4f) continue
            val angle = ringAngle(minute) + sin(time * 0.8f + i) * 0.006f
            val base = ring + bead * 0.035f
            val lean = angle + HalfTurn / 2f + gone * 2.2f + sin(time + i * 2f) * 0.05f
            withTransform({
                translate(cos(angle) * base + gone * bead * 0.30f, sin(angle) * base + gone * bead * 0.62f)
                rotate(Math.toDegrees(lean.toDouble()).toFloat(), Offset.Zero)
                scale((1f - gone * 0.35f) * side, side, Offset.Zero)
            }) {
                val light = (1f - gone * 0.55f) * strength
                drawPath(leaves[i], leafLight.around(0f, 0f, 1f), light)
                leafVeins.draw(this, colors.depth.copy(alpha = 0.55f * light), 0.5f / side)
            }
        }
    }

    /** One needle for every quarter of an hour lived. All of them are two batches, laid anew only when one has grown. */
    private fun DrawScope.winter(at: Float, lost: Float, strength: Float) {
        val key = if (lost > 0f) -1f - lost else (at * 2f).roundToInt().toFloat()
        if (key != frostKey) {
            frostKey = key
            growFrost(at, lost)
        }
        withTransform({ translate(0.7f, 0.9f) }) {
            // Their small shadow keeps them legible on snow and mist.
            stems.draw(this, NeedleShade.copy(alpha = 0.52f * strength), 1.3f)
            twigs.draw(this, NeedleShade.copy(alpha = 0.52f * strength), 0.9f)
        }
        stems.draw(this, spec.copy(alpha = 0.88f * strength), 0.95f)
        twigs.draw(this, spec.copy(alpha = 0.88f * strength), 0.65f)
    }

    private fun growFrost(at: Float, lost: Float) {
        stems.clear()
        twigs.clear()
        for (i in 0 until 96) {
            val minute = i * 15f
            if (minute > at) break
            val angle = ringAngle(minute)
            val length = needleLength(i, at - minute) * bead * openness(lost, i / 96f)
            val x = cos(angle)
            val y = sin(angle)
            val from = ring + bead * 0.01f
            stems.add(x * from, y * from, x * (from + length), y * (from + length))
            for (t in TwigAt.indices) {
                val along = from + length * TwigAt[t]
                for (side in -1..1 step 2) {
                    val turn = angle + side * HalfTurn / 3f
                    val reach = length * TwigLength[t]
                    twigs.add(x * along, y * along, x * along + cos(turn) * reach, y * along + sin(turn) * reach)
                }
            }
        }
    }

    private fun DrawScope.mark(minute: Float, at: Float, now: Float, strength: Float) {
        val angle = ringAngle(minute)
        val place = Offset(cos(angle) * bead * MarkAt, sin(angle) * bead * MarkAt)
        val isNear = abs(minute - at) < 12f
        val radius = if (isNear) 3.6f else 2.3f
        if (minute > now) {
            drawCircle(spec.copy(alpha = 0.7f * strength), radius, place, style = openMark)
        } else {
            drawCircle((if (isNear) spec else lum).copy(alpha = 0.85f * strength), radius, place)
        }
    }

    private fun DrawScope.light(at: Float, strength: Float) {
        val angle = ringAngle(at)
        val x = cos(angle) * (ring + bead * 0.02f)
        val y = sin(angle) * (ring + bead * 0.02f)
        drawGlow(glow, x, y, bead * 0.15f, 0.85f * strength)
        drawCircle(spec.copy(alpha = strength), max(2.6f, bead * 0.021f), Offset(x, y))
    }

    companion object {
        /** Where the marks stand, in radii of the bead. */
        const val MarkAt = RingAt + 0.115f
        private val NeedleShade = Color(20, 38, 72)
        private val TwigAt = floatArrayOf(0.34f, 0.56f, 0.76f)
        private val TwigLength = floatArrayOf(0.36f, 0.28f, 0.18f)
    }
}

/** The length of needle [i] in radii of the bead, [age] minutes after its quarter of an hour began. */
internal fun needleLength(i: Int, age: Float): Float =
    (0.075f + 0.035f * abs(sin(i * 2.4f))) * min(1f, age / 15f + 0.15f)

/** The outline of a ginkgo leaf for a side of one: a fan with a rippled edge and a notch in the middle. */
internal fun ginkgoEdge(u: Float, i: Int): Offset {
    val reach = 0.80f + 0.028f * sin(u * 15f + i) - 0.20f * exp(-u * u * 80f)
    val turn = u * 1.06f
    return Offset(sin(turn) * reach, -cos(turn) * reach - 0.16f)
}

private fun ginkgoLeaf(i: Int): Path = Path().apply {
    moveTo(0f, 0f)
    for (k in 0..16) {
        val edge = ginkgoEdge(k / 8f - 1f, i)
        lineTo(edge.x, edge.y)
    }
    close()
}

/**
 * A hanging drop, painted once: it turns the wood upside down, so it is dark above and holds the sky
 * below. The picture is three radii wide, with the drop a little below its middle.
 */
private fun hangingDrop(colors: LivingGlassColors, radius: Float, density: Float): ImageBitmap {
    val unit = max(8f, ceil(radius * density))
    val side = (unit * 3f).roundToInt()
    val image = ImageBitmap(side, side)
    val area = Size(side.toFloat(), side.toFloat())
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), area) {
        withTransform({
            translate(side / 2f, side * 0.54f)
            scale(side / 3f, side / 3f, Offset.Zero)
        }) { hangingDrop(colors) }
    }
    return image
}

private fun DrawScope.hangingDrop(colors: LivingGlassColors) {
    val void = colors.void
    val body = Path().apply {
        moveTo(0f, -1.18f)
        cubicTo(0.34f, -0.92f, 0.93f, -0.60f, 0.93f, 0.08f)
        arcTo(Rect(Offset(0f, 0.08f), 0.93f), 0f, 180f, false)
        cubicTo(-0.93f, -0.60f, -0.34f, -0.92f, 0f, -1.18f)
        close()
    }
    val shade = MovableLight.round(
        0f to void.copy(alpha = 0.50f), 0.42f to void.copy(alpha = 0.50f),
        0.78f to void.copy(alpha = 0.26f), 1f to void.copy(alpha = 0f),
    )
    drawCircle(shade.around(0f, 0.14f, 1.42f), 1.42f, Offset(0f, 0.14f))
    val water = MovableLight.straight(
        0.00f to mix(void, colors.depth, 0.55f).copy(alpha = 0.80f),
        0.46f to mix(colors.depth, colors.lum, 0.45f).copy(alpha = 0.62f),
        0.86f to colors.spec.copy(alpha = 0.96f),
        1.00f to colors.lum.copy(alpha = 0.92f),
    )
    drawPath(body, water.along(0f, -1.1f, 0f, 1f))
    // Dark at the rim, where light is bent away.
    val rim = MovableLight.round(0f to void.copy(alpha = 0f), 0.61f to void.copy(alpha = 0f), 1f to void.copy(alpha = 0.58f))
    clipPath(body) { drawCircle(rim.around(0f, 0.02f, 1.02f), 1.4f, Offset(0f, 0.02f)) }
    drawPath(body, colors.spec.copy(alpha = 0.62f), style = Stroke(0.085f))
    rotate(28.6f, Offset(-0.36f, -0.30f)) {
        drawOval(Color.White.copy(alpha = 0.97f), Offset(-0.53f, -0.57f), Size(0.34f, 0.54f))
    }
}
