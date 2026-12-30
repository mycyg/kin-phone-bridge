package dev.kinbridge.ui.art

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import dev.kinbridge.ui.glass.LocalReducedMotion
import kotlinx.coroutines.delay

/** How long moving water takes to come to rest, and resting water to move again. */
private const val SettleMs = 900

/** After a pause the picture goes on where it stood instead of jumping ahead. */
private const val LongestStep = 0.1f

/**
 * The time of one painted part. It stands still while the part cannot be seen, while less movement is
 * wanted and while nothing is going on; it never jumps.
 */
@Stable
internal class ArtTime {
    private val elapsed = mutableFloatStateOf(0f)

    /** Read this while drawing only: then a tick repaints and never recomposes. */
    val seconds: Float get() = elapsed.floatValue

    var isOnScreen: Boolean by mutableStateOf(false)
        internal set

    internal fun advance(by: Float) {
        elapsed.floatValue += by
    }
}

/** [pace] 1 runs, 0 rests; it changes softly between the two. */
@Composable
internal fun rememberArtTime(framesPerSecond: Int, pace: Float = 1f): ArtTime {
    val time = remember { ArtTime() }
    val speed = animateFloatAsState(
        if (LocalReducedMotion.current) 0f else pace,
        tween(SettleMs, easing = LinearEasing),
        label = "pace",
    )
    val moves by remember { derivedStateOf { time.isOnScreen && speed.value > 0f } }
    LaunchedEffect(moves, framesPerSecond) {
        if (!moves) return@LaunchedEffect
        val pause = (1000L / framesPerSecond - 12L).coerceAtLeast(0L)
        var before = withFrameNanos { it }
        while (true) {
            delay(pause)
            withFrameNanos { now ->
                time.advance(((now - before) / 1e9f).coerceAtMost(LongestStep) * speed.value)
                before = now
            }
        }
    }
    return time
}

/** Tells [time] whether anything of this element can be seen. */
internal fun Modifier.keepsTime(time: ArtTime): Modifier = onGloballyPositioned {
    time.isOnScreen = it.isAttached && !it.boundsInWindow().isEmpty
}
