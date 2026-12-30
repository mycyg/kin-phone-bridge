package dev.kinbridge.ui.glass

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.MovableLight
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.art.inDp
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.abs

/**
 * The parts of one page, as words at its head. A soft light lies under the one that is open, exactly as
 * wide as the word, and glides to the next.
 *
 * @param at the place between the words while a finger draws the pages sideways, for example
 *   `{ pager.currentPage + pager.currentPageOffsetFraction }`. Left out, the light glides by itself.
 */
@Composable
fun LivingGlassTabs(
    tabs: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, at: (() -> Float)? = null,
) {
    if (tabs.isEmpty()) return
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val haptics = rememberLivingGlassHaptics()
    val scope = rememberCoroutineScope()
    val light = remember(tabs.size) { DockLens(selectedIndex, tabs.size, scope) }
    light.isReduced = LocalReducedMotion.current
    LaunchedEffect(selectedIndex, tabs.size) { light.goTo(selectedIndex) }
    val places = remember(tabs.size) { WordPlaces(tabs.size) }
    val painter = remember(colors) { TabLight(colors) }
    // A few short words are the title of the page. Many, or long ones, are only its parts.
    val isTitle = tabs.sumOf { it.length } <= 10
    val scroll = rememberScrollState()
    val style = if (isTitle) type.title2.onLight() else type.body.copy(fontSize = 16.sp, lineHeight = 22.sp)

    Box(modifier.fadesAtItsSides(scroll).horizontalScroll(scroll)) {
        Row(
            Modifier
                .selectableGroup()
                .drawBehind {
                    val left = at?.invoke() ?: light.left
                    val right = at?.invoke() ?: (light.right - 1f)
                    painter.paint(this, places.left(left), places.right(right))
                },
            Arrangement.spacedBy(if (isTitle) 24.dp else 20.dp), Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, word ->
                Box(
                    Modifier
                        .onPlaced { places.put(index, it.positionInParent().x, it.size.width.toFloat()) }
                        .selectable(index == selectedIndex, null, null, role = Role.Tab) {
                            if (index != selectedIndex) haptics.tick()
                            onSelect(index)
                        }
                        .heightIn(min = 48.dp)
                        .padding(bottom = 5.dp),
                    Alignment.Center,
                ) {
                    val quiet = colors.ink2.copy(alpha = colors.ink2.alpha * 0.74f)
                    val near = { (1f - abs((at?.invoke() ?: (light.middle - 0.5f)) - index)).coerceIn(0f, 1f) }
                    BasicText(word, style = style, maxLines = 1, color = ColorProducer { mix(quiet, colors.ink, near()) })
                }
            }
        }
    }
}

/** Where each word lies, in px. */
@Stable
private class WordPlaces(count: Int) {
    private val from = FloatArray(count)
    private val to = FloatArray(count)
    private var changes by mutableIntStateOf(0)

    fun put(index: Int, x: Float, width: Float) {
        if (from[index] == x && to[index] == x + width) return
        from[index] = x
        to[index] = x + width
        changes++
    }

    fun left(at: Float): Float = between(from, at)
    fun right(at: Float): Float = between(to, at)

    private fun between(edges: FloatArray, at: Float): Float {
        if (changes < 0) return 0f
        val here = at.coerceIn(0f, edges.lastIndex.toFloat())
        val low = here.toInt()
        val high = (low + 1).coerceAtMost(edges.lastIndex)
        return edges[low] + (edges[high] - edges[low]) * (here - low)
    }
}

private class TabLight(colors: LivingGlassColors) {
    private val line = MovableLight.straight(
        0f to colors.lum.copy(alpha = 0f), 0.30f to colors.lum, 0.50f to colors.spec, 0.70f to colors.lum, 1f to colors.lum.copy(alpha = 0f),
    )
    private val glow = Glow(colors.lum)

    fun paint(scope: DrawScope, left: Float, right: Float) = with(scope) {
        inDp { _, height ->
            val from = left / density
            val to = right / density
            if (to - from < 2f) return@inDp
            val y = height - 6f
            drawGlow(glow, (from + to) / 2f, y + 1f, 9f, 0.24f)
            drawRect(line.along(from, y, to, y), Offset(from, y), Size(to - from, 2f))
        }
    }
}
