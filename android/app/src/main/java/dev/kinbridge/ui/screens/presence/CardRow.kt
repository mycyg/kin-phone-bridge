package dev.kinbridge.ui.screens.presence

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.art.inDp
import dev.kinbridge.ui.art.smoothBetween
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.glass.rubber
import dev.kinbridge.ui.screens.glassColors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A flick of this speed (dp a second) goes on to the next card, however short it was. */
private const val Flick = 260f

/** Drawn this far (as a share of a card), the next one is meant, however slowly the finger let go. */
private const val Meant = 0.3f

/** From the side of the screen to the first card, and between two of them. */
private val Edge = 14.dp
private val Gap = 10.dp

/** One card and the edge of the next on a phone; on a tablet two and a look at the third. */
internal fun cardWidth(room: Dp): Dp = if (room < 600.dp) room - 74.dp else (room - 52.dp) / 2.24f

/** Where the row rests for each card: the first at its left, the last at its right, those between in the middle. */
internal fun restingPlaces(count: Int, width: Float, card: Float, gap: Float, edge: Float): FloatArray {
    val end = max(0f, edge * 2 + count * (card + gap) - gap - width)
    val holdsTwo = width - edge * 2 + gap + 1f >= 2 * (card + gap)
    return FloatArray(count) { i ->
        val start = i * (card + gap)
        (if (holdsTwo) start else edge + start + card / 2f - width / 2f).coerceIn(0f, end)
    }
}

/** Where the row of cards stands. The finger moves it directly and can catch it on its way. */
@Stable
internal class CardRowState(private val scope: CoroutineScope, private val count: Int, start: Int) {
    /** How far the row is drawn to the left, in px. */
    var x by mutableFloatStateOf(0f)
        private set
    var at by mutableIntStateOf(start)
        private set
    var isGliding by mutableStateOf(false)
        private set
    var isStill = false
    var density = 1f
    private var stops = FloatArray(count)
    private var card = 1f
    private var gap = 0f
    private var edge = 0f
    private var width = 1f
    private var pulled = 0f
    private var began = 0
    private var taken = 0f
    private var isHeld = false
    private var glide: Job? = null

    fun measure(newWidth: Float, newCard: Float, newGap: Float, newEdge: Float) {
        if (newWidth == width && newCard == card) return
        width = newWidth
        card = newCard
        gap = newGap
        edge = newEdge
        stops = restingPlaces(count, width, card, gap, edge)
        glide?.cancel()
        isGliding = false
        x = stops[at]
    }

    val most: Float get() = stops.last()

    fun leftOf(index: Int): Float = edge + index * (card + gap) - x

    /** How much of a card can be seen, 0..1. */
    fun seen(index: Int): Float {
        val left = leftOf(index)
        return ((min(left + card, width) - max(left, 0f)) / card).coerceIn(0f, 1f)
    }

    /** The finger has it. Told more than once for one hold: `draggable` may bring the first movement before the start. */
    fun take() {
        if (isHeld) return
        isHeld = true
        glide?.cancel()
        isGliding = false
        pulled = x
        taken = x
        began = nearest(x)
    }

    fun follow(by: Float) {
        take()
        pulled -= by
        x = when {
            pulled < 0f -> -rubber(-pulled, width * 0.5f)
            pulled > most -> most + rubber(pulled - most, width * 0.5f)
            else -> pulled
        }
    }

    /** The finger let go at [velocity] px a second. */
    fun letGo(velocity: Float) {
        isHeld = false
        val index = nearest(x - velocity * 0.15f)
        val onward = when {
            index != began -> 0
            abs(velocity) > Flick * density -> if (velocity < 0f) 1 else -1
            abs(x - taken) > card * Meant -> if (x > taken) 1 else -1
            else -> 0
        }
        go(index + onward, -velocity)
    }

    fun go(index: Int, velocity: Float = 0f) {
        at = index.coerceIn(0, count - 1)
        glide?.cancel()
        val spec: AnimationSpec<Float> = if (isStill) LivingMotion.hush() else Glide
        glide = scope.launch {
            isGliding = true
            animate(x, stops[at], if (isStill) 0f else velocity, spec) { value, _ -> x = value }
            isGliding = false
        }
    }

    private fun nearest(place: Float): Int = stops.indices.minBy { abs(stops[it] - place) }

    private companion object {
        val Glide = LivingMotion.springOf(190f, 25.5f, threshold = 0.4f)
    }
}

@Composable
internal fun rememberCardRow(count: Int): CardRowState {
    val scope = rememberCoroutineScope()
    val kept = rememberSaveable { intArrayOf(0) }
    val row = remember { CardRowState(scope, count, kept[0]) }
    kept[0] = row.at
    row.isStill = LocalReducedMotion.current
    return row
}

/**
 * The instruments in one row under the finger, the next one showing its edge. [names] are what the points below stand for; [cards]
 * draws one child for each of them.
 */
@Composable
internal fun CardRow(row: CardRowState, names: List<String>, height: Dp, modifier: Modifier = Modifier, cards: @Composable () -> Unit) {
    val haptics = rememberLivingGlassHaptics()
    fun choose(index: Int) {
        if (index != row.at) haptics.tick()
        row.go(index)
    }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Layout(
            cards,
            Modifier
                .fillMaxWidth()
                .height(height)
                .draggable(
                    rememberDraggableState { row.follow(it) }, Orientation.Horizontal, startDragImmediately = row.isGliding,
                    onDragStarted = { row.take() },
                    onDragStopped = { velocity ->
                        val before = row.at
                        row.letGo(velocity)
                        if (row.at != before) haptics.tick()
                    },
                )
                .semantics {
                    horizontalScrollAxisRange = ScrollAxisRange({ row.x }, { row.most })
                    scrollBy { by, _ ->
                        choose(if (by > 0f) row.at + 1 else row.at - 1)
                        true
                    }
                },
        ) { measurables, constraints ->
            row.density = density
            val room = constraints.maxWidth
            val card = cardWidth(room.toDp()).roundToPx()
            row.measure(room.toFloat(), card.toFloat(), Gap.toPx(), Edge.toPx())
            val placed = measurables.map { it.measure(Constraints.fixed(card, constraints.maxHeight)) }
            layout(room, constraints.maxHeight) { placed.forEachIndexed { i, one -> one.place(row.leftOf(i).roundToInt(), 0) } }
        }
        Points(row, names, ::choose)
    }
}

private val PointRoom = 26.dp

/** Hollow for what is elsewhere, a point of light for what lies here. */
@Composable
private fun Points(row: CardRowState, names: List<String>, onChoose: (Int) -> Unit) {
    val colors = glassColors
    val glow = remember(colors) { Glow(colors.lum) }
    val hollow = remember { Stroke(1.25f) }
    Box(Modifier.height(25.dp), Alignment.Center) {
        Canvas(
            Modifier
                .width(PointRoom * names.size)
                .requiredHeight(48.dp)
                .pointerInput(names) { detectTapGestures { onChoose((it.x / PointRoom.toPx()).toInt().coerceIn(names.indices)) } }
                .clearAndSetSemantics {
                    contentDescription = "四张卡片"
                    stateDescription = names[row.at]
                    progressBarRangeInfo = ProgressBarRangeInfo(row.at.toFloat(), 0f..names.lastIndex.toFloat(), names.size - 2)
                    setProgress {
                        onChoose(it.roundToInt())
                        true
                    }
                },
        ) {
            inDp { _, tall ->
                for (i in names.indices) {
                    val middle = Offset(PointRoom.value * (i + 0.5f), tall / 2f)
                    val lit = smoothBetween(0.42f, 0.92f, row.seen(i))
                    drawCircle(colors.spec.copy(alpha = 0.76f * (1f - lit)), 2.4f, middle, style = hollow)
                    if (lit <= 0.01f) continue
                    drawGlow(glow, middle.x, middle.y, 9f, 0.75f * lit)
                    drawCircle(colors.spec.copy(alpha = lit), 1.5f + 1.7f * lit, middle)
                }
            }
        }
    }
}
