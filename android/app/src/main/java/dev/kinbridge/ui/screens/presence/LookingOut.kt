package dev.kinbridge.ui.screens.presence

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import dev.kinbridge.ui.art.smooth
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** So long a finger rests on the empty place before the glass steps aside. */
private const val RestMs = 340L

/** A finger resting where nothing is: the glass goes, only she and the place are left, and when it is lifted everything comes back. */
internal fun Modifier.looksOutside(onLook: (Boolean) -> Unit): Modifier = composed {
    val look by rememberUpdatedState(onLook)
    val haptics = rememberLivingGlassHaptics()
    DisposableEffect(Unit) { onDispose { look(false) } }
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val moved = withTimeoutOrNull(RestMs) {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed || change.isConsumed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
            }
            if (moved != null) return@awaitEachGesture
            haptics.tick()
            look(true)
            try {
                waitForUpOrCancellation()
            } finally {
                look(false)
            }
        }
    }
}

/** The parts of the page come one after another, glass and words together: 0 not there yet, 1 there. */
@Composable
internal fun comesIn(order: Int): () -> Float {
    val isReduced = LocalReducedMotion.current
    val there = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (!isReduced) delay(150L + 60L * order)
        there.animateTo(1f, tween(if (isReduced) LivingMotion.HushMs else 280))
    }
    return remember { { there.value } }
}

/**
 * The hour the ring is turned to, and what of it the place outside is lent. When the settings hold the place at another hour,
 * the light runs over to the hand and back again instead of jumping.
 *
 * @param tell the hour for the place, null when it has its own again.
 */
@Stable
internal class TurnedHour(private val scope: CoroutineScope, private val tell: (Float?) -> Unit) {
    /** 0..24 while the ring is turned, null at the present. */
    var hour: Float? by mutableStateOf(null)
        private set
    val isTurned by derivedStateOf { hour != null }
    var held: Float? = null
    private var began = 0L
    private var leaving: Job? = null

    fun turn(to: Float) {
        leaving?.cancel()
        if (hour == null) began = System.nanoTime()
        hour = to
        val from = held ?: return tell(to)
        val share = smooth((System.nanoTime() - began) / CrossNanos)
        tell(from + (to - from) * share)
    }

    fun home() {
        val from = hour ?: return
        hour = null
        val to = held ?: return tell(null)
        leaving = scope.launch {
            animate(from, to, animationSpec = tween(320)) { value, _ -> tell(value) }
            tell(null)
        }
    }

    /** The page goes: nothing of this may stay outside. */
    fun drop() {
        leaving?.cancel()
        if (hour != null || leaving != null) tell(null)
        hour = null
    }

    private companion object {
        const val CrossNanos = 300_000_000f
    }
}
