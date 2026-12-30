package dev.kinbridge.ui.screens.almanac.days

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What belongs to a day passes with it: the old goes to the side where it lies, the new comes from the other. */
@Composable
internal fun PassingDay(day: LocalDate, modifier: Modifier = Modifier, far: Dp = 26.dp, content: @Composable (LocalDate) -> Unit) {
    val isReduced = LocalReducedMotion.current
    val way = with(LocalDensity.current) { far.roundToPx() }
    AnimatedContent(
        day, modifier, label = "day",
        transitionSpec = {
            val side = if (targetState > initialState) way else -way
            val passes = if (isReduced) fadeIn(LivingMotion.hush()) togetherWith fadeOut(LivingMotion.hush()) else {
                (slideInHorizontally(spring(0.85f, 273f, IntOffset(1, 1))) { side } + fadeIn(tween(220, 70))) togetherWith
                    (slideOutHorizontally(tween(LivingMotion.LeaveMs)) { -side } + fadeOut(tween(130)))
            }
            passes using SizeTransform(clip = false) { _, _ -> LivingMotion.sizes(273f, 30f) }
        },
    ) { content(it) }
}

/** One line of a list that changes: how much of its room it has, and how far it still is from its place. */
@Stable
private class RowPlace<T>(val key: Any, var value: T, isNew: Boolean) {
    var isLeaving = false
    val room = Animatable(if (isNew) 0f else 1f)
    val light = Animatable(if (isNew) 0f else 1f)
    val aside = Animatable(0f)
    var shift by mutableFloatStateOf(0f)
    private var y = 0
    private var order = -1
    private var gliding: Job? = null

    suspend fun come(isReduced: Boolean) = coroutineScope {
        if (isReduced) room.snapTo(1f) else launch { room.animateTo(1f, LivingMotion.Sheet) }
        launch { aside.animateTo(0f, LivingMotion.Release) }
        if (light.value < 1f) {
            if (room.value < 0.6f) delay(90)
            light.animateTo(1f, tween(220))
        }
    }

    suspend fun leave(isReduced: Boolean, aside: Float) {
        coroutineScope {
            if (!isReduced) launch { this@RowPlace.aside.animateTo(aside, tween(LivingMotion.LeaveMs)) }
            light.animateTo(0f, tween(LivingMotion.LeaveMs))
        }
        if (isReduced) room.snapTo(0f) else room.animateTo(0f, LivingMotion.springOf(320f, 34f, 0.004f))
    }

    /** It stands at [top] now. When the lines have changed places it glides there from where it was. */
    fun standsAt(top: Int, order: Int, scope: CoroutineScope, glides: Boolean) {
        val from = y + shift - top
        val hasMoved = this.order >= 0 && this.order != order && from != 0f
        this.order = order
        y = top
        if (!hasMoved || !glides) return
        gliding?.cancel()
        shift = from
        gliding = scope.launch { animate(from, 0f, animationSpec = LivingMotion.Sheet) { value, _ -> shift = value } }
    }
}

@Stable
private class RowsHolder<T : Any> {
    private var places: List<RowPlace<T>> = emptyList()
    private var isFirst = true
    var order = 0
        private set
    var goings by mutableIntStateOf(0)
        private set

    fun arrange(rows: List<T>, key: (T) -> Any): List<RowPlace<T>> {
        val known = places.associateBy { it.key }
        val live = rows.map { row -> known[key(row)]?.also { it.value = row; it.isLeaving = false } ?: RowPlace(key(row), row, isNew = !isFirst) }
        isFirst = false
        val stay = live.mapTo(HashSet()) { it.key }
        if (places.filter { it.key in stay }.map { it.key } != live.filter { it.key in known }.map { it.key }) order++
        val all = live.toMutableList()
        places.forEachIndexed { i, old ->
            if (old.key in stay) return@forEachIndexed
            old.isLeaving = true
            all.add(if (i == 0) 0 else all.indexOf(places[i - 1]) + 1, old)
        }
        places = all
        return all
    }

    fun gone(place: RowPlace<T>) {
        if (!place.isLeaving) return
        places = places - place
        goings++
    }
}

/**
 * Lines that change while one looks at them. A new one gets its room first and then comes; one that goes leaves to the right and the
 * others close up; one with another hour glides to its new place. What is there from the beginning simply stands there.
 */
@Composable
internal fun <T : Any> LivingRows(rows: List<T>, key: (T) -> Any, modifier: Modifier = Modifier, row: @Composable (T) -> Unit) {
    val scope = rememberCoroutineScope()
    val isReduced = LocalReducedMotion.current
    val aside = with(LocalDensity.current) { 30.dp.toPx() }
    val holder = remember { RowsHolder<T>() }
    val places = remember(rows, holder.goings) { holder.arrange(rows, key) }
    Layout(
        {
            places.forEach { place ->
                key(place.key) {
                    val isLeaving = place.isLeaving
                    LaunchedEffect(isLeaving) {
                        if (!isLeaving) return@LaunchedEffect place.come(isReduced)
                        place.leave(isReduced, aside)
                        holder.gone(place)
                    }
                    Box(
                        Modifier.graphicsLayer {
                            alpha = place.light.value
                            translationX = place.aside.value
                            translationY = place.shift
                        },
                    ) { row(place.value) }
                }
            }
        },
        modifier,
    ) { lines, room ->
        val placed = lines.map { it.measure(room.copy(minHeight = 0)) }
        val heights = IntArray(placed.size) { (placed[it].height * places[it].room.value).roundToInt().coerceAtLeast(0) }
        layout(room.maxWidth, heights.sum()) {
            var y = 0
            placed.forEachIndexed { i, line ->
                places[i].standsAt(y, holder.order, scope, glides = !isReduced)
                line.place(0, y)
                y += heights[i]
            }
        }
    }
}

/** Keeps a whole form in sight above the keyboard, not only the line one writes in. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun Modifier.staysAboveKeys(): Modifier {
    val view = remember { BringIntoViewRequester() }
    val keys = rememberUpdatedState(WindowInsets.ime.getBottom(LocalDensity.current))
    LaunchedEffect(view) {
        snapshotFlow { keys.value }.collectLatest {
            delay(90)
            view.bringIntoView()
        }
    }
    return bringIntoViewRequester(view)
}

/** A light that passes over a line whenever [what] it says has changed. */
@Composable
internal fun rememberGlow(what: Any?): () -> Float {
    val glow = remember { Animatable(0f) }
    val known = remember { arrayOf(what) }
    LaunchedEffect(what) {
        if (known[0] == what) return@LaunchedEffect
        known[0] = what
        glow.snapTo(0.5f)
        glow.animateTo(0f, tween(1_100))
    }
    return remember { { glow.value } }
}

/** Wider than its place by [by] on both sides. What goes sideways would otherwise be cut off at the margin of a page. */
internal fun Modifier.overTheEdges(by: Dp): Modifier = layout { page, room ->
    val side = by.roundToPx()
    val wide = page.measure(room.copy(minWidth = room.maxWidth + 2 * side, maxWidth = room.maxWidth + 2 * side))
    layout(room.maxWidth, wide.height) { wide.place(-side, 0) }
}

/** Room for a few words that stand in a column of their own. It grows with the letters. */
@Composable
internal fun Dp.forLetters(): Dp = this * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)

/** What takes too long to be reckoned while a page is being drawn: [start] stands until it is there. */
@Composable
internal fun <T> rememberReckoned(start: T, vararg about: Any?, reckon: () -> T): State<T> {
    val known = remember { mutableStateOf(start) }
    LaunchedEffect(*about) { known.value = withContext(Dispatchers.Default) { reckon() } }
    return known
}
