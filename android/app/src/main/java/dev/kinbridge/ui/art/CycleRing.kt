package dev.kinbridge.ui.art

import android.graphics.ComposeShader
import android.graphics.PorterDuff
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SweepGradientShader
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalPlaceNow
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.withNumerals
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** oklch(.60 .13 14) */
private val Garnet = Color(0xFFC15C68)

/** The light of the days themselves: garnet with the light of the place in it, dimmer at night. Never a warning. */
internal fun garnet(colors: LivingGlassColors, daylight: Float): Color =
    mix(mix(Garnet, colors.lum, 0.30f), colors.void, 0.26f * (1f - daylight))

/** The day under a finger, for a ring of [length] days; [dx], [dy] from its middle. The first day begins at the top. */
internal fun dayAt(dx: Float, dy: Float, length: Int): Float {
    val turn = atan2(dx, -dy) / (2f * PI.toFloat())
    return 1f + (if (turn < 0f) turn + 1f else turn) * length
}

/** Where day [day] begins, in degrees from the top. The day after the last stands at the top again. */
internal fun turnOf(day: Float, length: Int): Float = (day - 1f) / length * 360f

/**
 * A period, or anything else that comes round again, as a ring of glass with one light on it: today.
 *
 * The light can be turned to the day it really was; [onTurn] tells the day while the finger moves,
 * [onTurned] once when it lets go. Left out, the ring only shows.
 *
 * @param day today, counted from the first day, which is 1. Past [length] the ring is full and the light waits at the top.
 * @param length how many days one round usually takes.
 * @param flow how many days from the first it lasts; they are garnet. 0 for whatever is not a period.
 * @param likely on which days it will probably come again, counted like [day]; they may lie past [length].
 */
@Composable
fun CycleRing(
    day: Int, length: Int, note: String, about: String, modifier: Modifier = Modifier, size: Dp = 132.dp,
    flow: Int = 0, likely: IntRange? = null, figure: String = day.toString(),
    onTurn: ((Int) -> Unit)? = null, onTurned: ((Int) -> Unit)? = null,
) {
    val colors = LivingGlassTheme.colors
    val daylight = LocalPlaceNow.current.daylight
    val scope = rememberCoroutineScope()
    val glide = movesBy(LivingMotion.springOf(210f, 25f, 0.01f))
    val hand = remember(length) { CycleHand(length, day, scope) }
    LaunchedEffect(hand, day) { hand.goTo(day, glide) }
    val bead = animateFloatAsState(if (hand.isHeld) 1.2f else 1f, movesBy(LivingMotion.Lens), label = "bead")
    val painter = remember(colors, daylight, size) { CyclePainter(colors, garnet(colors, daylight), size.value) }
    Box(
        modifier
            .size(size)
            .then(if (onTurn == null && onTurned == null) Modifier else Modifier.turnsBy(hand, day, glide, { onTurn?.invoke(it) }, { onTurned?.invoke(it) }))
            .clearAndSetSemantics {
                contentDescription = about
                stateDescription = "$figure，$note"
                if (onTurned != null) {
                    progressBarRangeInfo = ProgressBarRangeInfo(day.coerceAtMost(length).toFloat(), 1f..length.toFloat(), length - 2)
                    setProgress { onTurned(it.roundToInt().coerceIn(1, length)); true }
                }
            },
        Alignment.Center,
    ) {
        Spacer(Modifier.matchParentSize().drawBehind { painter.paint(this, hand.at.value, length, flow, likely, bead.value) })
        Inside(figure, note) { sin(turnOf(hand.at.value, length) / 180f * PI.toFloat()) }
    }
}

/**
 * The ring does not grow with the letters, so inside it they grow only a little; the sentence beside it
 * says the same. [side] is where the light stands, -1 left, 1 right: the note makes room for it.
 */
@Composable
private fun Inside(figure: String, note: String, side: () -> Float) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val density = LocalDensity.current
    fun size(of: Float) = with(density) { (of * fontScale.coerceAtMost(1.1f)).dp.toSp() }
    // A little above the middle: below, the light passes close by the words.
    Column(Modifier.offset(y = (-5).dp), Arrangement.spacedBy(1.dp), Alignment.CenterHorizontally) {
        Text(figure, color = colors.ink, style = type.numeralL.withNumerals().copy(fontSize = size(39f), lineHeight = size(39f)), maxLines = 1)
        Text(
            note, Modifier.offset { IntOffset((side() * -5.dp.toPx()).roundToInt(), 0) }, colors.ink2,
            style = type.small.copy(fontSize = size(11f), lineHeight = size(14f)), maxLines = 1,
        )
    }
}

/** The light on the ring, and the finger that turns it. */
@Stable
private class CycleHand(val length: Int, day: Int, private val scope: CoroutineScope) {
    val at = Animatable(resting(day), 0.01f)
    var isHeld by mutableStateOf(false)
        private set
    private var last = 0f
    private var chosen = 0

    private fun resting(day: Int): Float = day.coerceIn(1, length + 1).toFloat()

    suspend fun goTo(day: Int, glide: AnimationSpec<Float>) {
        if (!isHeld) at.animateTo(resting(day), glide)
    }

    fun take(from: Float, today: Int) {
        last = from
        chosen = today
        isHeld = true
    }

    /** The day it came to, when that is another than before. */
    fun follow(next: Float): Int? {
        // It does not jump over the seam at the top, unless it waited there.
        if (abs(next - last) > length / 2f && at.value <= length + 0.5f) return null
        last = next
        scope.launch { at.snapTo(next) }
        val whole = next.roundToInt().coerceIn(1, length)
        if (whole == chosen) return null
        chosen = whole
        return whole
    }

    fun letGo(glide: AnimationSpec<Float>): Int {
        isHeld = false
        scope.launch { at.animateTo(resting(chosen), glide) }
        return chosen
    }

    fun isUnder(day: Float): Boolean {
        val far = abs(day - at.value) % length
        return minOf(far, length - far) < length * 0.09f
    }
}

@Composable
private fun Modifier.turnsBy(hand: CycleHand, day: Int, glide: AnimationSpec<Float>, onTurn: (Int) -> Unit, onTurned: (Int) -> Unit): Modifier {
    val haptics = rememberLivingGlassHaptics()
    val today by rememberUpdatedState(day)
    val turn by rememberUpdatedState(onTurn)
    val turned by rememberUpdatedState(onTurned)
    return pointerInput(hand, glide) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val middle = size.width / 2f
            fun dayUnder(p: Offset) = dayAt(p.x - middle, p.y - middle, hand.length)
            if (hypot(down.position.x - middle, down.position.y - middle) < middle * 0.54f) return@awaitEachGesture
            // A finger may only be on its way down the page; the light itself belongs to it at once.
            if (hand.isUnder(dayUnder(down.position))) down.consume() else if (touchOf(down) != Touch.DRAG) return@awaitEachGesture
            hand.take(dayUnder(down.position), today)
            haptics.lowTick()
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                change.consume()
                hand.follow(dayUnder(change.position))?.let {
                    haptics.tick()
                    turn(it)
                }
            }
            val chosen = hand.letGo(glide)
            if (chosen != today) turned(chosen)
        }
    }
}

internal class CyclePainter(private val colors: LivingGlassColors, private val garnet: Color, private val side: Float) {
    private val radius = side / 2f
    private val middle = Offset(radius, radius)
    private val thick = side * 0.075f
    private val tubeRadius = radius - 9f - thick / 2f
    private val corner = Offset(radius - tubeRadius, radius - tubeRadius)
    private val square = Size(tubeRadius * 2f, tubeRadius * 2f)
    private val tube = Stroke(thick)
    private val hair = Stroke(1f)

    private val well = colors.void.copy(alpha = 0.30f)
    private val top = fading(colors.spec.copy(alpha = 0.22f)).around(side * 0.38f, side * 0.26f, side * 0.44f, side * 0.26f)
    private val floor = fading(colors.lum.copy(alpha = 0.26f)).around(side * 0.54f, side * 0.92f, side * 0.60f, side * 0.34f)
    private val bead = MovableLight.round(0f to colors.spec, 0.30f to colors.spec, 1f to mix(colors.spec, colors.lum, 0.60f))
    private val glow = Glow(colors.lum)
    private val lived = Kept<ShaderBrush>()
    private val halo = Kept<ShaderBrush>()

    fun paint(scope: DrawScope, day: Float, length: Int, flow: Int, likely: IntRange?, size: Float) = with(scope) {
        inDp { _, _ ->
            drawCircle(well, radius, middle)
            drawCircle(top, radius, middle)
            drawCircle(floor, radius, middle)
            drawCircle(colors.spec.copy(alpha = 0.22f), radius - 0.5f, middle, style = hair)
            if (likely != null) {
                val expected = turnOf((likely.first + likely.last) / 2f, length)
                val reach = ((likely.last - likely.first + 1) * 180f / length).coerceAtLeast(LeastGlow)
                likelyDays(expected - reach, expected + reach)
            }
            drawCircle(colors.spec.copy(alpha = 0.09f), tubeRadius, middle, style = tube)

            val turn = turnOf(day, length).coerceIn(0f, 360f)
            val garnetTo = turnOf(flow + 1f, length).coerceAtMost(360f)
            if (garnetTo > turn) arc(garnet.copy(alpha = 0.36f), turn, garnetTo)
            if (turn > 0.5f) {
                val light = lived.of(turn, garnetTo) { sweep(livedStops(turn, garnetTo)) }
                rotate(-90f, middle) { drawArc(light, 0f, turn, false, corner, square, style = tube) }
            }
            light(turn, size)
        }
    }

    /** From the first day to today it grows brighter; the days themselves are garnet. */
    private fun livedStops(turn: Float, garnetTo: Float): List<Pair<Float, Color>> {
        val bright = (turn - 7f).coerceAtLeast(turn * 0.5f)
        fun ofThePlace(at: Float) = mix(colors.depth.copy(alpha = 0.70f), colors.lum, (at / bright).coerceAtMost(1f))
        if (garnetTo <= 0f) return listOf(0f to ofThePlace(0f), bright to colors.lum, turn to colors.spec)
        if (garnetTo >= turn) return listOf(0f to garnet.copy(alpha = 0.80f), turn to mix(garnet, colors.spec, 0.30f))
        val fades = (garnetTo + 9f).coerceAtMost(turn)
        val stops = mutableListOf(0f to garnet.copy(alpha = 0.80f), garnetTo - 4f to garnet, fades to ofThePlace(fades))
        if (bright > fades) stops += bright to colors.lum
        if (turn > fades) stops += turn to colors.spec
        return stops
    }

    /** A soft brightness on the outside of the tube, without an edge that would promise a day. */
    private fun DrawScope.likelyDays(from: Float, to: Float) {
        val reach = thick * 2.2f
        val inner = tubeRadius - thick / 2f
        val brush = halo.of(from, to) {
            val span = to - from
            val along = SweepGradientShader(
                middle, listOf(colors.spec.copy(alpha = 0f), colors.spec, colors.spec, colors.spec.copy(alpha = 0f)),
                listOf(0f, span * 0.30f / 360f, span * 0.70f / 360f, span / 360f),
            )
            val across = RadialGradientShader(
                middle, inner + reach, listOf(Color.Transparent, Color.Black, Color.Black, Color.Transparent),
                listOf(inner / (inner + reach), (inner + thick * 0.7f) / (inner + reach), (inner + thick * 1.05f) / (inner + reach), 1f),
            )
            ShaderBrush(ComposeShader(along, across, PorterDuff.Mode.DST_IN))
        }
        rotate(from - 90f, middle) { drawCircle(brush, inner + reach, middle, alpha = 0.55f) }
    }

    private fun DrawScope.arc(colour: Color, from: Float, to: Float) = drawArc(colour, from - 90f, to - from, false, corner, square, style = tube)

    private fun DrawScope.light(turn: Float, size: Float) {
        val angle = (turn - 90f) / 180f * PI.toFloat()
        val x = radius + cos(angle) * tubeRadius
        val y = radius + sin(angle) * tubeRadius
        val reach = side * (LightShare / 2f) * size
        drawGlow(glow, x, y, reach + 14f, 0.62f)
        drawCircle(colors.void.copy(alpha = 0.5f), reach + 0.4f, Offset(x, y))
        drawCircle(bead.around(x - reach * 0.24f, y - reach * 0.40f, reach * 1.7f), reach, Offset(x, y))
    }

    private fun sweep(stops: List<Pair<Float, Color>>) =
        ShaderBrush(SweepGradientShader(middle, stops.map { it.second }, stops.map { it.first / 360f }))

    private fun fading(colour: Color) = MovableLight.round(0f to colour, 1f to colour.copy(alpha = 0f))

    private companion object {
        /** 26 on a ring of 132. */
        const val LightShare = 0.197f

        /** Shorter than this to either side, in degrees, the glow would look like a block. */
        const val LeastGlow = 24f
    }
}

/** Something made for two numbers, and made again only when one of them changes. */
private class Kept<T : Any> {
    private var first = Float.NaN
    private var second = Float.NaN
    private var made: T? = null

    fun of(first: Float, second: Float, make: () -> T): T {
        val kept = made
        if (kept != null && this.first == first && this.second == second) return kept
        this.first = first
        this.second = second
        return make().also { made = it }
    }
}
