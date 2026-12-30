package dev.kinbridge.ui.art

import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import kotlin.math.abs

/** How long a finger rests on something before it means more than a touch. */
internal const val HoldMs = 430L

internal enum class Touch { TAP, DRAG, HOLD, GONE }

/**
 * A finger that reads along a picture: at once where it touches, and then sideways with it. A finger
 * that turns out to want the page goes to the page.
 *
 * @return false when the page took the finger away.
 */
internal suspend fun AwaitPointerEventScope.readAlong(down: PointerInputChange, onMove: (x: Float) -> Unit): Boolean {
    onMove(down.position.x)
    var isMine = false
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return false
        if (!change.pressed) return !change.isConsumed
        val way = change.position - down.position
        if (!isMine && abs(way.x) > viewConfiguration.touchSlop && abs(way.x) > abs(way.y)) isMine = true
        if (isMine) {
            change.consume()
            onMove(change.position.x)
        } else if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.id == down.id && it.isConsumed }) {
            return false
        }
    }
}

/** What a finger that has just come down on a thing turns out to want with it. */
internal suspend fun AwaitPointerEventScope.touchOf(down: PointerInputChange): Touch {
    var touch: Touch? = null
    withTimeoutOrNull(HoldMs) {
        while (touch == null) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
            val way = if (change == null) null else change.position - down.position
            touch = when {
                change == null || way == null || change.isConsumed -> Touch.GONE
                !change.pressed -> Touch.TAP
                abs(way.x) > viewConfiguration.touchSlop && abs(way.x) > abs(way.y) -> Touch.DRAG
                abs(way.y) > viewConfiguration.touchSlop -> Touch.GONE
                else -> null
            }
            if (touch == Touch.TAP || touch == Touch.DRAG) change?.consume()
        }
    }
    return touch ?: Touch.HOLD
}
