package dev.kinbridge.ui.screens.settings

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.art.smooth
import dev.kinbridge.ui.glass.LeavesByBack
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.Rise
import kotlinx.coroutines.delay

/** From the edge of the page to the edge of the screen, so that a page that has left is out of sight. */
private val Beyond = 16.dp

/** How far the list steps aside for a page. */
private val Aside = 64.dp

/**
 * A [list], and the page one has gone into from it. The page slides over the list from the right; drawn to
 * the right by a finger, by the back gesture or by its own key it gives the list its place again.
 *
 * @param list is told whether it may have the focus: not while a page lies over it, and not in the moment one
 * leaves, or its first field would take what the page lets go, and bring up the keyboard.
 */
@Composable
internal fun <T : Any> Within(open: T?, close: () -> Unit, modifier: Modifier = Modifier, list: @Composable (isAwake: Boolean) -> Unit, page: @Composable (T) -> Unit) {
    val scope = rememberCoroutineScope()
    // What rises from below elsewhere comes from the side here: the same springs, the same hand.
    val slide = remember { Rise(scope).apply { if (open != null) hint(0f) } }
    slide.isReduced = LocalReducedMotion.current
    slide.density = LocalDensity.current.density
    // The page stays to be seen while it leaves.
    var shown by remember { mutableStateOf(open) }
    LaunchedEffect(open) {
        if (open == null) {
            if (shown != null) slide.leave { shown = null }
        } else if (open != shown) {
            shown = open
            // It is built in one frame and painted in the next. Only then does it set out, or it would jump.
            repeat(2) { withFrameNanos { } }
            slide.come()
        } else {
            slide.come()
        }
    }
    slide.onLetGo = { velocity -> if (slide.letGo(velocity)) close() }
    LeavesByBack(open != null, slide, close)

    val focus = LocalFocusManager.current
    var isAwake by remember { mutableStateOf(open == null) }
    LaunchedEffect(open) { if (open == null) focus.clearFocus() }
    LaunchedEffect(shown) {
        if (shown == null) delay(160)
        isAwake = shown == null
    }

    val beyond = with(LocalDensity.current) { Beyond.toPx() }
    Box(modifier.fillMaxSize().onSizeChanged { slide.way = it.width + beyond }) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = smooth(slide.away)
                    if (!slide.isReduced) translationX = -(1f - slide.away) * Aside.toPx()
                }
                .then(if (open == null) Modifier else Modifier.clearAndSetSemantics { }),
        ) { list(isAwake) }
        shown?.let { one ->
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { if (slide.isReduced) alpha = 1f - slide.away else translationX = slide.away * slide.way }
                    .pointerInput(Unit) { detectTapGestures { } }
                    .draggable(rememberDraggableState { slide.follow(it) }, Orientation.Horizontal, onDragStopped = { slide.onLetGo(it) }),
            ) { key(one) { page(one) } }
        }
    }
}
