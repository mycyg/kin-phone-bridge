package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private const val Every = 6
private val Graph = 64.dp
private val Months = 20.dp

/** So near a day with a name catches the finger. */
private const val Catch = 3

/** A year of light from [today] on: how long each day is. The heights are shares of the graph, 0 at its top. */
private class LightLine(today: LocalDate, latitude: Double) {
    private val hours = DoubleArray(YearAhead / Every + 2) { daylightOn(today.plusDays(it.toLong() * Every), latitude) }
    private val low = hours.min()
    private val span = max(1.5, hours.max() - low)

    /** The first of each month, so many days ahead. */
    val months: List<Pair<Int, Int>> = (6 until YearAhead - 4).mapNotNull { day -> today.plusDays(day.toLong()).takeIf { it.dayOfMonth == 1 }?.let { day to it.monthValue } }

    fun height(day: Float): Float {
        val at = (day / Every).coerceIn(0f, hours.size - 1.001f)
        val i = at.toInt()
        val light = hours[i] + (hours[i + 1] - hours[i]) * (at - i)
        return (1f - 0.12f - ((light - low) / span).toFloat() * 0.70f)
    }
}

/**
 * How light the days ahead are, and a bead on the day that is meant. With [onChange] the bead can be
 * drawn to another day; the days with a name lie on the line and catch it.
 *
 * @param ahead days from today.
 * @param says the day in words, for somebody who hears it.
 */
@Composable
internal fun YearOfLight(
    today: LocalDate, latitude: Double, ahead: Int, modifier: Modifier = Modifier, named: ImmutableList<NamedDay> = persistentListOf(), says: String = "",
    onChange: ((Int) -> Unit)? = null,
) {
    val colors = glassColors
    val measurer = rememberTextMeasurer()
    val small = type.micro.copy(color = colors.ink3)
    val line = remember(today, latitude) { LightLine(today, latitude) }
    var isHeld by remember { mutableStateOf(false) }
    val at = animateFloatAsState(ahead.toFloat(), movesBy(LivingMotion.springOf(620f, 40f)), label = "day")
    val swell = animateFloatAsState(if (isHeld) 1f else 0f, movesBy(LivingMotion.Lens), label = "held")
    val change by rememberUpdatedState(onChange)
    val haptics = rememberLivingGlassHaptics()
    val now by rememberUpdatedState(ahead)
    fun turnTo(share: Float) {
        val wanted = (share * YearAhead).roundToInt().coerceIn(1, YearAhead)
        val near = named.firstOrNull { abs(it.ahead - wanted) <= Catch }?.ahead ?: wanted
        if (near == now) return
        if (near != wanted || named.any { it.ahead == near }) haptics.tick()
        change?.invoke(near)
    }
    val hand = if (onChange == null) Modifier.clearAndSetSemantics { } else Modifier
        .pointerInput(named) { drawsTheDay({ isHeld = it }, ::turnTo) }
        .semantics {
            contentDescription = "拆封日期"
            stateDescription = says
            progressBarRangeInfo = ProgressBarRangeInfo(ahead.toFloat(), 1f..YearAhead.toFloat())
            setProgress { change?.invoke(it.roundToInt().coerceIn(1, YearAhead)); true }
        }
    Spacer(
        modifier.fillMaxWidth().height(Graph + Months).then(hand).drawWithCache {
            val high = Graph.toPx()
            val curve = Path().apply {
                for (day in 0..YearAhead step Every) {
                    val x = size.width * day / YearAhead
                    val y = line.height(day.toFloat()) * high
                    if (day == 0) moveTo(x, y) else lineTo(x, y)
                }
                lineTo(size.width, line.height(YearAhead.toFloat()) * high)
            }
            val body = Path().apply { addPath(curve); lineTo(size.width, high); lineTo(0f, high); close() }
            val light = Brush.verticalGradient(listOf(colors.lum.copy(alpha = 0.34f), colors.lum.copy(alpha = 0.10f)), endY = high)
            // Where the words are set large there is room for every second month.
            val names = line.months.map { (day, month) -> day to measurer.measure(month.toString(), small) }
                .let { all -> if (all.maxOf { it.second.size.width } + 5.dp.toPx() < size.width / 12) all else all.filterIndexed { i, _ -> i % 2 == 0 } }
            val glow = Glow(colors.spec)
            val edge = Stroke(1.4.dp.toPx())
            onDrawBehind {
                drawPath(body, light)
                drawPath(curve, colors.lum, 0.85f, edge)
                names.forEach { (day, name) -> drawText(name, topLeft = Offset(size.width * day / YearAhead - name.size.width / 2f, high + 4.dp.toPx())) }
                val dot = 5.dp.toPx()
                named.forEach { day ->
                    val place = Offset(size.width * day.ahead / YearAhead, line.height(day.ahead.toFloat()) * high)
                    rotate(45f, place) { drawRect(colors.spec, place - Offset(dot / 2f, dot / 2f), Size(dot, dot), 0.70f) }
                }
                val x = size.width * at.value / YearAhead
                val y = line.height(at.value) * high
                drawLine(colors.lum, Offset(x, y), Offset(x, high), 1.dp.toPx(), alpha = 0.7f)
                val bead = (if (onChange == null) 5f else 8f + 2f * swell.value).dp.toPx()
                drawGlow(glow, x, y, bead * 3f, 0.42f)
                drawCircle(colors.spec, bead, Offset(x, y))
            }
        },
    )
}

/** A tap says which day; drawn sideways the bead stays under the finger. Up and down still moves the page. */
private suspend fun PointerInputScope.drawsTheDay(hold: (Boolean) -> Unit, turnTo: (Float) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    val drawn = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
    if (drawn == null) {
        // Not drawn anywhere: it was a tap, if the finger simply went up again.
        currentEvent.changes.firstOrNull { it.id == down.id }?.takeIf { !it.pressed && !it.isConsumed }?.let { it.consume(); turnTo(it.position.x / size.width) }
        return@awaitEachGesture
    }
    hold(true)
    turnTo(drawn.position.x / size.width)
    horizontalDrag(drawn.id) { it.consume(); turnTo(it.position.x / size.width) }
    hold(false)
}
