package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.art.smoothBetween
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.LivingGlassColors
import kotlinx.coroutines.launch

/** The letter pressed into the wax: hers bears her own. */
internal fun sealOf(isHers: Boolean) = if (isHers) "K" else "封"

/** Molten and set again: red all through, dark at its rim, with the light on it from the upper left. */
private class WaxPainter(colors: LivingGlassColors, private val size: Size) {
    private val drop = waxDrop(size)
    private val body = Brush.radialGradient(0f to colors.wax1, 0.82f to colors.wax2, center = Offset(size.width * 0.40f, size.height * 0.32f), radius = size.width * 0.82f)
    private val shine = Brush.radialGradient(
        listOf(colors.waxInk.copy(alpha = 0.50f), colors.waxInk.copy(alpha = 0f)), Offset(size.width * 0.36f, size.height * 0.22f), size.width * 0.30f,
    )
    private val foot = Brush.verticalGradient(0.72f to colors.void.copy(alpha = 0f), 1f to colors.void.copy(alpha = 0.34f))
    private val edge = colors.wax2
    private val rim = Stroke(size.width * 0.15f)
    private val shade = Glow(colors.void)
    private val warmth = Glow(colors.wax1)

    fun shade(scope: DrawScope, glow: Float) = with(scope) {
        val middle = size.width / 2f
        drawGlow(shade, middle, middle + size.height * 0.16f, middle * 1.16f, 0.62f)
        drawGlow(warmth, middle, middle, middle * 2.1f, glow * 0.9f)
    }

    fun wax(scope: DrawScope) = with(scope) {
        drawPath(drop, body)
        clipPath(drop) {
            drawPath(drop, edge, 0.46f, rim)
            drawRect(foot)
            drawRect(shine)
        }
    }
}

/** A drop of sealing wax with a [seal] in it. [heat] is how warm it is under a finger, 0..1: cold it lies small, warm it spreads and glows. */
@Composable
internal fun Wax(seal: String, modifier: Modifier = Modifier, size: Dp = 54.dp, heat: () -> Float = { 1f }, glow: () -> Float = { 0f }) {
    val colors = glassColors
    val density = LocalDensity.current
    Box(
        modifier.size(size).clearAndSetSemantics { }
            .graphicsLayer {
                val warm = heat()
                scaleX = 0.7f + warm * 0.3f
                scaleY = scaleX
            }
            .drawWithCache {
                val painter = WaxPainter(colors, this.size)
                onDrawBehind { painter.shade(this, glow()); painter.wax(this) }
            },
        Alignment.Center,
    ) {
        val letter = with(density) { (size * 0.42f).toSp() }
        val pressed = type.title3.copy(fontSize = letter, lineHeight = letter, shadow = Shadow(colors.waxInk.copy(alpha = 0.34f), Offset(0f, 1.2f * density.density), 0.6f))
        // Pressed in, not printed on: dark above, a thin light below.
        Text(seal, Modifier.graphicsLayer { translationY = -1.dp.toPx() }, color = colors.wax2, style = pressed.copy(shadow = null), maxLines = 1)
        Text(seal, Modifier.graphicsLayer { alpha = 0.34f + 0.60f * heat() }, color = colors.waxInk.copy(alpha = 0.80f), style = pressed, maxLines = 1)
    }
}

/** What is left of it on a letter that has been opened. */
@Composable
internal fun BrokenWax(modifier: Modifier = Modifier, size: Dp = 54.dp) {
    val colors = glassColors
    Spacer(modifier.size(size).drawWithCache {
        val painter = WaxPainter(colors, this.size)
        val (w, h) = this.size
        val piece = Path().apply {
            moveTo(-w, -h)
            lineTo(w * 0.62f, -h)
            for ((x, y) in listOf(0.62f to 0.12f, 0.80f to 0.30f, 0.60f to 0.46f, 0.72f to 0.62f, 0.56f to 0.78f, 0.66f to 1.2f)) lineTo(w * x, h * y)
            lineTo(-w, h * 1.2f)
            close()
        }
        onDrawBehind { clipPath(piece) { painter.wax(this) } }
    })
}

/** Warm enough to take. */
private const val Warm = 0.93f

/** Without movement the time alone has to say that it was meant. */
private const val HeldMs = 650L

/**
 * Sealing wax. Held until it is warm it takes, let go before that it cools again. One can feel it
 * grow warm.
 *
 * @param may false if there is nothing to seal yet; then it stays cold.
 * @param isTaken it has been sealed: the wax stays warm and does nothing any more.
 */
@Composable
internal fun WaxKey(seal: String, isTaken: Boolean, may: () -> Boolean, onHot: (Boolean) -> Unit, onTaken: () -> Unit, modifier: Modifier = Modifier) {
    val heat = remember { Animatable(0f) }
    val squeeze = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val haptics = rememberLivingGlassHaptics()
    val isReduced = LocalReducedMotion.current
    val mayNow by rememberUpdatedState(may)
    val hot by rememberUpdatedState(onHot)
    val taken by rememberUpdatedState(onTaken)
    fun take() {
        haptics.heavyClick()
        scope.launch {
            squeeze.animateTo(0.84f, tween(110))
            squeeze.animateTo(1f, LivingMotion.Release)
        }
        taken()
    }
    // What did not work lets the wax grow cold.
    LaunchedEffect(isTaken) { if (!isTaken) heat.animateTo(0f, HeatSpring) }
    Box(
        modifier.size(84.dp)
            .pointerInput(isTaken, isReduced) {
                if (isTaken) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown().consume()
                    if (!mayNow()) return@awaitEachGesture
                    hot(true)
                    haptics.lowTick()
                    var isWarm = false
                    val warming = scope.launch {
                        var felt = 0.3f
                        heat.animateTo(1f, HeatSpring) {
                            if (value > felt) { haptics.lowTick(); felt += 0.25f }
                            if (value > Warm && !isWarm && !isReduced) { isWarm = true; take() }
                        }
                    }
                    if (isReduced) isWarm = withTimeoutOrNull(HeldMs) { heldInside() } == null else heldInside()
                    if (isWarm) { if (isReduced) take() } else {
                        warming.cancel()
                        hot(false)
                        scope.launch { heat.animateTo(0f, HeatSpring) }
                    }
                }
            }
            .semantics {
                role = Role.Button
                contentDescription = "按住，把信封上"
                onClick("封上") { if (!isTaken && mayNow()) taken(); true }
            },
        Alignment.Center,
    ) {
        Wax(seal, Modifier.graphicsLayer { scaleX = squeeze.value; scaleY = squeeze.value }, 62.dp, { heat.value.coerceIn(0f, 1f) }, { smoothBetween(0.05f, 1f, heat.value) })
    }
}

private val HeatSpring = LivingMotion.springOf(46f, 13.5f)

/** Returns when the finger is lifted or leaves the wax. Meanwhile nothing below it moves. */
private suspend fun AwaitPointerEventScope.heldInside() {
    while (true) {
        val change = awaitPointerEvent().changes.first()
        if (!change.pressed || change.isOutOfBounds(size, extendedTouchPadding)) return
        change.consume()
    }
}

/** Never quite round: 47% 53% 50% 50% / 52% 48% 53% 47%. */
private fun waxDrop(size: Size): Path {
    val (w, h) = size
    fun corner(share: Float, of: Float) = share * of
    val k = 0.5523f
    return Path().apply {
        val tl = Offset(corner(0.47f, w), corner(0.52f, h))
        val tr = Offset(corner(0.53f, w), corner(0.48f, h))
        val br = Offset(corner(0.50f, w), corner(0.53f, h))
        val bl = Offset(corner(0.50f, w), corner(0.47f, h))
        moveTo(tl.x, 0f)
        lineTo(w - tr.x, 0f)
        cubicTo(w - tr.x * (1 - k), 0f, w, tr.y * (1 - k), w, tr.y)
        lineTo(w, h - br.y)
        cubicTo(w, h - br.y * (1 - k), w - br.x * (1 - k), h, w - br.x, h)
        lineTo(bl.x, h)
        cubicTo(bl.x * (1 - k), h, 0f, h - bl.y * (1 - k), 0f, h - bl.y)
        lineTo(0f, tl.y)
        cubicTo(0f, tl.y * (1 - k), tl.x * (1 - k), 0f, tl.x, 0f)
        close()
    }
}
