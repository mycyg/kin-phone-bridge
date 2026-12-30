package dev.kinbridge.ui.art

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlinx.coroutines.launch

/** The light runs a little past the edge of the glass and comes back. */
private val Fills = CubicBezierEasing(0.22f, 1.28f, 0.36f, 1f)
private val Settles = CubicBezierEasing(0.22f, 0.8f, 0.3f, 1f)

/** How far a helper's light is on, 0..1: what the ball and the mist behind the row both follow. */
@Composable
fun lightOf(isOn: Boolean): State<Float> =
    animateFloatAsState(if (isOn) 1f else 0f, if (LocalReducedMotion.current) tween(0) else tween(620, easing = Settles), label = "lit")

/**
 * Somebody one can ask: a ball of dark glass with a sign in it, in a ring that is what is left of the
 * allowance. Chosen, it is lit from inside, gives way under the finger and sends out one wave of light.
 *
 * @param light how far its light is on, from [lightOf].
 */
@Composable
fun Orb(sign: HelperSign, isOn: Boolean, light: State<Float>, modifier: Modifier = Modifier, size: Dp = 66.dp, left: Float? = null) {
    val colors = LivingGlassTheme.colors
    val painter = remember(colors, sign, size) { OrbPainter(colors, sign, size.value) }
    val wave = remember { Animatable(1f) }
    val give = remember { Animatable(1f) }
    val turns = remember { mutableIntStateOf(0) }
    val reduced = LocalReducedMotion.current
    LaunchedEffect(isOn) {
        // Whoever was lit before the page came does not flash.
        if (turns.intValue++ == 0 || !isOn || reduced) return@LaunchedEffect
        launch {
            wave.snapTo(0f)
            wave.animateTo(1f, tween(850, easing = Settles))
        }
        give.animateTo(1f, keyframes {
            durationMillis = 560
            1f at 0 using LinearEasing
            0.84f at 134 using Fills
            1.05f at 347
        })
    }
    Box(modifier.size(size).clearAndSetSemantics { }, Alignment.Center) {
        Spacer(
            Modifier.matchParentSize().drawBehind {
                inDp { _, _ ->
                    painter.ring(this, left, light.value)
                    painter.wave(this, wave.value)
                }
            },
        )
        Spacer(
            Modifier.matchParentSize().graphicsLayer {
                scaleX = give.value
                scaleY = give.value
            }.drawBehind { inDp { _, _ -> painter.ball(this, light.value) } },
        )
        if (sign.brand == null) Letter(sign.letter, size * 0.72f, if (isOn) painter.dark else colors.ink)
    }
}

/** What drifts from a lit ball into the glass around it. It is painted behind the whole row, so that it lies on nobody. */
internal fun DrawScope.drawMist(mist: Glow, x: Float, y: Float, on: Float) {
    if (on > 0.01f) drawGlow(mist, x, y, 160f * (0.5f + 0.5f * on), 0.30f * on)
}

internal class OrbPainter(private val colors: LivingGlassColors, private val sign: HelperSign, private val side: Float) {
    private val radius = side / 2f
    private val middle = Offset(radius, radius)
    private val inner = radius - Gap
    private val deep = MovableLight.straight(0f to colors.plane.copy(alpha = 0.72f), 1f to colors.plane.copy(alpha = 0.86f)).along(radius, Gap, radius, side - Gap)
    private val floor = MovableLight.round(0f to colors.spec.copy(alpha = 0.24f), 1f to colors.spec.copy(alpha = 0f)).around(radius, side * 1.02f, inner * 1.12f)
    private val edge = MovableLight.round(0f to Color.White.copy(alpha = 0f), 0.62f to Color.White.copy(alpha = 0f), 1f to Color.White.copy(alpha = 0.15f)).around(radius, radius, inner)
    private val glint = MovableLight.round(0f to Color.White.copy(alpha = 0.84f), 0.70f to Color.White.copy(alpha = 0.10f), 1f to Color.White.copy(alpha = 0f))
        .around(Gap + inner * 0.74f, Gap + inner * 0.32f, inner * 0.88f, inner * 0.52f)
    private val inside = insideOf(sign.light, colors)
    private val near = Glow(sign.light)
    private val shade = Glow(colors.void)
    private val hair = Stroke(1f)
    private val thin = Stroke(1.5f, cap = StrokeCap.Round)
    private val strong = Stroke(2f, cap = StrokeCap.Round)

    val dark: Color = mix(colors.void, sign.light, 0.14f)

    fun ring(scope: DrawScope, left: Float?, on: Float) = with(scope) {
        if (left == null) return
        val corner = Offset(1f, 1f)
        val square = Size(side - 2f, side - 2f)
        drawCircle(colors.spec.copy(alpha = 0.15f), radius - 1f, middle, style = thin)
        drawArc(sign.light, -90f, left.coerceIn(0f, 1f) * 360f, false, corner, square, 0.5f + 0.5f * on, if (on > 0.5f) strong else thin)
    }

    fun wave(scope: DrawScope, gone: Float) = with(scope) {
        if (gone < 1f) drawCircle(sign.light, inner * (1f + 1.1f * gone), middle, 0.85f * (1f - gone), thin)
    }

    fun ball(scope: DrawScope, on: Float) = with(scope) {
        drawGlow(shade, radius, radius + 7f, inner * 1.3f, 0.34f)
        if (on > 0f) drawGlow(near, radius, radius, inner * 1.95f, 0.62f * on)
        drawCircle(deep, inner, middle)
        drawCircle(floor, inner, middle)
        if (on > 0f) {
            val reach = inner * (0.2f + 0.8f * on)
            drawCircle(inside.around(radius, radius + reach * 0.26f, reach * 1.6f), reach, middle, on)
        }
        drawCircle(edge, inner, middle, 0.5f + 0.5f * on)
        drawCircle(glint, inner, middle, 0.5f + 0.5f * on)
        drawCircle(mix(colors.spec, Color.White, on), inner - 0.5f, middle, 0.24f + 0.36f * on, hair)
        if (sign.brand != null) drawSign(sign.brand, radius, radius, inner * 0.9f, mix(colors.ink, dark, on), 0.74f + 0.26f * on)
    }

    private companion object {
        /** Between the ring and the ball. */
        const val Gap = 5.5f
    }
}
