package dev.kinbridge.ui.art

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassHaptics
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalPlaceNow
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.LocalRimAngle
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.glass.livingGlassRim
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.glass.rubber
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.withNumerals
import kotlin.math.roundToInt

/** What a drop on the light is: something of yours that can be moved, something of hers, a day that is only marked. */
enum class DropKind { YOURS, HERS, DATE }

/**
 * Something that belongs to a [minute] of the day.
 *
 * @property early how many minutes before it one is told.
 * @property isFixed it is yours, but it has its hour for a reason and cannot be pushed to another.
 */
@Immutable
data class TubeDrop(
    val id: String,
    val minute: Int,
    val label: String,
    val kind: DropKind = DropKind.YOURS,
    val isDone: Boolean = false,
    val early: Int = 0,
    val isFixed: Boolean = false,
) {
    internal val canMove: Boolean get() = kind == DropKind.YOURS && !isFixed && !isDone
}

private val TubeHeight = 66.dp
private val SayHeight = 38.dp
private val MarksHeight = 26.dp
private const val MarkRoom = 60f
private const val StayMs = 2600L

/**
 * One day as light in a tube of glass: the real colours of its sky from midnight to midnight, the sun
 * and the moon on their ways, and on it, as drops of water, what the day holds. A finger on it reads
 * that hour, and [onRead] lets the place outside go there too; both come home by themselves. A drop
 * of yours can be pushed to another hour.
 *
 * It takes the full width it is given and is 128 dp high.
 *
 * @param now the minute of the clock, or null when the day is not today.
 * @param words what is worth saying about an hour, beside its time.
 * @param onRead the hour one looks at, 0..24, gliding; null when it is over.
 * @param onAdd the small plus that waits beside an hour one has just read; left out, there is none.
 */
@Composable
fun LightTube(
    day: TubeDay,
    now: Int?,
    modifier: Modifier = Modifier,
    drops: List<TubeDrop> = emptyList(),
    rimAngleDeg: Float = LocalRimAngle.current,
    words: (minute: Int, drop: TubeDrop?) -> String? = { minute, drop -> drop?.label ?: skyWords(minute, day) },
    onRead: (Float?) -> Unit = {},
    onMove: (TubeDrop, Int) -> Unit = { _, _ -> },
    onOpen: (TubeDrop) -> Unit = {},
    onHold: (TubeDrop) -> Unit = {},
    onAdd: ((Int) -> Unit)? = null,
) {
    val haptics = rememberLivingGlassHaptics()
    val scope = rememberCoroutineScope()
    val read by rememberUpdatedState(onRead)
    val move by rememberUpdatedState(onMove)
    val open by rememberUpdatedState(onOpen)
    val hold by rememberUpdatedState(onHold)
    val eye = remember { TubeEye(scope, now) { read(it) } }
    val pool = remember { DropPool(scope) }
    eye.isStill = LocalReducedMotion.current
    LaunchedEffect(now) { eye.clockAt(now) }
    LaunchedEffect(drops) { pool.forget(drops) }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val plan = remember(maxWidth) { TubePlan(maxWidth.value, TubeHeight.value) }
        pool.arrange(drops, plan)
        Column {
            Box(Modifier.fillMaxWidth().height(SayHeight)) { Said(eye, plan, words, onAdd) }
            Box(
                Modifier.fillMaxWidth().height(TubeHeight).pointerInput(plan) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val drop = pool.under(down.position / density, plan)
                        if (drop == null) readHour(down, eye, plan, haptics) else {
                            down.consume()
                            when (touchOf(down)) {
                                Touch.TAP -> {
                                    haptics.tick()
                                    eye.look(drop.minute.toFloat(), drop, glides = true)
                                    eye.linger(StayMs)
                                    open(drop)
                                }
                                Touch.HOLD -> hold(drop)
                                Touch.DRAG -> pushDrop(down, drop, pool, eye, plan, haptics) { move(drop, it) }
                                Touch.GONE -> Unit
                            }
                        }
                    }
                },
            ) {
                Sky(day, plan, rimAngleDeg)
                Eye(day, eye, plan, now)
                Spacer(
                    Modifier.matchParentSize().clearAndSetSemantics {
                        val minute = eye.reading?.minute ?: now ?: (12 * 60)
                        contentDescription = "这一天的光"
                        stateDescription = listOf(clockWords(minute / 60f), words(minute, eye.reading?.drop).orEmpty())
                            .filter(String::isNotBlank).joinToString("，")
                        progressBarRangeInfo = ProgressBarRangeInfo(minute.toFloat(), 0f..1439f)
                        setProgress {
                            eye.look(it, glides = true)
                            eye.linger(StayMs * 2)
                            true
                        }
                    },
                )
                Drops(pool.drops, pool.lanes, pool, eye, plan, onMove, onOpen, onHold)
            }
            if (LocalPlaceNow.current.isKnown) Marks(day, plan)
        }
    }
}

private suspend fun AwaitPointerEventScope.readHour(down: PointerInputChange, eye: TubeEye, plan: TubePlan, haptics: LivingGlassHaptics) {
    val stays = readAlong(down) { x ->
        val before = eye.reading?.minute?.div(60)
        eye.look(plan.minuteAt(x / density))
        if (before != null && before != eye.reading?.minute?.div(60)) haptics.tick()
    }
    if (stays) eye.linger(StayMs) else eye.home()
}

/** A drop of yours goes with the finger, a quarter of an hour at a time; what is hers only gives a little and stays. */
private suspend fun AwaitPointerEventScope.pushDrop(
    down: PointerInputChange, drop: TubeDrop, pool: DropPool, eye: TubeEye, plan: TubePlan,
    haptics: LivingGlassHaptics, onMove: (Int) -> Unit,
) {
    val place = pool.placeOf(drop, plan)
    val start = place.x
    val low = plan.x(0f)
    val high = plan.x(1440f - StepMinutes)
    val isFixed = !drop.canMove
    val speed = VelocityTracker()
    var minute = drop.minute
    pool.heldId = drop.id
    haptics.lowTick()
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
        if (!change.pressed) break
        change.consume()
        speed.addPointerInputChange(change)
        val way = (change.position.x - down.position.x) / density
        val x = start + way
        place.hold(
            when {
                isFixed -> start + rubber(way, 30f)
                x < low -> low + rubber(x - low, 30f)
                x > high -> high + rubber(x - high, 30f)
                else -> x
            },
        )
        if (!isFixed) {
            val step = DropPool.nearestStep(plan.minuteAt(x))
            if (step != minute) {
                minute = step
                pool.give(drop, step)
                haptics.tick()
            }
        }
        eye.look(if (isFixed) minute.toFloat() else plan.minuteAt(place.x), drop.copy(minute = minute), glides = false)
    }
    pool.letGo(drop.copy(minute = minute), plan, speed.calculateVelocity().x / density)
    eye.linger(900)
    if (minute == drop.minute) return pool.takeBack(drop)
    onMove(minute)
    pool.awaitAnswer(drop, minute)
}

@Composable
private fun BoxScope.Sky(day: TubeDay, plan: TubePlan, rimAngleDeg: Float) {
    val colors = LivingGlassTheme.colors
    val reduced = LocalReducedMotion.current
    val share = remember { Animatable(1f) }
    var from by remember { mutableStateOf<TubeDay?>(null) }
    var to by remember { mutableStateOf(day) }
    LaunchedEffect(day) {
        if (day === to) return@LaunchedEffect
        share.snapTo(0f)
        from = to
        to = day
        share.animateTo(1f, tween(if (reduced) LivingMotion.HushMs else 420))
        from = null
    }
    Spacer(
        Modifier
            .matchParentSize()
            .livingGlassRim(colors, rimAngleDeg, TubeHeight / 2, 1.5.dp)
            .clip(CircleShape)
            .drawWithCache {
                val old = from
                val new = to
                val before = old?.let { TubeSky(it, plan) }
                val after = TubeSky(new, plan)
                val glass = TubeGlass(colors, plan)
                var laid = -1f
                onDrawBehind {
                    if (laid != share.value) {
                        laid = share.value
                        glass.lay(old, new, laid)
                    }
                    inDp { _, _ ->
                        before?.paint(this, 1f)
                        after.paint(this, if (before == null) 1f else laid)
                        glass.paint(this)
                    }
                }
            },
    )
}

@Composable
private fun BoxScope.Eye(day: TubeDay, eye: TubeEye, plan: TubePlan, now: Int?) {
    val colors = LivingGlassTheme.colors
    val painter = remember(colors, plan) { TubeEyePainter(colors, plan) }
    val shown = animateFloatAsState(if (eye.isShown) 1f else 0f, tween(170), label = "eye")
    Spacer(
        Modifier.matchParentSize().drawBehind {
            inDp { _, height ->
                if (now != null && eye.reading != null) {
                    val x = plan.x(now.toFloat())
                    drawLine(colors.spec.copy(alpha = 0.70f), Offset(x, 0f), Offset(x, height), 1f)
                }
                if (shown.value > 0f) painter.paint(this, plan.x(eye.minute), day.sunHeightAt(eye.minute), shown.value)
            }
        },
    )
}

/** The time above the line, and what is worth saying about it. */
@Composable
private fun BoxScope.Said(eye: TubeEye, plan: TubePlan, words: (Int, TubeDrop?) -> String?, onAdd: ((Int) -> Unit)?) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    val shown = animateFloatAsState(if (eye.isShown) 1f else 0f, tween(170), label = "time")
    val reading = eye.reading
    val text = reading?.let { words(it.minute, it.drop) }.orEmpty()
    Row(
        Modifier
            .align(Alignment.BottomStart)
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0))
                val halfTime = (31f * fontScale * density).roundToInt()
                val free = (constraints.maxWidth - placeable.width).coerceAtLeast(0)
                layout(constraints.maxWidth, placeable.height) {
                    // The time alone is centred over the line: words that come do not push it away.
                    placeable.place(((plan.x(eye.minute) * density).roundToInt() - halfTime).coerceIn(0, free), 0)
                }
            }
            .graphicsLayer { alpha = shown.value }
            .clearAndSetSemantics { },
        Arrangement.spacedBy(9.dp), Alignment.CenterVertically,
    ) {
        Text(
            clockWords((reading?.minute?.toFloat() ?: eye.minute) / 60f), color = colors.ink,
            style = type.title3.withNumerals().copy(fontSize = 24.sp, lineHeight = 30.sp), maxLines = 1, softWrap = false,
        )
        if (text.isNotBlank()) Text(
            text, Modifier.weight(1f, fill = false).widthIn(max = (plan.width * 0.58f).dp),
            colors.ink2, style = type.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (onAdd != null && eye.isLingering && reading != null && reading.drop == null) AddHere {
            onAdd(DropPool.nearestStep(reading.minute.toFloat()))
            eye.home()
        }
    }
}

@Composable
private fun AddHere(onClick: () -> Unit) {
    val colors = LivingGlassTheme.colors
    val size = remember { Animatable(0.5f) }
    val lens = movesBy(LivingMotion.Lens)
    LaunchedEffect(Unit) { size.animateTo(1f, lens) }
    Box(
        Modifier
            .size(34.dp)
            .graphicsLayer {
                scaleX = size.value
                scaleY = size.value
            }
            .glassKey(colors, 17.dp)
            .clickable(role = Role.Button, onClick = onClick),
        Alignment.Center,
    ) { GlassIcon(GlassIcons.Plus, colors.ink, Modifier.size(17.dp), "在这个钟点添一件事") }
}

/** Sunrise, sunset and the moon, quietly, under the light. They slide when the day is another one. */
@Composable
private fun Marks(day: TubeDay, plan: TubePlan) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    // The moon says when it comes; on a day on which it does not, when it goes.
    val hours = listOf(day.sunrise, day.sunset, day.moonrise ?: day.moonset)
    val names = listOf("日出", "日落", if (day.moonrise != null) "月亮升起" else "月亮落下")
    val fontScale = LocalDensity.current.fontScale
    val fits = remember(day, plan, fontScale) { marksWithRoom(hours.map { it?.let { h -> plan.x(h * 60f) } }, MarkRoom * fontScale) }
    val sheet = movesBy(LivingMotion.Sheet)
    Box(Modifier.fillMaxWidth().height(MarksHeight)) {
        hours.forEachIndexed { i, hour ->
            if (hour != null) key(i) {
                val x = animateFloatAsState(plan.x(hour * 60f).coerceIn(26f, plan.width - 26f), sheet, label = "mark")
                val shown = animateFloatAsState(if (fits[i]) 1f else 0f, tween(170), label = "room")
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .offset { IntOffset(((x.value - 24f) * density).roundToInt(), 0) }
                        .graphicsLayer { alpha = shown.value }
                        .clearAndSetSemantics { if (fits[i]) contentDescription = names[i] + " " + clockWords(hour) },
                    Arrangement.spacedBy(3.dp), Alignment.CenterVertically,
                ) {
                    val quiet = colors.spec.copy(alpha = 0.86f)
                    when (i) {
                        0 -> GlassIcon(GlassIcons.Sunrise, quiet, Modifier.size(15.dp), null)
                        1 -> GlassIcon(GlassIcons.Sunset, quiet, Modifier.size(15.dp), null)
                        else -> MoonSign(day.moonPhase, size = 12.dp)
                    }
                    Text(clockWords(hour), color = colors.ink2, style = type.small.withNumerals().copy(fontSize = 11.sp), maxLines = 1)
                }
            }
        }
    }
}
