package dev.kinbridge.ui.screens.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.art.readAlong
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import kotlin.math.abs

private val StripHeight = 34.dp
private val LensWide = 26.dp

/** A ribbon that carries the colours one can have, or null for the moment it takes to mix them. [colourAt] gets 0..1. */
@Composable
internal fun rememberRibbon(vararg about: Any?, stops: Int = 25, colourAt: (Float) -> Color): List<Color>? =
    rememberWorkedOut<List<Color>?>(null, *about) { List(stops) { colourAt(it / (stops - 1f)) } }

/**
 * One colour out of a ribbon of them: its name, what it is called where the lens stands, and the ribbon.
 *
 * @param word what the value is called; it is never shown as a number.
 * @param onLive under the finger; [onDone] once, when it is let go.
 */
@Composable
internal fun ColourStrip(
    name: String, value: Float, range: ClosedFloatingPointRange<Float>, word: String, ribbon: List<Color>?, onLive: (Float) -> Unit, onDone: (Float) -> Unit,
    modifier: Modifier = Modifier, after: (@Composable () -> Unit)? = null,
) {
    val haptics = rememberLivingGlassHaptics()
    val live by rememberUpdatedState(onLive)
    val done by rememberUpdatedState(onDone)
    val span = range.endInclusive - range.start
    var held by remember { mutableStateOf(false) }
    // Under the finger the lens is where the finger is; otherwise it slides to its value.
    val at = remember { Animatable((value - range.start) / span) }
    val slides = movesBy(LivingMotion.Lens)
    LaunchedEffect(value, held) { if (held) at.snapTo((value - range.start) / span) else at.animateTo((value - range.start) / span, slides) }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 34.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Words(name, Modifier.weight(1f), lineName)
            after?.invoke()
            Words(word, style = lineNote, color = glassColors.ink2, lines = 1)
        }
        Ribbon(
            { at.value }, held, ribbon,
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .semantics {
                    contentDescription = name
                    stateDescription = word
                    progressBarRangeInfo = ProgressBarRangeInfo(value, range)
                    setProgress {
                        done(it.coerceIn(range))
                        true
                    }
                }
                .pointerInput(range) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val half = LensWide.toPx() / 2f
                        val way = (size.width - 2f * half).coerceAtLeast(1f)
                        val lens = half + at.value * way
                        val grip = if (abs(down.position.x - lens) < LensWide.toPx()) lens - down.position.x else 0f
                        val before = range.start + at.targetValue * span
                        var last = before
                        held = true
                        val stays = readAlong(down) { x ->
                            last = range.start + ((x + grip - half) / way).coerceIn(0f, 1f) * span
                            live(last)
                        }
                        held = false
                        if (stays) {
                            haptics.tick()
                            done(last)
                        } else {
                            done(before)
                        }
                    }
                },
        )
    }
}

@Composable
private fun Ribbon(at: () -> Float, isHeld: Boolean, ribbon: List<Color>?, modifier: Modifier) {
    val colors = glassColors
    val grown = animateFloatAsState(if (isHeld) 1f else 0f, movesBy(LivingMotion.Lens), label = "grip")
    val there = animateFloatAsState(if (ribbon == null) 0f else 1f, movesBy(LivingMotion.Sheet), label = "ribbon")
    Spacer(
        modifier.drawWithCache {
            val high = StripHeight.toPx()
            val top = (size.height - high) / 2f
            val half = LensWide.toPx() / 2f
            val strip = Size(size.width, high)
            val round = CornerRadius(12.dp.toPx())
            // Half a lens at both ends: the colour under its middle is the colour one gets.
            val colours = ribbon?.let { Brush.horizontalGradient(it, startX = half, endX = size.width - half) }
            val gloss = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.26f), 0.16f to Color.White.copy(alpha = 0.10f), 0.5f to Color.White.copy(alpha = 0f), 1f to Color(0x330A0814),
                startY = top, endY = top + high,
            )
            val rim = Stroke(2.dp.toPx())
            val shade = Stroke(4.dp.toPx())
            onDrawBehind {
                drawRoundRect(colors.void, Offset(0f, top), strip, round, alpha = 0.28f)
                if (colours != null) drawRoundRect(colours, Offset(0f, top), strip, round, there.value.coerceIn(0f, 1f))
                drawRoundRect(gloss, Offset(0f, top), strip, round)
                val share = at()
                val x = half + share.coerceIn(0f, 1f) * (size.width - 2f * half)
                val tall = high / 2f + 5.dp.toPx() + grown.value * 2.dp.toPx()
                val wide = half + grown.value * 2.dp.toPx()
                val lens = Offset(x - wide, size.height / 2f - tall)
                val lensSize = Size(wide * 2f, tall * 2f)
                val corner = CornerRadius(wide)
                drawRoundRect(colors.void, lens, lensSize, corner, alpha = 0.30f, style = shade)
                ribbon?.let { drawRoundRect(colourOf(it, share), lens, lensSize, corner) }
                drawRoundRect(gloss, lens, lensSize, corner, alpha = 0.7f)
                drawRoundRect(Color.White, lens, lensSize, corner, alpha = 0.92f, style = rim)
            }
        },
    )
}

private fun colourOf(ribbon: List<Color>, share: Float): Color {
    val place = share.coerceIn(0f, 1f) * (ribbon.size - 1)
    val left = place.toInt().coerceAtMost(ribbon.size - 2)
    return mix(ribbon[left], ribbon[left + 1], place - left)
}
