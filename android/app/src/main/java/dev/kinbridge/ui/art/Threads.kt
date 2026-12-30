package dev.kinbridge.ui.art

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.LocalRimAngle
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme

/** One of those who answered: a thread that hangs down through all the points. */
@Immutable
data class Strand(val name: String, val sign: HelperSign)

/** One point, in a few words, and who of the strands says so. */
@Immutable
data class Tie(val id: String, val words: String, val by: List<Int>, val note: String? = null)

// The measures of the narrow loom, in dp.
private const val Step = 34f
private const val WarpAt = 15f
private const val KnotAt = 12f
private const val KnotSize = 24f
private val RowHeight = 66.dp

private val WarpEase = CubicBezierEasing(0.5f, 0f, 0.2f, 1f)
private val ThreadEase = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

/** How far one part of the loom is drawn, [now] milliseconds after the first. */
internal fun drawn(now: Float, delay: Float, takes: Float): Float = ((now - delay) / takes).coerceIn(0f, 1f)

internal fun tieDelay(row: Int): Float = 240f + row * 190f

/** The knots of a row appear one after the other from the side of the sun. */
internal fun knotDelay(row: Int, strand: Int, strands: Int, fromLeft: Boolean): Float =
    tieDelay(row) + 40f + (if (fromLeft) strand else strands - 1 - strand) * 170f

internal fun loomTakes(rows: Int, strands: Int): Float = tieDelay(rows - 1) + 40f + (strands - 1) * 170f + 320f

/** The strand under a finger [x] dp from the left, or null beside them. */
internal fun strandAt(x: Float, strands: Int): Int? = (x / Step).toInt().takeIf { x >= 0f && it < strands }

/**
 * Where answers meet: a thread for everyone who answered, a knot wherever one of them says a point,
 * and a line through those who agree. What only one of them says is a light of its own.
 *
 * A touch lights a point and leaves it lit, a finger that rests on it lights it for as long as it
 * rests. The words it stands for should light up with it, wherever they are.
 *
 * @param lit the id of the point that is lit.
 * @param onLight the point to light, or null for none.
 * @param onPick a knot was touched: the point and the strand it belongs to.
 * @param isFresh draw it in, thread by thread, the first time it is seen.
 */
@Composable
fun Threads(
    strands: List<Strand>, ties: List<Tie>, lit: String?, onLight: (String?) -> Unit,
    modifier: Modifier = Modifier, onPick: (Tie, Int) -> Unit = { _, _ -> }, rimAngleDeg: Float = LocalRimAngle.current, isFresh: Boolean = false,
) {
    if (strands.isEmpty() || ties.isEmpty()) return
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val reduced = LocalReducedMotion.current
    val measurer = rememberTextMeasurer()
    val whole = loomTakes(ties.size, strands.size)
    val clock = remember { Animatable(if (isFresh && !reduced) 0f else whole) }
    LaunchedEffect(whole) { clock.animateTo(whole, tween((whole - clock.value).toInt().coerceAtLeast(0), easing = LinearEasing)) }
    val fromLeft = lightWay(rimAngleDeg).x >= 0f
    val letterStyle = remember(type) { TextStyle(fontFamily = type.displayFamily) }
    val painter = remember(colors, strands, ties, measurer, fromLeft) {
        LoomPainter(colors, strands, ties, measurer, letterStyle, fromLeft)
    }
    Column(modifier.fillMaxWidth()) {
        ties.forEachIndexed { row, tie ->
            key(tie.id) {
                TieRow(tie, row, strands, painter, clock, lit, onLight, onPick)
            }
        }
    }
}

@Composable
private fun TieRow(
    tie: Tie, row: Int, strands: List<Strand>, painter: LoomPainter, clock: Animatable<Float, *>,
    lit: String?, onLight: (String?) -> Unit, onPick: (Tie, Int) -> Unit,
) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val haptics = rememberLivingGlassHaptics()
    val light by rememberUpdatedState(onLight)
    val pick by rememberUpdatedState(onPick)
    val isLit = lit == tie.id
    val litNow by rememberUpdatedState(isLit)
    val glow = animateFloatAsState(if (isLit) 1f else 0f, tween(170), label = "lit")
    val presence = animateFloatAsState(if (lit != null && !isLit) 0.46f else 1f, tween(170), label = "others")
    val who = tie.by.mapNotNull { strands.getOrNull(it)?.name }.joinToString("、")
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = RowHeight)
            .graphicsLayer { alpha = presence.value }
            .drawBehind { inDp { _, height -> painter.row(this, row, height, clock.value, glow.value) } }
            .pointerInput(tie, strands.size) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    when (touchOf(down)) {
                        Touch.TAP -> {
                            haptics.tick()
                            light(if (litNow) null else tie.id)
                            strandAt(down.position.x / density, strands.size)?.takeIf { it in tie.by }?.let { pick(tie, it) }
                        }
                        Touch.HOLD -> {
                            haptics.lowTick()
                            light(tie.id)
                            waitForUpOrCancellation()
                            light(null)
                        }
                        else -> Unit
                    }
                }
            }
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = listOfNotNull(tie.words, tie.note, who).joinToString("，")
                selected = isLit
                onClick("看看原话") { light(if (litNow) null else tie.id); true }
            },
    ) {
        Column(
            Modifier
                .padding(start = (Step * strands.size + 14f).dp, top = 2.dp, bottom = 12.dp)
                .graphicsLayer {
                    val shown = drawn(clock.value, tieDelay(row) + 130f, 260f)
                    alpha = shown
                    translationY = 8.dp.toPx() * (1f - ThreadEase.transform(shown))
                },
        ) {
            Text(tie.words, color = colors.ink, style = type.label)
            if (!tie.note.isNullOrBlank()) Text(tie.note, color = colors.ink3, style = type.small)
        }
    }
}

internal class LoomPainter(
    private val colors: LivingGlassColors, private val strands: List<Strand>, private val ties: List<Tie>,
    private val measurer: TextMeasurer?, private val letterStyle: TextStyle, private val fromLeft: Boolean,
) {
    private val lastKnot = IntArray(strands.size) { k -> ties.indexOfLast { k in it.by } }
    private val thread = MovableLight.straight(0f to colors.lum, 0.5f to colors.spec, 1f to colors.lum)
    private val glow = Glow(colors.lum)
    private val spot = MovableLight.round(0f to colors.spec.copy(alpha = 0.40f), 0.46f to colors.spec.copy(alpha = 0f), 1f to colors.spec.copy(alpha = 0f))
    private val glass = mix(colors.lum, colors.plane, 0.82f)
    private val hollow = mix(colors.depth, colors.plane, 0.80f)
    private val ring = Stroke(1.75f)
    private val thin = Stroke(1.25f)

    /** One row of the loom: the pieces of all threads that pass it, the line between those who agree, the knots. */
    fun row(scope: DrawScope, row: Int, height: Float, now: Float, lit: Float) = with(scope) {
        val tie = ties[row]
        for (k in strands.indices) warp(k, row, height, now)
        val far = tie.by.size > 2
        if (tie.by.size > 1) {
            val from = WarpAt + Step * tie.by.min()
            val to = WarpAt + Step * tie.by.max()
            val share = ThreadEase.transform(drawn(now, tieDelay(row), 460f))
            val start = if (fromLeft) from else to - (to - from) * share
            val end = start + (to - from) * share
            if (share > 0f) {
                val strength = if (far) 1f else 0.62f + 0.38f * lit
                if (far || lit > 0f) {
                    val spread = maxOf(0.45f * lit, if (far) 0.30f else 0f)
                    drawOval(glow.brush.around((start + end) / 2f, KnotAt, (end - start) / 2f + 14f, 11f), Offset(start - 14f, KnotAt - 11f), Size(end - start + 28f, 22f), spread)
                }
                drawRoundRect(thread.along(from, 0f, to, 0f), Offset(start, KnotAt - 0.75f), Size(end - start, 1.5f), CornerRadius(1f), strength)
            }
        }
        for (k in strands.indices) {
            val shown = drawn(now, knotDelay(row, k, strands.size, fromLeft), 320f)
            if (shown > 0f) knot(k, tie, shown, lit)
        }
    }

    private fun DrawScope.warp(k: Int, row: Int, height: Float, now: Float) {
        val x = WarpAt + Step * k - 0.5f
        val top = if (row == 0) KnotAt else 0f
        val bottom = if (row == ties.lastIndex) KnotAt else height
        // The whole thread falls at once: this row sees its own part of the fall.
        val fallen = WarpEase.transform(drawn(now, 120f + k * 60f, 620f)) * ties.size - row
        val end = top + (bottom - top) * fallen.coerceIn(0f, 1f)
        if (end <= top) return
        val own = strands[k].sign.line.copy(alpha = 0.66f)
        val rest = colors.ink.copy(alpha = 0.20f)
        val turn = if (row < lastKnot[k]) bottom else if (row == lastKnot[k]) KnotAt else top
        if (turn > top) drawLine(own, Offset(x, top), Offset(x, minOf(turn, end)), 1f)
        if (end > turn) drawLine(rest, Offset(x, maxOf(turn, top)), Offset(x, end), 1f)
    }

    private fun DrawScope.knot(k: Int, tie: Tie, shown: Float, lit: Float) {
        val middle = Offset(WarpAt + Step * k, KnotAt)
        val grown = 0.3f + 0.7f * overshoot(shown)
        val strength = (shown / 0.4f).coerceAtMost(1f)
        if (k !in tie.by) {
            drawCircle(hollow, 3.5f, middle, strength)
            drawCircle(colors.ink.copy(alpha = 0.46f), 4.1f, middle, strength, thin)
            return
        }
        if (tie.by.size == 1) drawGlow(glow, middle.x, middle.y, 25f, (0.34f + 0.4f * lit) * strength)
        scale(grown, middle) {
            val radius = KnotSize / 2f
            drawCircle(glass, radius, middle, strength)
            drawCircle(spot.around(middle.x - radius * 0.36f, middle.y - radius * 0.52f, KnotSize * 1.02f), radius, middle, strength)
            drawCircle(strands[k].sign.line, radius - ring.width / 2f, middle, strength, ring)
            val brand = strands[k].sign.brand
            if (brand != null) drawSign(brand, middle.x, middle.y, KnotSize * 0.54f, colors.ink, strength) else letter(k, middle, strength)
        }
    }

    private fun DrawScope.letter(k: Int, middle: Offset, strength: Float) {
        // Inside this scale one unit is one dp, so the letter is measured for a screen of density one.
        val text = letters[k] ?: return
        val half = Offset(text.size.width / 2f, text.size.height / 2f)
        drawText(text, colors.ink, middle - half, strength)
    }

    private val letters = strands.map { strand ->
        measurer?.measure(
            strand.sign.letter,
            letterStyle.copy(fontSize = 12.5.sp),
            density = Density(1f),
        )
    }
}

/** A little past the goal and back. */
internal fun overshoot(share: Float): Float {
    val t = share - 1f
    return 1f + t * t * (2.2f * t + 1.2f)
}
