package dev.kinbridge.ui.screens.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.LocalShellSpace
import dev.kinbridge.ui.glass.rowLens
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlinx.coroutines.delay

/** The line somebody looked for by name: its page brings it into sight and lights it once. */
@Stable
internal class Reveal {
    var wanted: Find? by mutableStateOf(null)
}

internal val LocalReveal: ProvidableCompositionLocal<Reveal> = staticCompositionLocalOf { Reveal() }

/** This is what [find] leads to. */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.foundAs(find: Find): Modifier = composed {
    val reveal = LocalReveal.current
    val colors = LivingGlassTheme.colors
    val asks = remember { BringIntoViewRequester() }
    val light = remember { Animatable(0f) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val room = with(LocalDensity.current) { 96.dp.toPx() }
    LaunchedEffect(reveal.wanted == find) {
        if (reveal.wanted != find) return@LaunchedEffect
        // The page has to arrive first.
        delay(320)
        asks.bringIntoView(Rect(0f, -room, size.width.toFloat(), size.height + room))
        light.animateTo(1f, tween(180))
        delay(260)
        reveal.wanted = null
        light.animateTo(0f, tween(700))
    }
    bringIntoViewRequester(asks).onSizeChanged { size = it }.rowLens(colors, 18.dp) { light.value }
}

/** When this grows, as a fold does that opens, the page moves up by as much as it takes to see what came. */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.showsWhatOpens(): Modifier = composed {
    val asks = remember { BringIntoViewRequester() }
    // The dock lies over the foot of the page.
    val covered = with(LocalDensity.current) { LocalShellSpace.current.foot.toPx() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var last by remember { mutableIntStateOf(0) }
    var isOpening by remember { mutableStateOf(false) }
    val feishu = with(LocalDensity.current) { 2.dp.roundToPx() }
    LaunchedEffect(size.height) {
        val change = if (last == 0) 0 else size.height - last
        last = size.height
        // A spring comes to rest by going back a little, and that is not closing.
        if (change > 0) isOpening = true else if (change < -feishu) isOpening = false
        if (isOpening) asks.bringIntoView(Rect(0f, 0f, size.width.toFloat(), size.height + covered))
    }
    bringIntoViewRequester(asks).onSizeChanged { size = it }
}
