package dev.kinbridge.ui.scene

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.DefaultRimAngleDeg
import dev.kinbridge.ui.glass.LivingGlassHaptics
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.LocalLivingGlassColors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A number read while drawing. Unlike `() -> Float` it does not box its answer, so it costs no garbage. */
@Stable
fun interface FloatSource {
    fun get(): Float
}

/**
 * The ring of hours around the bead: noon above, midnight below, time running clockwise.
 *
 * @property liveHour the real time, 0..24.
 * @property sunriseHour null when the sun does not rise today.
 * @property sunsetHour null when it does not set.
 * @property isPolarDay the sun is up all day: the whole ring is lit.
 */
@Immutable
data class BeadOrbit(
    val liveHour: Float,
    val sunriseHour: Float? = null,
    val sunsetHour: Float? = null,
    val isPolarDay: Boolean = false,
)

/**
 * The glass bead: a halo, a smoked heart, the horizon upside down as a ball of glass shows it, light
 * lying in its lower half, and a rim that answers the sun.
 *
 * With an [orbit] there is a ring of hours around it. A finger on the ring turns the day; every hour
 * passes with a soft tick, and on release the ring springs back to the real time.
 *
 * @param beadOpen 0..1, how far the light in the lower half has opened. Read while drawing, so it may
 * change every frame.
 * @param onScrub the hour under the finger, 0..24, while the ring is turned and while it springs back.
 * @param onScrubEnd the ring is back at the real time.
 * @param glass share the backdrop state to use its active optics and keep the orbit interactive.
 * @param content words or a number inside the heart.
 */
@Composable
fun GlassBeadCanvas(
    modifier: Modifier = Modifier,
    beadOpen: FloatSource = FloatSource { 0f },
    rimAngleDeg: Float = DefaultRimAngleDeg,
    colors: LivingGlassColors = LocalLivingGlassColors.current,
    orbit: BeadOrbit? = null,
    onScrub: (Float) -> Unit = {},
    onScrubEnd: () -> Unit = {},
    haptics: LivingGlassHaptics? = null,
    glass: GlassSceneState? = null,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val latestOpen = rememberUpdatedState(beadOpen)
    val hasOrbit = orbit != null
    val isRefracted = glass?.isShaderRefracting == true

    var spot = Modifier.fillMaxSize()
    if (glass != null) {
        DisposableEffect(glass) {
            glass.beadOpen = FloatSource { latestOpen.value.get() }
            onDispose { glass.bead = null }
        }
        spot = spot.onGloballyPositioned { coordinates ->
            val at = coordinates.positionInRoot()
            val width = coordinates.size.width.toFloat()
            val height = coordinates.size.height.toFloat()
            glass.bead = GlassBeadSpot(
                x = at.x + width / 2f,
                y = at.y + height / 2f,
                radius = beadRadius(min(width, height), hasOrbit),
            )
        }
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        if (orbit != null) OrbitRing(orbit, colors, onScrub, onScrubEnd, haptics)
        Spacer(
            spot.drawWithCache {
                if (isRefracted) return@drawWithCache onDrawBehind { }
                val art = BeadArt(size, density, beadRadius(size.minDimension, hasOrbit), colors)
                onDrawBehind {
                    val open = latestOpen.value.get().coerceIn(0f, 1f)
                    val middle = art.middle
                    val r = art.radius

                    drawCircle(art.halo, art.haloRadius, middle, alpha = 0.34f + 0.52f * open)
                    drawCircle(art.heart, r, middle)

                    // Through a ball of glass the ground hangs above and the sky lies below.
                    drawPath(art.farGround, art.farGroundLight)
                    drawPath(art.horizon, colors.spec, alpha = 0.17f, style = art.horizonStroke)

                    drawPath(art.crescent, art.crescentLight, alpha = 0.20f + 0.80f * open)

                    // Everything about the rim is symmetric but its light, so the canvas turns with the sun.
                    rotate(rimAngleDeg - DefaultRimAngleDeg, middle) {
                        drawCircle(art.rim, r - art.rimStroke.width / 2f, middle, style = art.rimStroke)
                        drawArc(
                            color = colors.spec,
                            startAngle = -90f - GLINT_DEG / 2f,
                            sweepAngle = GLINT_DEG,
                            useCenter = false,
                            topLeft = art.glintAt,
                            size = art.glintSize,
                            alpha = 0.78f,
                            style = art.glintStroke,
                        )
                    }
                }
            },
        )
        content()
    }
}

/** The bright arc on the sun's side of the rim. */
private const val GLINT_DEG = 46f

private const val HOURS = 24
private const val DEG_PER_HOUR = 360f / HOURS

/** The ring needs room around the bead; without one the bead fills its square but for the halo. */
private fun beadRadius(side: Float, hasOrbit: Boolean): Float = side * (if (hasOrbit) 0.345f else 0.43f)

private fun ringRadius(side: Float): Float = side * 0.455f

/** Every brush, path and stroke of the bead, made once for a size and a set of colours. */
private class BeadArt(
    size: Size,
    density: Float,
    val radius: Float,
    colors: LivingGlassColors,
) {
    private val r = radius.coerceAtLeast(1f)

    val middle = Offset(size.width / 2f, size.height / 2f)

    val haloRadius = r * 1.16f
    val halo: Brush = Brush.radialGradient(
        0.00f to colors.lum.copy(alpha = 0f),
        0.80f to colors.lum.copy(alpha = 0f),
        0.86f to colors.lum.copy(alpha = 0.42f),
        1.00f to colors.lum.copy(alpha = 0f),
        center = middle,
        radius = haloRadius,
    )

    /** Smoke is the deepest shade with a third of the twilight in it. It is never black. */
    val heart: Brush = run {
        val smoke = lerp(colors.void, colors.depth, 0.30f)
        Brush.radialGradient(
            0.00f to smoke.copy(alpha = 0.84f),
            0.58f to smoke.copy(alpha = 0.72f),
            0.90f to smoke.copy(alpha = 0.40f),
            1.00f to colors.depth.copy(alpha = 0.26f),
            center = middle,
            radius = r,
        )
    }

    private val disc = Path().apply { addOval(circleAround(middle, r * 0.965f)) }

    /** The horizon as the glass shows it, a little above the middle and sagging. */
    val horizon: Path = Path().apply { traceHorizon() }
    val horizonStroke = Stroke(width = 1f * density, cap = StrokeCap.Round)

    val farGround: Path = run {
        val over = Path().apply {
            traceHorizon()
            lineTo(middle.x + r, middle.y - r)
            lineTo(middle.x - r, middle.y - r)
            close()
        }
        Path().apply { op(disc, over, PathOperation.Intersect) }
    }
    val farGroundLight: Brush = Brush.verticalGradient(
        0f to colors.depth.copy(alpha = 0f),
        1f to colors.depth.copy(alpha = 0.24f),
        startY = middle.y - r,
        endY = middle.y - r * 0.12f,
    )

    /** What is left of the bead when a disc like it is lifted off: light pooled at the foot. */
    val crescent: Path = run {
        val lifted = Path().apply { addOval(circleAround(Offset(middle.x, middle.y - r * 0.30f), r * 1.02f)) }
        Path().apply { op(disc, lifted, PathOperation.Difference) }
    }
    val crescentLight: Brush = Brush.verticalGradient(
        0.00f to colors.lum.copy(alpha = 0f),
        0.62f to colors.lum.copy(alpha = 0.58f),
        1.00f to lerp(colors.lum, colors.spec, 0.55f).copy(alpha = 0.95f),
        startY = middle.y + r * 0.10f,
        endY = middle.y + r,
    )

    val rimStroke = Stroke(width = 1.25f * density)
    val rim: Brush = Brush.verticalGradient(
        0.00f to lerp(colors.lum, colors.spec, 0.62f),
        0.22f to colors.spec.copy(alpha = 0.30f),
        0.55f to colors.spec.copy(alpha = 0.09f),
        1.00f to colors.lum.copy(alpha = 0.34f),
        startY = middle.y - r,
        endY = middle.y + r,
    )

    val glintStroke = Stroke(width = 1.75f * density, cap = StrokeCap.Round)
    private val glintRadius = r * 0.945f
    val glintAt = Offset(middle.x - glintRadius, middle.y - glintRadius)
    val glintSize = Size(glintRadius * 2f, glintRadius * 2f)

    private fun Path.traceHorizon() {
        moveTo(middle.x - r * 0.90f, middle.y - r * 0.30f)
        cubicTo(
            middle.x - r * 0.30f,
            middle.y - r * 0.09f,
            middle.x + r * 0.30f,
            middle.y - r * 0.09f,
            middle.x + r * 0.90f,
            middle.y - r * 0.30f,
        )
    }
}

private fun circleAround(middle: Offset, r: Float): Rect =
    Rect(middle.x - r, middle.y - r, middle.x + r, middle.y + r)

// ---- The ring of hours ---------------------------------------------------------------------------------

@Composable
private fun OrbitRing(
    orbit: BeadOrbit,
    colors: LivingGlassColors,
    onScrub: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    haptics: LivingGlassHaptics?,
) {
    val scope = rememberCoroutineScope()
    val scrub = remember(scope) { OrbitScrub(scope) }
    val latestOrbit = rememberUpdatedState(orbit)
    val latestScrub = rememberUpdatedState(onScrub)
    val latestEnd = rememberUpdatedState(onScrubEnd)
    val latestHaptics = rememberUpdatedState(haptics)

    Spacer(
        Modifier
            .fillMaxSize()
            .pointerInput(scrub) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val middle = Offset(size.width / 2f, size.height / 2f)
                    val ring = ringRadius(min(size.width, size.height).toFloat())
                    val fromRing = abs((down.position - middle).getDistance() - ring)
                    if (fromRing > (LivingGlassDimens.MinTouchTarget / 2).toPx()) return@awaitEachGesture

                    val first = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        ?: return@awaitEachGesture
                    val live = latestOrbit.value.liveHour
                    scrub.take(live)
                    var angle = angleOf(first.position - middle)
                    try {
                        drag(first.id) { change ->
                            val now = angleOf(change.position - middle)
                            // The short way round, so that passing midnight is not a leap of a day.
                            val turned = (now - angle + 540f) % 360f - 180f
                            angle = now
                            change.consume()
                            val passedAnHour = scrub.turn(turned / DEG_PER_HOUR, live)
                            if (passedAnHour) latestHaptics.value?.lowTick()
                            latestScrub.value(hourOfDay(live + scrub.offsetHours))
                        }
                    } finally {
                        scrub.release(
                            onMove = { offset ->
                                latestScrub.value(hourOfDay(latestOrbit.value.liveHour + offset))
                            },
                            onRest = { latestEnd.value() },
                        )
                    }
                }
            }
            .drawWithCache {
                val middle = Offset(size.width / 2f, size.height / 2f)
                val ring = ringRadius(size.minDimension)
                val box = Size(ring * 2f, ring * 2f)
                val corner = Offset(middle.x - ring, middle.y - ring)
                val track = Stroke(1.dp.toPx())
                val lit = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
                val ticks = tickLines(middle, ring, 3.dp.toPx(), 6.dp.toPx())
                val tickWidth = 1.dp.toPx()
                val dot = 4.5.dp.toPx()
                val sunrise = orbit.sunriseHour
                val sunset = orbit.sunsetHour
                val dayHours = when {
                    orbit.isPolarDay -> HOURS.toFloat()
                    sunrise != null && sunset != null -> hourOfDay(sunset - sunrise)
                    else -> 0f
                }
                val dayStart = if (orbit.isPolarDay) 0f else sunrise ?: 0f
                onDrawBehind {
                    drawCircle(colors.spec, ring, middle, alpha = 0.12f, style = track)
                    if (dayHours > 0f) {
                        drawArc(
                            color = colors.lum,
                            startAngle = degreesOf(dayStart) - 90f,
                            sweepAngle = dayHours * DEG_PER_HOUR,
                            useCenter = false,
                            topLeft = corner,
                            size = box,
                            alpha = 0.42f,
                            style = lit,
                        )
                    }
                    for (hour in 0 until HOURS) {
                        val i = hour * 4
                        drawLine(
                            color = colors.spec,
                            start = Offset(ticks[i], ticks[i + 1]),
                            end = Offset(ticks[i + 2], ticks[i + 3]),
                            strokeWidth = tickWidth,
                            cap = StrokeCap.Round,
                            alpha = if (hour % 6 == 0) 0.50f else 0.20f,
                        )
                    }
                    // Read here, so that turning the ring redraws the ring and nothing else.
                    val offset = scrub.offsetHours
                    val now = pointOn(middle, ring, orbit.liveHour + offset)
                    if (scrub.isHeld || offset != 0f) {
                        drawCircle(colors.ink, dot * 0.62f, pointOn(middle, ring, orbit.liveHour), alpha = 0.34f)
                    }
                    drawCircle(colors.lum, dot * 2.4f, now, alpha = if (scrub.isHeld) 0.30f else 0.16f)
                    drawCircle(colors.spec, dot, now)
                }
            },
    )
}

/** How far the ring has been turned from the real time, and the spring that brings it back. */
@Stable
private class OrbitScrub(private val scope: CoroutineScope) {
    var offsetHours by mutableFloatStateOf(0f)
        private set
    var isHeld by mutableStateOf(false)
        private set

    private var lastHour = 0
    private var hoursPerSecond = 0f
    private var lastTurnNanos = 0L
    private var spring: Job? = null

    /** A finger takes hold, possibly while the ring is still on its way back. */
    fun take(liveHour: Float) {
        spring?.cancel()
        spring = null
        isHeld = true
        hoursPerSecond = 0f
        lastTurnNanos = System.nanoTime()
        lastHour = floor(liveHour + offsetHours).toInt()
    }

    /** Turns by [hours], half a day either way at most. True when a full hour went by. */
    fun turn(hours: Float, liveHour: Float): Boolean {
        val now = System.nanoTime()
        val seconds = (now - lastTurnNanos) / 1e9f
        lastTurnNanos = now
        val before = offsetHours
        offsetHours = (before + hours).coerceIn(-HOURS / 2f, HOURS / 2f)
        if (seconds > 0f) {
            val speed = ((offsetHours - before) / seconds).coerceIn(-MAX_HOURS_PER_SECOND, MAX_HOURS_PER_SECOND)
            hoursPerSecond += (speed - hoursPerSecond) * 0.4f
        }
        val hour = floor(liveHour + offsetHours).toInt()
        val passed = hour != lastHour
        lastHour = hour
        return passed
    }

    /** Back to the real time, with the speed the finger had if it had not come to rest first. */
    fun release(onMove: (Float) -> Unit, onRest: () -> Unit) {
        isHeld = false
        val rested = System.nanoTime() - lastTurnNanos > REST_NANOS
        val speed = if (rested) 0f else hoursPerSecond
        spring = scope.launch {
            animate(
                initialValue = offsetHours,
                targetValue = 0f,
                initialVelocity = speed,
                animationSpec = LivingGlassDimens.LensSpring,
            ) { value, _ ->
                offsetHours = value
                onMove(value)
            }
            offsetHours = 0f
            onRest()
        }
    }

    private companion object {
        const val MAX_HOURS_PER_SECOND = 36f
        const val REST_NANOS = 90_000_000L
    }
}

/** Any number of hours as a time of day, 0 until 24. */
private fun hourOfDay(hours: Float): Float = ((hours % HOURS) + HOURS) % HOURS

/** Clockwise from the top. Noon is at the top, so midnight is half a turn away. */
private fun degreesOf(hour: Float): Float = hour * DEG_PER_HOUR + 180f

/** Clockwise from the top, 0..360, for a point given from the middle. */
private fun angleOf(from: Offset): Float =
    (Math.toDegrees(atan2(from.x, -from.y).toDouble()).toFloat() + 360f) % 360f

private fun pointOn(middle: Offset, radius: Float, hour: Float): Offset {
    val a = Math.toRadians(degreesOf(hour).toDouble()).toFloat()
    return Offset(middle.x + radius * sin(a), middle.y - radius * cos(a))
}

/** The two ends of all 24 ticks, four numbers each. Every sixth hour is longer. */
private fun tickLines(middle: Offset, ring: Float, short: Float, long: Float): FloatArray {
    val lines = FloatArray(HOURS * 4)
    for (hour in 0 until HOURS) {
        val half = (if (hour % 6 == 0) long else short) / 2f
        val inner = pointOn(middle, ring - half, hour.toFloat())
        val outer = pointOn(middle, ring + half, hour.toFloat())
        lines[hour * 4] = inner.x
        lines[hour * 4 + 1] = inner.y
        lines[hour * 4 + 2] = outer.x
        lines[hour * 4 + 3] = outer.y
    }
    return lines
}
