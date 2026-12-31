package dev.kinbridge.ui.screens.presence

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.art.WaitingDot
import dev.kinbridge.ui.glass.LivingGlassHaptics
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.More
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.hair
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.screens.Hint
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.withNumerals
import kotlinx.coroutines.delay

/** One line on a line of time: when, a point, what it is. */
internal data class RowWords(val name: String, val says: String? = null, val day: String? = null, val clock: String? = null, val waits: Boolean = false)

/**
 * @param onTick it can be done here: the point is then something to press.
 * @param onOpen it leads somewhere else.
 */
@Composable
internal fun TimeRow(
    words: RowWords, isLast: Boolean, modifier: Modifier = Modifier, menu: (() -> List<MenuItem>)? = null, onTick: (() -> Unit)? = null, onOpen: (() -> Unit)? = null,
) {
    val line = glassColors.spec.copy(alpha = 0.17f)
    val hasTime = words.day != null
    val pointAt = if (hasTime) TimeWidth + PointWidth / 2 else PointWidth / 2
    Row(
        modifier
            .fillMaxWidth()
            .then(if (menu == null) Modifier else Modifier.holdsMenu(words.name, menu))
            .then(if (onOpen == null) Modifier else Modifier.glassClickable(LivingGlassDimens.RadiusBlock, onClick = onOpen))
            .drawBehind {
                if (isLast) return@drawBehind
                val x = pointAt.toPx()
                drawLine(line, Offset(x, (PointTop + 9.dp).toPx()), Offset(x, size.height + (PointTop - 9.dp).toPx()), 1.dp.toPx())
            }
            .heightIn(min = 48.dp),
    ) {
        if (hasTime) Column(Modifier.widthIn(min = TimeWidth, max = TimeWidth).padding(top = 12.dp)) {
            Words(words.day.orEmpty(), style = type.label.withNumerals(), color = glassColors.ink2, lines = 1)
            if (words.clock != null) Words(words.clock, style = type.small.withNumerals(), color = glassColors.ink3, lines = 1)
        }
        Box(Modifier.size(PointWidth, PointTop * 2), Alignment.Center) { if (onTick != null) Tick(words.name, onTick) else Point(words.waits) }
        Column(Modifier.weight(1f).padding(start = 8.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(1.dp)) {
            Words(words.name)
            if (words.says != null) Hint(words.says)
        }
        if (menu != null) More(words.name, Modifier.offset(x = 8.dp, y = 0.dp), menu)
    }
}

private val TimeWidth = 58.dp
private val PointWidth = 22.dp
private val PointTop = 21.dp

@Composable
private fun Point(waits: Boolean) {
    val light = glassColors.spec
    if (waits) WaitingDot() else Spacer(Modifier.size(7.dp).drawBehind { drawCircle(light, alpha = 0.6f) })
}

/** An open point: pressed, it fills with light, and the line has a moment to be seen before it goes. */
@Composable
private fun Tick(name: String, onTick: () -> Unit) {
    val colors = glassColors
    val haptics: LivingGlassHaptics = rememberLivingGlassHaptics()
    var isDone by remember { mutableStateOf(false) }
    val filled = animateFloatAsState(if (isDone) 1f else 0f, tween(160), label = "done")
    LaunchedEffect(isDone) {
        if (!isDone) return@LaunchedEffect
        delay(280)
        onTick()
        // Whoever takes it back finds an open point again.
        delay(900)
        isDone = false
    }
    Spacer(
        Modifier
            .requiredSize(48.dp)
            .glassClickable(LivingGlassDimens.RadiusPill) {
                if (!isDone) haptics.click()
                isDone = true
            }
            .semantics { contentDescription = if (isDone) "$name，已完成" else "标记完成，$name" }
            .drawBehind {
                val r = 7.5.dp.toPx()
                drawCircle(colors.void, r, alpha = 0.22f)
                drawCircle(colors.lum, r * 2.1f * filled.value, alpha = 0.22f * filled.value)
                drawCircle(colors.lum, r * filled.value, alpha = filled.value)
                drawCircle(colors.spec, r, alpha = 0.62f, style = Stroke(1.25.dp.toPx()))
            },
    )
}

/** A group with its quiet name. It is there as long as one of its lines is. */
@Composable
internal fun <T> Part(name: String, items: List<T>, keyOf: (T) -> Any, row: @Composable (item: T, isLast: Boolean) -> Unit) {
    val isReduced = LocalReducedMotion.current
    AnimatedVisibility(
        items.isNotEmpty(),
        enter = if (isReduced) fadeIn(LivingMotion.hush()) else expandVertically(LivingMotion.sizes(273f, 30f)) + fadeIn(tween(220, 60)),
        exit = if (isReduced) fadeOut(LivingMotion.hush()) else shrinkVertically(tween(240, 140)) + fadeOut(tween(170, 100)),
    ) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Words(name, Modifier.semantics { heading() }, type.label, glassColors.ink2)
            LeavingRows(items, keyOf, row)
        }
    }
}

/** One line of a list, as long as it can be seen. */
private class Standing<T>(val key: Any, item: T, isThere: Boolean) {
    var item by mutableStateOf(item)
    val there = MutableTransitionState(isThere).apply { targetState = true }
}

/** What is taken away goes to the right first, and only then do the others close up. */
@Composable
private fun <T> LeavingRows(items: List<T>, keyOf: (T) -> Any, row: @Composable (item: T, isLast: Boolean) -> Unit) {
    val rows = remember { mutableStateListOf<Standing<T>>().apply { items.forEach { add(Standing(keyOf(it), it, isThere = true)) } } }
    LaunchedEffect(items) {
        val wanted = items.map(keyOf)
        rows.forEach { if (it.key !in wanted) it.there.targetState = false }
        items.forEachIndexed { i, item ->
            val known = rows.find { it.key == wanted[i] }
            if (known == null) return@forEachIndexed rows.add(rows.indexOfFirst { it.key == wanted.getOrNull(i - 1) } + 1, Standing(wanted[i], item, isThere = false))
            known.item = item
            known.there.targetState = true
        }
    }
    val isReduced = LocalReducedMotion.current
    val last = rows.lastOrNull { it.there.targetState }
    rows.forEach { one ->
        key(one.key) {
            AnimatedVisibility(
                one.there,
                enter = if (isReduced) fadeIn(LivingMotion.hush()) else expandVertically(LivingMotion.sizes(273f, 30f)) + fadeIn(tween(220, 90)),
                exit = if (isReduced) fadeOut(LivingMotion.hush()) else slideOutHorizontally(tween(LivingMotion.LeaveMs)) { it / 11 } +
                    fadeOut(tween(LivingMotion.LeaveMs)) + shrinkVertically(tween(230, 130)),
            ) { row(one.item, one === last) }
            if (one.there.isIdle && !one.there.currentState) LaunchedEffect(one) { rows.remove(one) }
        }
    }
}

/** What is known beside its name, with fine lines between. */
@Composable
internal fun Facts(facts: List<Pair<String, String>>) {
    val hair = glassColors.hair
    Column(Modifier.fillMaxWidth()) {
        facts.forEach { (what, value) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .drawBehind { drawLine(hair, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
                    .semantics(mergeDescendants = true) { }
                    .padding(vertical = 12.dp),
                Arrangement.spacedBy(16.dp),
            ) {
                Words(what, Modifier.weight(1f), type.label, glassColors.ink2)
                Words(value, style = type.label.withNumerals())
            }
        }
    }
}
