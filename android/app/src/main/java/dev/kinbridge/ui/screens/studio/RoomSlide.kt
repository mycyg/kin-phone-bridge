package dev.kinbridge.ui.screens.studio

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.rubber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Let go this far to the right, a room leaves. */
private const val FarEnough = 0.34f

/** Or this fast, in dp a second. */
private const val FastEnough = 420f

/**
 * Where a room lies over the list: 0 in front of it, 1 out of sight at the right. The finger moves it directly and can catch it on its way.
 */
@Stable
internal class RoomSlide(private val scope: CoroutineScope) {
    var away by mutableFloatStateOf(1f)
        private set

    /** It is on its way out, and the list may be touched again. */
    var isLeaving by mutableStateOf(false)
        private set

    /** The way from its place to out of sight, in px. */
    var way = 1f
    var isReduced = false
    var density = 1f
    var onLeft: () -> Unit = {}
    private var pulled = 0f
    private var move: Job? = null

    /** How much of it is there, 0..1. */
    val open: Float get() = (1f - away).coerceIn(0f, 1f)

    fun stand() {
        move?.cancel()
        isLeaving = false
        away = 0f
        pulled = 0f
    }

    /** Out of sight at once, where something else has taken its place. */
    fun hide() {
        move?.cancel()
        isLeaving = false
        away = 1f
        pulled = 0f
    }

    fun come(velocityPx: Float = 0f) {
        isLeaving = false
        go(0f, velocityPx) { }
    }

    fun leave(velocityPx: Float = 0f) {
        isLeaving = true
        go(1f, velocityPx) { onLeft() }
    }

    fun follow(deltaPx: Float): Float {
        move?.cancel()
        isLeaving = false
        pulled += deltaPx
        away = (if (pulled >= 0f) pulled else -rubber(-pulled, 70f * density)) / way
        return deltaPx
    }

    fun letGo(velocityPx: Float) {
        val isFar = away > FarEnough && velocityPx > -FastEnough * density
        if (pulled > 0f && (velocityPx > FastEnough * density || isFar)) leave(velocityPx) else come(velocityPx)
    }

    /** The back gesture holds it, [progress] of the way it can show. */
    fun hint(progress: Float) {
        move?.cancel()
        away = progress * 0.16f
        pulled = away * way
    }

    private fun go(to: Float, velocityPx: Float, onThere: () -> Unit) {
        move?.cancel()
        val spec: AnimationSpec<Float> = if (isReduced) LivingMotion.hush() else LivingMotion.springOf(210f, 27f)
        move = scope.launch {
            animate(away, to, velocityPx / way, spec) { value, _ ->
                away = value.coerceAtMost(1f)
                pulled = away * way
            }
            onThere()
        }
    }

    /** What lies in the room and is drawn sideways gives the finger back to it at its left end. */
    val nested = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.x >= 0f || pulled <= 0f) return Offset.Zero
            return Offset(follow(available.x.coerceAtLeast(-pulled)), 0f)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.x <= 0f) return Offset.Zero
            return Offset(follow(available.x), 0f)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (pulled <= 0f) return Velocity.Zero
            letGo(available.x)
            return Velocity(available.x, 0f)
        }
    }
}

@Composable
internal fun rememberRoomSlide(): RoomSlide {
    val scope = rememberCoroutineScope()
    val slide = remember { RoomSlide(scope) }
    slide.isReduced = LocalReducedMotion.current
    slide.density = LocalDensity.current.density
    return slide
}

/** The room itself: it lies where [slide] says and goes with the finger from wherever it is touched. */
@Composable
internal fun Modifier.slidesOver(slide: RoomSlide): Modifier = this
    .layout { measurable, constraints ->
        val room = measurable.measure(constraints)
        // Past the side of the screen as well.
        slide.way = room.width + 20.dp.toPx()
        layout(room.width, room.height) { room.place(0, 0) }
    }
    .graphicsLayer {
        if (slide.isReduced) alpha = slide.open else translationX = slide.away * slide.way
    }
    .nestedScroll(slide.nested)
    .draggable(rememberDraggableState { slide.follow(it) }, Orientation.Horizontal, onDragStopped = { slide.letGo(it) })

/** The list below it: it comes back from the left as the room goes, and is never read through the glass. */
internal fun Modifier.liesUnder(slide: RoomSlide): Modifier = this
    .drawWithContent {
        val edge = if (slide.isReduced) size.width else slide.away * slide.way
        // The row's own shift is taken into account, so that the cut stands at the edge of the glass.
        if (slide.away >= 1f) drawContent()
        else if (slide.away > 0.001f) clipRect(left = -40.dp.toPx(), right = edge + (1f - slide.away) * 0.24f * size.width) { this@drawWithContent.drawContent() }
    }
    .graphicsLayer {
        alpha = if (slide.isReduced) slide.away else (slide.away * 1.15f - 0.15f).coerceIn(0f, 1f)
        if (!slide.isReduced) translationX = (slide.away - 1f) * 0.24f * size.width
    }

/** Back moves the room a little with the finger and then takes it away. */
@Composable
internal fun LeavesByBack(isOpen: Boolean, slide: RoomSlide) {
    PredictiveBackHandler(isOpen) { progress ->
        try {
            progress.collect { slide.hint(it.progress) }
            slide.leave()
        } catch (gone: CancellationException) {
            slide.come()
            throw gone
        }
    }
}

/** Takes [by] more room at both sides than it is given: glass stands nearer to the edge of the screen than words do. */
internal fun Modifier.reachesOut(by: Dp): Modifier = layout { measurable, constraints ->
    val more = by.roundToPx()
    val width = constraints.maxWidth + 2 * more
    val wide = measurable.measure(Constraints(width, width, constraints.minHeight, constraints.maxHeight))
    layout(constraints.maxWidth, wide.height) { wide.place(-more, 0) }
}
