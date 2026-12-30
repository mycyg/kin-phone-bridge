package dev.kinbridge.ui.art

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.kinbridge.ui.glass.LivingMotion
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What is being read: a minute of the day, and the drop that belongs to it if there is one. */
@Immutable
internal data class Reading(val minute: Int, val drop: TubeDrop?)

/**
 * The line on the tube. It rests at now, slides under a finger and then follows it exactly, stays a
 * moment when it is let go, and goes home. The place outside is lent the same hour, a little later.
 *
 * @param tell the hour (0..24) the place outside should stand at, null when it is its own again.
 */
@Stable
internal class TubeEye(private val scope: CoroutineScope, now: Int?, private val tell: (Float?) -> Unit) {
    private var clock = now
    private var goal by mutableFloatStateOf((now ?: Noon).toFloat())
    /** What is still missing on the way to the goal. */
    private var feishu by mutableFloatStateOf(0f)
    private val lamp = Chase((now ?: Noon).toFloat(), scope, near = 0.5f) { tell(it.coerceIn(0f, 1439.9f) / 60f) }
    private var sliding: Job? = null
    private var leaving: Job? = null
    private var isLent = false
    var isStill = false

    var reading by mutableStateOf<Reading?>(null)
        private set
    var isLingering by mutableStateOf(false)
        private set
    var isShown by mutableStateOf(now != null)
        private set

    val minute: Float get() = (goal + feishu).coerceIn(0f, 1439f)

    fun clockAt(now: Int?) {
        clock = now
        if (reading != null) return
        isShown = now != null
        if (now != null) goal = now.toFloat()
    }

    /** The finger is at [minute]. With [glides] the line slides there instead of jumping. */
    fun look(minute: Float, drop: TubeDrop? = null, glides: Boolean = reading == null) {
        leaving?.cancel()
        isLingering = false
        if (glides && isShown) slideFrom(this.minute - minute, LivingMotion.Glide)
        goal = minute
        isShown = true
        reading = Reading(drop?.minute ?: minute.roundToInt(), drop)
        shine(minute)
    }

    fun linger(ms: Long) {
        leaving?.cancel()
        isLingering = true
        leaving = scope.launch {
            delay(ms)
            home()
        }
    }

    fun home() {
        leaving?.cancel()
        if (reading == null) return
        reading = null
        isLingering = false
        val now = clock
        if (now == null) isShown = false else {
            slideFrom(minute - now, LivingMotion.Release)
            goal = now.toFloat()
        }
        if (now == null || isStill) return giveBack()
        lamp.to(now.toFloat(), LampPull, ::giveBack)
    }

    /** The place outside has its own hour again. */
    private fun giveBack() {
        isLent = false
        tell(null)
    }

    private fun slideFrom(distance: Float, spring: AnimationSpec<Float>) {
        sliding?.cancel()
        feishu = if (isStill) 0f else distance
        if (feishu != 0f) sliding = scope.launch { animate(feishu, 0f, animationSpec = spring) { value, _ -> feishu = value } }
    }

    private fun shine(minute: Float) {
        if (!isLent) lamp.jump((clock ?: minute.roundToInt()).toFloat())
        isLent = true
        if (isStill) {
            lamp.jump(minute)
            tell(minute / 60f)
        } else {
            lamp.to(minute, LampPull)
        }
    }

    private companion object {
        const val Noon = 12 * 60

        /** The place outside needs a little longer than the line under the finger. */
        val LampPull = Pull(105f, 20.5f)
    }
}
