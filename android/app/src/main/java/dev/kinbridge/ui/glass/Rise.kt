package dev.kinbridge.ui.glass

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Pulled down this far, a pane leaves when it is let go. */
private const val FarEnough = 0.38f

/** Or this fast, in dp a second. */
private const val FastEnough = 620f

/** How far a pane gives way when it is pulled up over its place, in dp. */
private const val Stretch = 120f

/**
 * Where a pane from below is: 0 in its place, 1 out of sight. The finger moves it directly and can catch
 * it on its way; let go, it springs.
 */
@Stable
internal class Rise(private val scope: CoroutineScope) {
    var away by mutableFloatStateOf(1f)
        private set

    /** The way from its place to out of sight, in px. */
    var way: Float = 1f

    var isReduced = false
    var density = 1f

    /** It goes back into the card it came from, and may take its time for that. */
    var foldsBack = false
    private var pulled = 0f
    private var speed = 0f
    private var move: Job? = null

    /** 0..1, how much of it is there. */
    val open: Float get() = (1f - away).coerceIn(0f, 1f)

    fun come() = go(0f, if (isReduced) LivingMotion.hush() else LivingMotion.Sheet)

    /** Leaves, with the speed it was thrown with, and says so once it is out of sight. */
    fun leave(onGone: () -> Unit) {
        val throwIt = speed > 0f && !isReduced
        val spec: AnimationSpec<Float> = when {
            isReduced -> LivingMotion.hush()
            throwIt || foldsBack -> LivingMotion.springOf(210f, 28f)
            else -> tween(230, easing = Leaving)
        }
        go(1f, spec, speed, onGone)
        speed = 0f
    }

    fun follow(deltaPx: Float): Float {
        move?.cancel()
        pulled += deltaPx
        away = if (pulled >= 0f) pulled / way else -rubber(-pulled, Stretch * density) / way
        return deltaPx
    }

    /** The finger let go at [velocityPx]. Returns whether the pane should leave. */
    fun letGo(velocityPx: Float): Boolean {
        val leaves = pulled > 0f && (velocityPx > FastEnough * density || (away > FarEnough && velocityPx > -FastEnough * density))
        speed = if (leaves) velocityPx.coerceAtLeast(0f) else 0f
        if (!leaves) go(0f, if (isReduced) LivingMotion.hush() else LivingMotion.springOf(180f, 26f), velocityPx)
        return leaves
    }

    /** The back gesture holds it, [progress] of the way it can show. */
    fun hint(progress: Float) {
        move?.cancel()
        away = progress * 0.12f
        pulled = away * way
    }

    private fun go(to: Float, spec: AnimationSpec<Float>, velocityPx: Float = 0f, onThere: () -> Unit = {}) {
        move?.cancel()
        move = scope.launch {
            animate(away, to, velocityPx / way, spec) { value, _ ->
                away = value.coerceAtMost(1f)
                pulled = away * way
            }
            onThere()
        }
    }

    /** Lets a drag on a list go on with the pane once the list has nowhere left to go. */
    val nested = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y >= 0f || pulled <= 0f) return Offset.Zero
            return Offset(0f, follow(available.y.coerceAtLeast(-pulled)))
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
            return Offset(0f, follow(available.y))
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (pulled <= 0f) return Velocity.Zero
            onLetGo(available.y)
            return available
        }
    }

    /** What letting go means here: whoever owns the pane decides. */
    var onLetGo: (Float) -> Unit = {}
}

private val Leaving = CubicBezierEasing(0.4f, 0f, 0.9f, 0.6f)
