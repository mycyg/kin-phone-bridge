package dev.kinbridge.ui.art

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val StepMinutes = 15
private const val LastMinute = 1440 - StepMinutes
private const val DropRoom = 19f
private const val LaneHeight = 17f

private const val AnswerMs = 6_000L

/** Fingers are wider than drops. */
private const val Reach = 22f

/** Where one drop hangs at this moment, in dp. */
@Stable
internal class DropPlace(x: Float) {
    var x by mutableFloatStateOf(x)
    private var way: Job? = null

    fun hold(at: Float) {
        way?.cancel()
        x = at
    }

    fun send(scope: CoroutineScope, to: Float, spring: AnimationSpec<Float>, speed: Float = 0f) {
        way?.cancel()
        way = scope.launch { animate(x, to, speed, spring) { value, _ -> x = value } }
    }
}

/** The drops of a day, where they hang, and the one under the finger. */
@Stable
internal class DropPool(private val scope: CoroutineScope) {
    private val places = HashMap<String, DropPlace>()

    /** The hours a finger has given them, until the list says the same. */
    private val moved = mutableStateMapOf<String, Int>()
    var heldId by mutableStateOf<String?>(null)
    var drops: List<TubeDrop> = emptyList()
        private set
    var lanes: IntArray = IntArray(0)
        private set

    /** The drops as they hang now: in the order of the day, those that would touch one above the other. */
    fun arrange(list: List<TubeDrop>, plan: TubePlan) {
        drops = list.map { drop -> moved[drop.id]?.let { drop.copy(minute = it) } ?: drop }.sortedBy { it.minute }
        lanes = lanesFor(FloatArray(drops.size) { plan.x(drops[it].minute.toFloat()) }, DropRoom)
    }

    fun forget(list: List<TubeDrop>) {
        for (drop in list) if (moved[drop.id] == drop.minute) moved.remove(drop.id)
        moved.keys.retainAll(list.mapTo(HashSet()) { it.id })
        places.keys.retainAll(list.mapTo(HashSet()) { it.id })
    }

    fun placeOf(drop: TubeDrop, plan: TubePlan): DropPlace = places.getOrPut(drop.id) { DropPlace(plan.x(drop.minute.toFloat())) }

    fun give(drop: TubeDrop, minute: Int) {
        moved[drop.id] = minute
    }

    fun takeBack(drop: TubeDrop) {
        moved.remove(drop.id)
    }

    /** Whoever keeps the list has been asked. A drop whose new hour nobody confirms goes home again. */
    fun awaitAnswer(drop: TubeDrop, minute: Int) {
        scope.launch {
            delay(AnswerMs)
            if (moved[drop.id] == minute) moved.remove(drop.id)
        }
    }

    fun byId(id: String): TubeDrop? = drops.firstOrNull { it.id == id }

    fun under(at: Offset, plan: TubePlan): TubeDrop? {
        var best: TubeDrop? = null
        var nearest = Reach
        for (i in drops.indices) {
            val far = hypot(placeOf(drops[i], plan).x - at.x, heightOf(lanes[i], plan) - at.y)
            if (far < nearest) {
                nearest = far
                best = drops[i]
            }
        }
        return best
    }

    fun letGo(drop: TubeDrop, plan: TubePlan, speed: Float) {
        heldId = null
        placeOf(drop, plan).send(scope, plan.x(drop.minute.toFloat()), LivingMotion.springOf(300f, 27f, 0.1f), speed * 0.3f)
    }

    companion object {
        fun heightOf(lane: Int, plan: TubePlan): Float = plan.ground - lane * LaneHeight

        fun nearestStep(minute: Float): Int = ((minute / StepMinutes).roundToInt() * StepMinutes).coerceIn(0, LastMinute)
    }
}

@Composable
internal fun Drops(
    drops: List<TubeDrop>, lanes: IntArray, pool: DropPool, eye: TubeEye, plan: TubePlan,
    onMove: (TubeDrop, Int) -> Unit, onOpen: (TubeDrop) -> Unit, onHold: (TubeDrop) -> Unit,
) {
    val colors = LivingGlassTheme.colors
    val painter = remember(colors) { DewPainter(colors) }
    drops.forEachIndexed { i, drop ->
        key(drop.id) {
            Dew(drop, lanes[i], pool, painter, eye.reading?.drop?.id == drop.id, plan, Modifier.clearAndSetSemantics {
                role = Role.Button
                contentDescription = drop.label
                stateDescription = clockWords(drop.minute / 60f) + if (drop.isDone) "，做完了" else ""
                onClick("看看") { onOpen(drop); true }
                customActions = buildList {
                    add(CustomAccessibilityAction("更多") { onHold(drop); true })
                    if (drop.canMove) {
                        add(CustomAccessibilityAction("早一刻钟") { onMove(drop, DropPool.nearestStep(drop.minute - 15f)); true })
                        add(CustomAccessibilityAction("晚一刻钟") { onMove(drop, DropPool.nearestStep(drop.minute + 15f)); true })
                    }
                }
            })
        }
    }
}

@Composable
private fun Dew(
    drop: TubeDrop, lane: Int, pool: DropPool, painter: DewPainter, isLit: Boolean, plan: TubePlan, modifier: Modifier,
) {
    val place = remember(drop.id) { pool.placeOf(drop, plan) }
    val isHeld = pool.heldId == drop.id
    val lens = movesBy(LivingMotion.Lens)
    val y = animateFloatAsState(DropPool.heightOf(lane, plan), lens, label = "lane")
    val lit = animateFloatAsState(if (isLit) 1f else 0f, tween(170), label = "lit")
    val isSmall = drop.isDone || drop.kind == DropKind.HERS
    val size = animateFloatAsState(
        when {
            isHeld -> 1.42f
            isLit -> if (isSmall) 1f else 1.22f
            drop.isDone -> 0.62f
            isSmall -> 0.74f
            else -> 1f
        },
        lens, label = "size",
    )
    LaunchedEffect(drop.minute, plan) {
        if (pool.heldId != drop.id) animate(place.x, plan.x(drop.minute.toFloat()), animationSpec = lens) { value, _ -> place.x = value }
    }
    val hasTail = drop.early > 0 && !drop.isDone && drop.kind == DropKind.YOURS
    Spacer(
        Modifier
            .zIndex(if (isHeld) 3f else if (isLit) 2f else 1f)
            .offset {
                IntOffset(
                    ((place.x - DewPainter.Radius) * density).roundToInt(),
                    ((y.value - DewPainter.Radius) * density).roundToInt(),
                )
            }
            .then(modifier)
            .size(DewPainter.Side.dp)
            .drawBehind {
                if (hasTail) inDp { _, _ ->
                    // The reminder runs ahead of the thing itself, like the tail of a comet.
                    val length = min(drop.early / 1440f * (plan.width - 2f * plan.pad), place.x)
                    val end = DewPainter.Radius
                    drawRect(painter.tail.along(end - length, 0f, end, 0f), Offset(end - length, end - 0.75f), Size(length, 1.5f))
                }
            }
            .graphicsLayer {
                scaleX = size.value
                scaleY = size.value
            }
            .drawBehind {
                inDp { _, _ ->
                    when {
                        drop.isDone -> painter.full(this, lit.value)
                        drop.kind == DropKind.HERS -> painter.air(this, lit.value)
                        else -> painter.water(this, lit.value)
                    }
                }
            },
    )
}
