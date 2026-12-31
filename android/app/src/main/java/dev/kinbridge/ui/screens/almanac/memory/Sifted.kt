package dev.kinbridge.ui.screens.almanac.memory

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import kotlinx.coroutines.delay

/** The order in which rows stand while some of them are still leaving: each keeps to the neighbour it had above. */
internal fun orderWhileLeaving(before: List<String>, now: List<String>): List<String> {
    val stays = now.toSet()
    val out = now.toMutableList()
    before.forEachIndexed { i, key ->
        if (key in stays) return@forEachIndexed
        val above = before.subList(0, i).lastOrNull { it in out }
        out.add(if (above == null) 0 else out.indexOf(above) + 1, key)
    }
    return out
}

/** What was found comes one after the other, the nearest first. */
@Composable
internal fun Modifier.comesIn(order: Int): Modifier {
    val isReduced = LocalReducedMotion.current
    val share = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(order.coerceIn(0, LastToWait) * StepMs)
        share.animateTo(1f, if (isReduced) LivingMotion.hush() else LivingMotion.springOf(230f, 26f))
    }
    return graphicsLayer {
        alpha = share.value.coerceIn(0f, 1f)
        if (!isReduced) translationY = (1f - share.value) * 16.dp.toPx()
    }
}

private const val StepMs = 38L
private const val LastToWait = 9

private class Row<T>(var item: T, isThere: Boolean) {
    val shown = MutableTransitionState(isThere)
}

/** A list in which what goes gives up its room before it is gone, and what comes back makes itself room. */
@Composable
internal fun <T : Any> Sifted(items: List<T>, keyOf: (T) -> String, modifier: Modifier = Modifier, content: @Composable (item: T, place: Int) -> Unit) {
    if (items.size > 20) {
        LazyColumn(modifier.heightIn(max = 560.dp)) {
            items(items.size) { index -> key(keyOf(items[index])) { content(items[index], index) } }
        }
        return
    }
    val rows = remember { HashMap<String, Row<T>>() }
    var order by remember { mutableStateOf(items.map(keyOf)) }
    val keys = items.map(keyOf)
    val isNew = remember { booleanArrayOf(true) }
    items.forEach { item -> rows.getOrPut(keyOf(item)) { Row(item, isNew[0]) }.item = item }
    isNew[0] = false
    val shown = remember(order, keys) { orderWhileLeaving(order.filter { it in rows }, keys) }
    LaunchedEffect(shown) { order = shown }
    val isReduced = LocalReducedMotion.current
    Column(modifier) {
        shown.forEach { key ->
            val row = rows[key] ?: return@forEach
            val place = keys.indexOf(key)
            row.shown.targetState = place >= 0
            key(key) {
                AnimatedVisibility(
                    row.shown,
                    enter = if (isReduced) fadeIn(LivingMotion.hush()) else expandVertically(LivingMotion.sizes(273f, 30f)) + fadeIn(tween(220, 80)),
                    exit = if (isReduced) fadeOut(LivingMotion.hush()) else shrinkVertically(tween(260, 60)) + fadeOut(tween(160)),
                ) { content(row.item, place) }
                if (row.shown.isIdle && !row.shown.currentState) LaunchedEffect(Unit) {
                    rows -= key
                    order = order - key
                }
            }
        }
    }
}
