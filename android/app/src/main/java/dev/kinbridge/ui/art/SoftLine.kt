package dev.kinbridge.ui.art

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.withNumerals
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.delay

/** One moment of a day: its hour (0..24), how high it stands (0..1) and, for a finger that rests there, what it was like. */
@Immutable
data class SoftPoint(val hour: Float, val value: Float, val words: String = "")

private const val LingerMs = 1800L

/**
 * The ups and downs of a day as one soft line, lit where it ends. A finger laid on it reads the
 * nearest moment; its words stand above the line while it does and a little longer.
 *
 * @param about what the line is about, for those who listen instead.
 */
@Composable
fun SoftLine(
    points: List<SoftPoint>,
    about: String,
    modifier: Modifier = Modifier,
    usual: Float? = null,
    height: Dp = 64.dp,
    onRead: (SoftPoint?) -> Unit = {},
) {
    if (points.size < 2) return
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val haptics = rememberLivingGlassHaptics()
    val tell by rememberUpdatedState(onRead)
    var chosen by remember(points) { mutableIntStateOf(-1) }
    var said by remember(points) { mutableStateOf("") }
    var isHeld by remember { mutableStateOf(false) }
    val place = remember(points) { Animatable(points.last().hour) }
    val shown = animateFloatAsState(if (chosen >= 0) 1f else 0f, movesBy(tween(160)), label = "reading")
    val glide = movesBy(LivingMotion.Glide)

    fun choose(index: Int) {
        if (index == chosen) return
        chosen = index
        val point = points.getOrNull(index)
        if (point != null) {
            haptics.tick()
            said = "${clockWords(point.hour)}  ${point.words}".trimEnd()
        }
        tell(point)
    }
    LaunchedEffect(chosen) { place.animateTo((points.getOrNull(chosen) ?: points.last()).hour, glide) }
    LaunchedEffect(isHeld, chosen) {
        if (isHeld || chosen < 0) return@LaunchedEffect
        delay(LingerMs)
        choose(-1)
    }

    val line = remember(points) { DayLine(points) }
    Column(modifier.fillMaxWidth().semantics {
        contentDescription = about
        points.getOrNull(if (chosen < 0) points.lastIndex else chosen)?.let { stateDescription = "${clockWords(it.hour)} ${it.words}" }
    }) {
        Box(Modifier.fillMaxWidth().height(20.dp)) {
            Text(
                said, Modifier.standsAbove { line.share(place.value) }.graphicsLayer { alpha = shown.value },
                colors.ink2, style = type.label.withNumerals(), maxLines = 1,
            )
        }
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(height)
                .pointerInput(points) {
                    awaitEachGesture {
                        isHeld = true
                        val stays = readAlong(awaitFirstDown()) { choose(line.nearest(lineShare(it / density, size.width / density))) }
                        isHeld = false
                        if (!stays) choose(-1)
                    }
                }
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    val painter = SoftLinePainter(colors, line, usual, size.width / density, size.height / density)
                    onDrawBehind { painter.paint(this, line.share(place.value), shown.value) }
                },
        )
    }
}

/** The line keeps this far from both sides, so that the light at its end is whole. In dp. */
internal const val SoftLineInset = 12f

internal fun lineShare(x: Float, width: Float): Float = ((x - SoftLineInset) / (width - 2f * SoftLineInset)).coerceIn(0f, 1f)

/** Centred above that share of the line, but never over the edge. */
private fun Modifier.standsAbove(share: () -> Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0))
    val inset = SoftLineInset * density
    layout(constraints.maxWidth, placeable.height) {
        val free = (constraints.maxWidth - placeable.width).coerceAtLeast(0)
        val x = inset + share() * (constraints.maxWidth - 2f * inset)
        placeable.place((x - placeable.width / 2f).toInt().coerceIn(0, free), 0)
    }
}

internal fun clockWords(hour: Float): String {
    val minute = (hour * 60f + 0.5f).toInt().coerceIn(0, 1439)
    return "%02d:%02d".format(minute / 60, minute % 60)
}

/** Points in time order on a line that never overshoots them: what was calm between two moments stays calm. */
internal class DayLine(points: List<SoftPoint>) {
    private val sorted = points.sortedBy { it.hour }
    private val from = sorted.first().hour
    private val length = (sorted.last().hour - from).coerceAtLeast(0.01f)
    val shares = FloatArray(sorted.size) { (sorted[it].hour - from) / length }
    val values = FloatArray(sorted.size) { sorted[it].value.coerceIn(0f, 1f) }
    private val slopes = calmSlopes(shares, values)

    fun share(hour: Float): Float = ((hour - from) / length).coerceIn(0f, 1f)

    fun nearest(share: Float): Int {
        var best = 0
        for (i in shares.indices) if (abs(shares[i] - share) < abs(shares[best] - share)) best = i
        return best
    }

    fun at(share: Float): Float {
        var i = 0
        while (i < shares.size - 2 && shares[i + 1] < share) i++
        val step = (shares[i + 1] - shares[i]).coerceAtLeast(1e-5f)
        val t = ((share - shares[i]) / step).coerceIn(0f, 1f)
        val t2 = t * t
        val t3 = t2 * t
        return (2f * t3 - 3f * t2 + 1f) * values[i] + (t3 - 2f * t2 + t) * step * slopes[i] +
            (-2f * t3 + 3f * t2) * values[i + 1] + (t3 - t2) * step * slopes[i + 1]
    }
}

/** Slopes for a cubic that keeps to the values between any two points (Fritsch and Carlson). */
internal fun calmSlopes(x: FloatArray, y: FloatArray): FloatArray {
    val rise = FloatArray(x.size - 1) { (y[it + 1] - y[it]) / (x[it + 1] - x[it]).coerceAtLeast(1e-5f) }
    val slopes = FloatArray(x.size) {
        when {
            it == 0 -> rise.first()
            it == x.lastIndex -> rise.last()
            rise[it - 1] * rise[it] <= 0f -> 0f
            else -> (rise[it - 1] + rise[it]) / 2f
        }
    }
    for (i in rise.indices) {
        if (rise[i] == 0f) {
            slopes[i] = 0f
            slopes[i + 1] = 0f
            continue
        }
        val a = slopes[i] / rise[i]
        val b = slopes[i + 1] / rise[i]
        val far = hypot(a, b)
        if (far > 3f) {
            slopes[i] = 3f * a / far * rise[i]
            slopes[i + 1] = 3f * b / far * rise[i]
        }
    }
    return slopes
}

internal class SoftLinePainter(
    private val colors: LivingGlassColors, private val line: DayLine, private val usual: Float?,
    private val width: Float, private val height: Float,
) {
    private val left = SoftLineInset
    private val span = width - 2f * SoftLineInset
    private val top = 9f
    private val bottom = height - 9f
    private val curve = Path()
    private val ground = Path()
    private val light = MovableLight.straight(
        0.00f to colors.depth.copy(alpha = 0f), 0.10f to colors.depth, 0.62f to colors.lum, 1.00f to colors.spec,
    ).along(left, 0f, left + span, 0f)
    private val below = MovableLight.straight(
        0f to colors.lum.copy(alpha = 0.20f), 1f to colors.lum.copy(alpha = 0f),
    ).along(0f, top, 0f, height)
    private val sides = MovableLight.straight(
        0f to Color.Transparent, 0.14f to Color.Black, 0.86f to Color.Black, 1f to Color.Transparent,
    ).along(left, 0f, left + span, 0f)
    private val glow = Glow(colors.lum)
    private val wide = Stroke(10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val soft = Stroke(4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val core = Stroke(1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)

    init {
        for (i in 0..Steps) {
            val share = i / Steps.toFloat()
            val x = left + share * span
            val y = heightOf(line.at(share))
            if (i == 0) {
                curve.moveTo(x, y)
                ground.moveTo(x, height)
            } else curve.lineTo(x, y)
            ground.lineTo(x, y)
        }
        ground.lineTo(left + span, height)
        ground.close()
    }

    private fun heightOf(value: Float): Float = bottom - value * (bottom - top)

    fun paint(scope: DrawScope, at: Float, reading: Float) = with(scope) {
        inDp { _, _ ->
            drawPath(ground, below)
            drawRect(sides, Offset.Zero, Size(width, height), blendMode = BlendMode.DstIn)
            if (usual != null) {
                val y = heightOf(usual)
                var x = 6f
                while (x < width) {
                    drawCircle(colors.ink3.copy(alpha = 0.42f), 0.6f, Offset(x, y))
                    x += 6f
                }
            }
            drawPath(curve, light, 0.09f, wide, blendMode = BlendMode.Plus)
            drawPath(curve, light, 0.20f, soft, blendMode = BlendMode.Plus)
            drawPath(curve, light, 0.95f, core)
            // Resting, the light sits at the end of the line; read, it goes where the finger is.
            val x = left + at * span
            val y = heightOf(line.at(at))
            if (reading > 0f) {
                drawLine(colors.spec.copy(alpha = 0.34f * reading), Offset(x, 0f), Offset(x, height), 1f)
            }
            drawGlow(glow, x, y, 13f + 3f * reading, 0.8f)
            drawCircle(colors.spec, 2.6f + 1.2f * reading, Offset(x, y))
        }
    }

    private companion object {
        const val Steps = 96
    }
}
