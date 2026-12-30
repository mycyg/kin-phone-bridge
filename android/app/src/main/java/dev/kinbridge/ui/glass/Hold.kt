package dev.kinbridge.ui.glass

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope

/**
 * Notices a finger that rests for [ms] without wanting anything else, also on top of a button: what the
 * button would have made of the touch is then taken from it.
 */
internal suspend fun PointerInputScope.awaitHold(ms: Long, onHold: (Offset) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    val moved = withTimeoutOrNull(ms) {
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Main).changes.firstOrNull { it.id == down.id } ?: break
            val isElsewhere = (change.position - down.position).getDistance() > viewConfiguration.touchSlop
            if (!change.pressed || isElsewhere) break
        }
        true
    }
    if (moved == null) {
        onHold(down.position)
        do {
            val changes = awaitPointerEvent(PointerEventPass.Initial).changes
            changes.forEach { it.consume() }
        } while (changes.any { it.pressed })
    }
}
