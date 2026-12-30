package dev.kinbridge.ui.scene

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import dev.kinbridge.ui.art.BeadShareInRing
import dev.kinbridge.ui.art.HourMark
import dev.kinbridge.ui.art.TurnableRing
import dev.kinbridge.ui.glass.DefaultRimAngleDeg
import dev.kinbridge.ui.glass.LocalPlaceNow
import dev.kinbridge.ui.glass.LocalRimAngle
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LocalLivingGlassColors
import dev.kinbridge.ui.theme.Season
import kotlin.math.min

/** A number read while drawing. Unlike `() -> Float` it does not box its answer, so it costs no garbage. */
@Stable
fun interface FloatSource {
    fun get(): Float
}

/**
 * The hours the ring around the bead knows: noon above, midnight below, time running clockwise.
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
 * With an [orbit] the ring of hours lies around it, with what the [season] grows on it. A finger on the
 * ring turns the day, and a moment after it has let go the ring springs back to the real time. Ring and
 * marks need nine tenths of the square: it may be 1.1 times as wide as the screen.
 *
 * @param beadOpen 0..1, how far the light in the lower half has opened. Read while drawing, so it may
 * change every frame.
 * @param onScrub the hour the light on the ring stands at, 0..24, while it is turned and while it springs back.
 * @param onScrubEnd the ring is back at the real time.
 * @param marks what she has done today, and what is still to come.
 * @param onMark the mark the light has come to lie on; null when it has left it.
 * @param ringStrength how much of the ring is there, 0..1. Read while drawing.
 * @param glass share the backdrop state to use its active optics and keep the orbit interactive.
 * @param content words or a number inside the heart.
 */
@Composable
fun GlassBeadCanvas(
    modifier: Modifier = Modifier,
    beadOpen: FloatSource = FloatSource { 0f },
    rimAngleDeg: Float = LocalRimAngle.current,
    colors: LivingGlassColors = LocalLivingGlassColors.current,
    orbit: BeadOrbit? = null,
    onScrub: (Float) -> Unit = {},
    onScrubEnd: () -> Unit = {},
    glass: GlassSceneState? = null,
    season: Season = LocalPlaceNow.current.season,
    marks: List<HourMark> = emptyList(),
    onMark: (HourMark?) -> Unit = {},
    ringStrength: () -> Float = { 1f },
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
        if (orbit != null) TurnableRing(orbit.liveHour, season, Modifier.fillMaxSize(), marks, onScrub, onScrubEnd, onMark, ringStrength)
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
        if (glass == null) content() else Box(Modifier.graphicsLayer { alpha = glass.beadWords.get().coerceIn(0f, 1f) }, Alignment.Center, content = content)
    }
}

/** The bright arc on the sun's side of the rim. */
private const val GLINT_DEG = 46f

/** The ring needs room around the bead; without one the bead fills its square but for the halo. */
private fun beadRadius(side: Float, hasOrbit: Boolean): Float = side * (if (hasOrbit) BeadShareInRing else 0.43f)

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
