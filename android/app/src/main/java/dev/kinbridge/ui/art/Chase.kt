package dev.kinbridge.ui.art

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** How a value is drawn to its goal: stiffness and damping, as the design book writes them. */
internal data class Pull(val stiffness: Float, val damping: Float)

/**
 * A value on a spring whose goal may move with every touch of a hand. An animation that was begun anew
 * for each of them would never leave its first frame; this one simply goes on.
 *
 * @param near this close to its goal, and as slow, it has arrived.
 * @param onStep told the value in every frame in which it moves.
 */
@Stable
internal class Chase(start: Float, private val scope: CoroutineScope, private val near: Float, private val onStep: (Float) -> Unit) {
    var value by mutableFloatStateOf(start)
        private set
    private var goal = start
    private var speed = 0f
    private var pull = Pull(300f, 35f)
    private var run: Job? = null
    private var onThere: () -> Unit = {}

    fun to(goal: Float, pull: Pull, onThere: () -> Unit = {}) {
        this.goal = goal
        this.pull = pull
        this.onThere = onThere
        if (run?.isActive != true) run = scope.launch { follow() }
    }

    fun jump(to: Float) {
        run?.cancel()
        goal = to
        value = to
        speed = 0f
    }

    private suspend fun follow() {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            step((now - last) / 1e9f)
            last = now
            val isThere = abs(goal - value) < near && abs(speed) < near * 10f
            if (isThere) {
                value = goal
                speed = 0f
            }
            onStep(value)
            if (isThere) break
        }
        onThere()
    }

    /** In small steps: a stiff spring would leap over its goal in a long frame. */
    internal fun step(seconds: Float) {
        var left = seconds.coerceAtMost(0.064f)
        while (left > 0f) {
            val dt = left.coerceAtMost(0.004f)
            speed += ((goal - value) * pull.stiffness - speed * pull.damping) * dt
            value += speed * dt
            left -= dt
        }
    }
}
