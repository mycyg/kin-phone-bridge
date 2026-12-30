package dev.kinbridge.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** From which side a page comes: 1 from the right, -1 from the left, 0 from the depth. */
@Stable
internal class PageArrival(val from: Int) {
    private val began = System.nanoTime()

    /** Lines that are scrolled into sight later simply stand there. */
    val isOver: Boolean get() = System.nanoTime() - began > 420_000_000L
}

internal val LocalPageArrival = staticCompositionLocalOf<PageArrival?> { null }

/**
 * The pieces of a page come one after the other, a little from the side the page lies on. Give each its
 * place in the row through [order]; the first eight are told apart.
 */
fun Modifier.arrives(order: Int): Modifier = composed {
    val arrival = LocalPageArrival.current ?: return@composed this
    if (remember(arrival) { arrival.isOver }) return@composed this
    val isReduced = LocalReducedMotion.current
    val turn = order.coerceIn(0, LivingMotion.StaggerMost)
    val there = remember(arrival) { Animatable(if (isReduced) 1f else 0f) }
    val light = remember(arrival) { Animatable(0f) }
    LaunchedEffect(arrival) {
        delay(60L + LivingMotion.StaggerMs * turn)
        launch { light.animateTo(1f, tween(220)) }
        there.animateTo(1f, LivingMotion.Sheet)
    }
    graphicsLayer {
        val missing = 1f - there.value
        alpha = light.value
        translationX = arrival.from * missing * (28f + 7f * turn).dp.toPx()
        if (arrival.from == 0) {
            scaleX = 1f - 0.015f * missing
            scaleY = scaleX
            translationY = missing * 18.dp.toPx()
        }
    }
}
