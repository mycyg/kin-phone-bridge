package dev.kinbridge.ui.screens.dialogue

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import dev.kinbridge.ui.DialogueDetent
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.rubber
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Where the upper edge of the pane may rest, in px from the top of the screen: the field alone, half the page, all of it. */
@Immutable
internal data class Stops(val field: Float, val half: Float, val whole: Float) {
    fun of(detent: DialogueDetent): Float = when (detent) {
        DialogueDetent.PEEK -> field
        DialogueDetent.HALF -> half
        DialogueDetent.FULL -> whole
    }
}

/** How far the hand's speed carries the pane on, in seconds. */
private const val Carries = 0.17f

/** Faster than this, in dp a second, it goes at least one further. */
private const val Flick = 380f

/**
 * Where a pane comes to rest that was let go at [top] with [speed], both in px and downwards, after it had stood at [from].
 * A third of the way counts as meant. A strong throw passes the middle.
 */
internal fun landing(top: Float, speed: Float, from: DialogueDetent, stops: Stops, density: Float): DialogueDetent {
    val went = top - stops.of(from)
    val goal = top + speed * Carries + sign(went) * min(80f * density, abs(went) * 0.5f)
    val ahead = DialogueDetent.entries.filter { if (speed < 0f) stops.of(it) < top - 1f else stops.of(it) > top + 1f }
    return (if (abs(speed) > Flick * density && ahead.isNotEmpty()) ahead else DialogueDetent.entries).minBy { abs(stops.of(it) - goal) }
}

/**
 * How far the pane of the conversation is up. Everything about it follows this one number, so the page behind steps back exactly as far as the hand
 * has pulled, and any movement can be caught and turned round half way.
 */
@Stable
internal class Reach(private val scope: CoroutineScope, private val list: LazyListState) {
    var stops by mutableStateOf(Stops(1f, 0.5f, 0f))
        private set

    /** The upper edge now. */
    var top by mutableFloatStateOf(1f)
        private set
    var detent = DialogueDetent.PEEK
        private set
    var isHeld by mutableStateOf(false)
        private set
    private var isMoving by mutableStateOf(false)
    val isResting: Boolean get() = !isHeld && !isMoving

    /** Still so far from where it is going that a touch means the pane, and not what lies on it. */
    val isUnderWay: Boolean get() = isMoving && abs(top - stops.of(detent)) > 24f * density

    /** 0 the field alone, 1 half the page; and from there on to the whole of it. */
    val open: Float get() = ((stops.field - top) / (stops.field - stops.half).coerceAtLeast(1f)).coerceIn(0f, 1f)
    val past: Float get() = ((stops.half - top) / (stops.half - stops.whole).coerceAtLeast(1f)).coerceIn(0f, 1f)

    var isReduced = false
    var density = 1f

    /** Whoever keeps the height hears where the hand has left it. */
    var onLand: (DialogueDetent) -> Unit = {}
    private var hand = 0f
    private var move: Job? = null

    /** The screen, the keyboard or the field have another size: what stands goes along at once, what moves goes on to the new place. */
    fun lay(places: Stops) {
        if (places == stops) return
        val stood = top == stops.of(detent) || stops.field == 1f
        stops = places
        if (stood && isResting) top = places.of(detent) else if (!isHeld) go(detent)
    }

    fun go(to: DialogueDetent, speed: Float = 0f) {
        val spec: AnimationSpec<Float> = if (isReduced) LivingMotion.hush() else LivingMotion.springOf(187f, 23.5f, 0.4f)
        detent = to
        move?.cancel()
        isMoving = true
        move = scope.launch {
            animate(top, stops.of(to), speed, spec) { value, _ -> top = value }
            isMoving = false
        }
    }

    /** The hand has it, wherever it is on its way. */
    fun take() {
        if (isHeld) return
        move?.cancel()
        isMoving = false
        isHeld = true
        hand = top
    }

    /** The finger moves it directly; past its ends it gives way less and less. */
    fun follow(by: Float) {
        take()
        hand += by
        top = when {
            hand < stops.whole -> stops.whole - rubber(stops.whole - hand, 150f * density)
            hand > stops.field -> stops.field + rubber(hand - stops.field, 70f * density)
            else -> hand
        }
    }

    fun letGo(speed: Float) {
        if (!isHeld) return
        isHeld = false
        val to = landing(top, speed, detent, stops, density)
        go(to, speed.coerceIn(-3600f * density, 3600f * density))
        onLand(to)
    }

    /** The back gesture holds it, [progress] of the way it can show. */
    fun hint(progress: Float) {
        move?.cancel()
        isMoving = true
        top = stops.of(detent) + (stops.field - stops.of(detent)) * 0.16f * progress
    }

    /**
     * The conversation is a handle too: pulled on at its newest end the pane rises, pulled down from its beginning it sinks. Once the pane goes with
     * the finger, the words in it keep still.
     */
    val nested = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y == 0f) return Offset.Zero
            val rises = available.y < 0f && !list.canScrollBackward && top > stops.whole + 0.5f
            if (!isHeld && !rises) return Offset.Zero
            follow(available.y)
            return Offset(0f, available.y)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
            follow(available.y)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!isHeld) return Velocity.Zero
            letGo(available.y)
            return available
        }
    }
}
