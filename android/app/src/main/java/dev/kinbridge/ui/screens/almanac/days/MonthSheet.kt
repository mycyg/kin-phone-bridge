package dev.kinbridge.ui.screens.almanac.days

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.garnet
import dev.kinbridge.ui.art.litMoon
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.glass.LivingGlassHaptics
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalPlaceNow
import dev.kinbridge.ui.glass.glassLens
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.withNumerals
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal val CellHeight: Dp = 42.dp
private val LensWidth = 47.dp
private val LensHeight = 39.dp

/**
 * The lens on the chosen day. It runs to the next like a drop: the side that leads is a little faster than the one that follows. Sent on
 * its way anew it goes on from where it is, with the speed it has.
 */
@Stable
internal class DayLens(day: LocalDate) {
    var month: YearMonth by mutableStateOf(YearMonth.from(day))
        private set
    private var shown = day
    private val leadX = Animatable(columnOf(day))
    private val leadY = Animatable(rowOf(day))
    private val trailX = Animatable(columnOf(day))
    private val trailY = Animatable(rowOf(day))
    val size = Animatable(1f)

    /** Where it stands, in days to the right and weeks down, and how far it is drawn out. */
    val x get() = (leadX.value + trailX.value) / 2f
    val y get() = (leadY.value + trailY.value) / 2f
    val wide get() = abs(leadX.value - trailX.value)
    val high get() = abs(leadY.value - trailY.value)

    suspend fun goTo(day: LocalDate, isReduced: Boolean) = coroutineScope {
        if (day == shown) return@coroutineScope
        shown = day
        val isNear = YearMonth.from(day) == month && !isReduced
        month = YearMonth.from(day)
        val column = columnOf(day)
        val row = rowOf(day)
        if (isNear) {
            launch { leadX.animateTo(column, LivingMotion.LensLead) }
            launch { leadY.animateTo(row, LivingMotion.LensLead) }
            launch { trailX.animateTo(column, LivingMotion.LensTrail) }
            launch { trailY.animateTo(row, LivingMotion.LensTrail) }
            return@coroutineScope
        }
        for (side in listOf(leadX, trailX)) side.snapTo(column)
        for (side in listOf(leadY, trailY)) side.snapTo(row)
        if (isReduced) return@coroutineScope
        size.snapTo(0.72f)
        size.animateTo(1f, LivingMotion.Lens)
    }

    private fun cellOf(day: LocalDate) = (day.toEpochDay() - YearMonth.from(day).sheetStart().toEpochDay()).toInt()
    private fun columnOf(day: LocalDate) = (cellOf(day) % 7).toFloat()
    private fun rowOf(day: LocalDate) = (cellOf(day) / 7).toFloat()
}

/** A press on a day, as light under its number. */
@Stable
private class Press(private val scope: CoroutineScope) {
    var cell by mutableIntStateOf(-1)
    var light by mutableFloatStateOf(0f)
    private var going: Job? = null

    fun down(on: Int) {
        going?.cancel()
        cell = on
        light = 1f
    }

    fun up() {
        going?.cancel()
        going = scope.launch {
            val fade = Animatable(light)
            fade.animateTo(0f, tween(260)) { light = value }
        }
    }
}

/** An end of several days while a finger has it. [held] are those whose ends can be taken; [onPulled] tells whether it may stay where it was left. */
@Stable
internal class RibbonPull(private val onPulled: (Stretch) -> Boolean) {
    var held: List<Stretch> = emptyList()
    var pulled by mutableStateOf<Stretch?>(null)
        private set
    private var takesStart = false

    /** The end that lies on [day], if there is one. */
    fun take(day: LocalDate, isLeft: Boolean): Boolean {
        val one = held.find { it.from == day && (isLeft || it.last != day) || it.last == day } ?: return false
        takesStart = one.from == day && (isLeft || one.last != day)
        pulled = one
        return true
    }

    /** Whether it went to another day. */
    fun to(day: LocalDate): Boolean {
        val one = pulled ?: return false
        val next = if (takesStart) one.copy(from = minOf(day, one.last)) else one.copy(last = maxOf(day, one.from))
        if (next == one) return false
        pulled = next
        return true
    }

    fun letGo(isDone: Boolean) {
        val one = pulled ?: return
        if (!isDone || one in held || !onPulled(one)) pulled = null
    }

    fun forget() { pulled = null }
}

/** A finger on the end of a ribbon draws it along; anywhere else it draws the months. */
private fun Modifier.pullsRibbons(start: LocalDate, pull: RibbonPull, haptics: LivingGlassHaptics): Modifier = pointerInput(start, pull) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        fun cellOf(at: Offset) = (at.y / (size.height / 6f)).toInt().coerceIn(0, 5) * 7 + (at.x / (size.width / 7f)).toInt().coerceIn(0, 6)
        val day = start.plusDays(cellOf(down.position).toLong())
        if (pull.held.none { it.from == day || it.last == day }) return@awaitEachGesture
        val isLeft = down.position.x % (size.width / 7f) < size.width / 14f
        val slop = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
        if (!pull.take(day, isLeft)) return@awaitEachGesture
        haptics.click()
        if (pull.to(start.plusDays(cellOf(slop.position).toLong()))) haptics.tick()
        val isDone = drag(slop.id) { change ->
            change.consume()
            if (pull.to(start.plusDays(cellOf(change.position).toLong()))) haptics.tick()
        }
        pull.letGo(isDone)
    }
}

/**
 * One month as six weeks: behind its numbers the ribbons of several days and the band of a period, dashed where it is only likely, and small
 * signs for what a day holds. It is painted as one picture, so that it can be drawn sideways without a stutter; only the month one looks at can be read aloud.
 *
 * @param reach the days one may choose; the others are faint.
 * @param lit days that light up while the others step back.
 */
@Composable
internal fun MonthSheet(
    month: YearMonth, chosen: LocalDate, today: LocalDate, lens: DayLens, notes: MonthNotes, moons: Map<Int, Float>, numbers: List<TextLayoutResult>,
    isHere: Boolean, modifier: Modifier = Modifier, reach: ClosedRange<LocalDate>? = null, lit: ((LocalDate) -> Boolean)? = null, pull: RibbonPull? = null,
    onHold: ((LocalDate) -> Unit)? = null, onPick: (LocalDate) -> Unit,
) {
    val colors = glassColors
    val haptics = rememberLivingGlassHaptics()
    val start = remember(month) { month.sheetStart() }
    val daylight = LocalPlaceNow.current.daylight
    val scope = rememberCoroutineScope()
    val press = remember { Press(scope) }
    val pick by rememberUpdatedState(onPick)
    val hold by rememberUpdatedState(onHold)
    val may by rememberUpdatedState(reach)
    val dimmed = animateFloatAsState(if (lit == null) 0f else 1f, tween(170), label = "lit")
    // Which days they were is still known while their light goes out.
    val kept = remember { arrayOfNulls<(LocalDate) -> Boolean>(1) }
    if (lit != null) kept[0] = lit

    Box(
        modifier.fillMaxWidth().height(CellHeight * 6).then(if (pull != null) Modifier.pullsRibbons(start, pull, haptics) else Modifier).pointerInput(month) {
            fun cellAt(at: Offset): Int {
                val column = (at.x / (size.width / 7f)).toInt().coerceIn(0, 6)
                val row = (at.y / (size.height / 6f)).toInt().coerceIn(0, 5)
                return row * 7 + column
            }
            fun dayAt(at: Offset) = start.plusDays(cellAt(at).toLong()).takeIf { day -> may?.let { day in it } != false }
            detectTapGestures(
                onPress = {
                    if (dayAt(it) != null) press.down(cellAt(it))
                    tryAwaitRelease()
                    press.up()
                },
                onLongPress = { at ->
                    val open = hold
                    val day = dayAt(at)
                    if (open != null && day != null) {
                        haptics.heavyClick()
                        open(day)
                    }
                },
                onTap = { at ->
                    dayAt(at)?.let {
                        haptics.tick()
                        pick(it)
                    }
                },
            )
        },
    ) {
        Spacer(
            Modifier.matchParentSize().drawWithCache {
                val bands = BandPainter(colors, garnet(colors, daylight), start, chosen, notes, size, density)
                onDrawBehind { bands.paint(this) }
            },
        )
        if (lens.month == month) Lens(lens, colors)
        Spacer(
            Modifier.matchParentSize().drawWithCache {
                val picture = NumberPainter(colors, numbers, month, today.takeUnless { it == chosen }, notes, moons, reach, size, density)
                onDrawBehind { picture.paint(this, press.cell, press.light, dimmed.value, kept[0]) }
            },
        )
        if (isHere) SpokenDays(start, chosen, today, notes, reach, { pick(it) }, onHold?.let { { day: LocalDate -> hold?.invoke(day) } })
    }
}

/** Moves in its own layer, so that nothing around it is drawn again. */
@Composable
private fun BoxScope.Lens(lens: DayLens, colors: LivingGlassColors) {
    Layout({ Box(Modifier.size(LensWidth, LensHeight).glassLens(colors, 17.dp)) }, Modifier.matchParentSize()) { content, room ->
        val drop = content.first().measure(Constraints())
        layout(room.maxWidth, room.maxHeight) {
            val cell = room.maxWidth / 7f
            val row = CellHeight.toPx()
            drop.placeWithLayer(0, 0) {
                translationX = cell * lens.x + (cell - drop.width) / 2f
                translationY = row * lens.y + (row - drop.height) / 2f
                scaleX = (1f + lens.wide * cell / drop.width) * lens.size.value
                scaleY = (1f + lens.high * row / drop.height) * lens.size.value
            }
        }
    }
}

/** The numbers of the days, set once. In a cell of a fixed height they grow only a little with the letters. */
@Composable
internal fun rememberNumbers(): List<TextLayoutResult> {
    val density = LocalDensity.current
    val style = type.title3.withNumerals()
    val measurer = rememberTextMeasurer(0)
    return remember(measurer, style, density) {
        val size = with(density) { (20.5f * fontScale.coerceAtMost(1.15f)).dp.toSp() }
        List(31) { measurer.measure("${it + 1}", style.copy(fontSize = size, lineHeight = size), softWrap = false, maxLines = 1) }
    }
}

/** Its ends can be taken while the day one looks at lies in it. */
internal fun Stretch.isHeld(chosen: LocalDate) = isDraft || chosen in from..last

private class Band(val shape: Path, val rim: Path, val fill: Brush, val edge: Brush, val line: Stroke)

/** Ribbons and the days of a period, cut to the weeks of one sheet. */
private class BandPainter(
    private val colors: LivingGlassColors, private val garnet: Color, private val start: LocalDate, chosen: LocalDate, notes: MonthNotes, private val size: Size,
    private val density: Float,
) {
    private val cell = size.width / 7f
    private val row = size.height / 6f
    private val thin = Stroke(density)
    private val dashed = Stroke(density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.5f * density, 3f * density)))
    private val bands = notes.stretches.flatMap { ribbon(it, isHeld = it.isHeld(chosen)) } + notes.tides.flatMap(::tide)
    /** Where the ends of a ribbon can be taken. */
    private val grips = notes.stretches.filter { it.isLoose && it.isHeld(chosen) }.flatMap { one ->
        piecesOf(start, one.from, one.last).flatMap { piece ->
            val top = row * (piece.row + 0.5f) - 6.5f * density
            fun grip(x: Float) = Rect(x, top, x, top + 13f * density)
            listOfNotNull(if (piece.begins) grip(cell * piece.from + 10.5f * density) else null, if (piece.ends) grip(cell * (piece.last + 1) - 10.5f * density) else null)
        }
    }

    fun paint(scope: DrawScope) = with(scope) {
        for (band in bands) {
            drawPath(band.shape, band.fill)
            drawPath(band.rim, band.edge, style = band.line)
        }
        for (grip in grips) drawLine(colors.spec, grip.topLeft, grip.bottomLeft, 2.6f * density, StrokeCap.Round, alpha = 0.72f)
    }

    /** Where a week cuts it a band is open: it has no edge there. */
    private fun band(piece: Piece, top: Float, height: Float, inset: Float, round: Float, line: Stroke, fill: (Float) -> Brush, edge: (Float) -> Brush): Band {
        val left = cell * piece.from + if (piece.begins) inset else 0f
        val right = cell * (piece.last + 1) - if (piece.ends) inset else 0f
        val y = row * piece.row + top
        val near = if (piece.begins) round else 0f
        val far = if (piece.ends) round else 0f
        val shape = Path().apply { addRoundRect(RoundRect(Rect(left, y, right, y + height), CornerRadius(near), CornerRadius(far), CornerRadius(far), CornerRadius(near))) }
        val rim = Path().apply {
            moveTo(left + near, y)
            lineTo(right - far, y)
            if (piece.ends) {
                arcTo(Rect(right - 2 * far, y, right, y + 2 * far), -90f, 90f, false)
                arcTo(Rect(right - 2 * far, y + height - 2 * far, right, y + height), 0f, 90f, false)
            } else moveTo(right, y + height)
            lineTo(left + near, y + height)
            if (piece.begins) {
                arcTo(Rect(left, y + height - 2 * near, left + 2 * near, y + height), 90f, 90f, false)
                arcTo(Rect(left, y, left + 2 * near, y + 2 * near), 180f, 90f, false)
            }
        }
        return Band(shape, rim, fill(y), edge(y), line)
    }

    private fun ribbon(one: Stretch, isHeld: Boolean): List<Band> = piecesOf(start, one.from, one.last).map { piece ->
        val height = row - 7f * density
        val body = if (one.isDraft) listOf(colors.lum.copy(alpha = 0.36f), colors.lum.copy(alpha = 0.18f))
            else listOf(mix(colors.depth, colors.lum, if (isHeld) 0.24f else 0.06f).copy(alpha = 0.62f), colors.depth.copy(alpha = 0.40f))
        band(piece, 3.5f * density, height, 5f * density, 16f * density, thin, { y -> Brush.verticalGradient(body, y, y + height) }) { y ->
            Brush.verticalGradient(
                0f to mix(colors.lum, colors.spec, 0.45f).copy(alpha = 0.58f), 0.35f to colors.lum.copy(alpha = 0.26f), 1f to colors.lum.copy(alpha = 0.22f), startY = y, endY = y + height,
            )
        }
    }

    private fun tide(one: Tide): List<Band> = piecesOf(start, one.from, one.last).map { piece ->
        val height = row - 10f * density
        val body = if (one.isLikely) listOf(garnet.copy(alpha = 0.09f), garnet.copy(alpha = 0.09f)) else listOf(garnet.copy(alpha = 0.42f), garnet.copy(alpha = 0.25f))
        val rim = if (one.isLikely) listOf(garnet.copy(alpha = 0.80f), garnet.copy(alpha = 0.80f)) else listOf(mix(garnet, colors.spec, 0.4f).copy(alpha = 0.60f), garnet.copy(alpha = 0.10f))
        band(
            piece, 5f * density, height, 5f * density, 15f * density, if (one.isLikely) dashed else thin,
            { y -> Brush.verticalGradient(body, y, y + height) }, { y -> Brush.verticalGradient(rim, y, y + height) },
        )
    }
}

/** The numbers with their signs: today in a ring unless the lens lies on it, a moon that turns, and a point for each kind of thing the day holds. */
private class NumberPainter(
    private val colors: LivingGlassColors, private val numbers: List<TextLayoutResult>, private val month: YearMonth, today: LocalDate?, notes: MonthNotes,
    moons: Map<Int, Float>, reach: ClosedRange<LocalDate>?, size: Size, private val density: Float,
) {
    private class Cell(val number: Int, val day: LocalDate, val x: Float, val y: Float, val strength: Float, val isToday: Boolean, val marks: List<Mark>, val moon: Path?)

    private val columns = size.width / 7f
    private val rows = size.height / 6f
    private val cells = List(SheetDays) { i ->
        val day = month.sheetStart().plusDays(i.toLong())
        val isOut = YearMonth.from(day) != month
        val isAway = reach != null && day !in reach
        Cell(
            day.dayOfMonth, day, columns * (i % 7 + 0.5f), rows * (i / 7), if (isAway) 0.30f else if (isOut) 0.52f else 1f, day == today, notes.marks[day].orEmpty(),
            if (isOut) null else moons[i]?.let(::litMoon),
        )
    }
    private val glow = Brush.radialGradient(
        0f to colors.lum.copy(alpha = 0.34f), 0.62f to colors.lum.copy(alpha = 0.20f), 1f to colors.lum.copy(alpha = 0f), center = Offset.Zero, radius = 22f * density,
    )
    private val line = Stroke(1.5f * density)

    fun paint(scope: DrawScope, pressed: Int, light: Float, dimmed: Float, lit: ((LocalDate) -> Boolean)?) = with(scope) {
        val middle = rows / 2f - 4.5f * density
        cells.forEachIndexed { i, cell ->
            val isLit = dimmed > 0f && lit?.invoke(cell.day) == true
            val strength = cell.strength * if (dimmed > 0f && !isLit) 1f - 0.55f * dimmed else 1f
            val y = cell.y + middle
            if (i == pressed && light > 0f) translate(cell.x, y) { drawCircle(glow, 22f * density, Offset.Zero, light) }
            if (isLit) drawCircle(colors.lum, 14.5f * density, Offset(cell.x, y), 0.26f * dimmed)
            if (cell.isToday) {
                translate(cell.x, y) { drawCircle(glow, 20f * density, Offset.Zero, 0.55f * strength) }
                drawCircle(colors.lum, 13.4f * density, Offset(cell.x, y), 0.82f * strength, line)
            }
            val number = numbers[cell.number - 1]
            val shrink = if (i == pressed) 1f - 0.1f * light else 1f
            scale(shrink, Offset(cell.x, y)) {
                drawText(number, colors.ink, Offset(cell.x - number.size.width / 2f, y - number.size.height / 2f), strength)
            }
            marks(cell, cell.y + rows / 2f + 13.2f * density, strength)
            cell.moon?.let { moon -> moon(moon, cell.x + 13.5f * density, cell.y + 3f * density, strength) }
        }
    }

    private fun DrawScope.marks(cell: Cell, y: Float, strength: Float) {
        val step = 9f * density
        var x = cell.x - step * (cell.marks.size - 1) / 2f
        for (mark in cell.marks) {
            when (mark) {
                Mark.YOURS -> drawCircle(colors.spec, 2.6f * density, Offset(x, y), strength)
                Mark.HERS -> drawCircle(colors.lum, 2.3f * density, Offset(x, y), strength, line)
                Mark.DATE -> rotate(45f, Offset(x, y)) {
                    val side = 5.2f * density
                    drawRect(colors.lum, Offset(x - side / 2f, y - side / 2f), Size(side, side), strength)
                }
            }
            x += step
        }
    }

    private fun DrawScope.moon(lit: Path, x: Float, y: Float, strength: Float) = translate(x, y) {
        scale(11f * density / 12f, Offset.Zero) {
            drawCircle(colors.spec, 5f, Offset(6f, 6f), 0.20f * strength)
            drawPath(lit, colors.spec, 0.92f * strength)
        }
    }
}

/** The days for those who listen. */
@Composable
private fun BoxScope.SpokenDays(
    start: LocalDate, chosen: LocalDate, today: LocalDate, notes: MonthNotes, reach: ClosedRange<LocalDate>?, onPick: (LocalDate) -> Unit, onHold: ((LocalDate) -> Unit)?,
) {
    Layout(
        {
            for (i in 0 until SheetDays) {
                val day = start.plusDays(i.toLong())
                if (reach != null && day !in reach) Spacer(Modifier) else Spacer(
                    Modifier.semantics {
                        contentDescription = spoken(day, today, notes)
                        selected = day == chosen
                        role = Role.Button
                        onClick { onPick(day); true }
                        if (onHold != null) onLongClick("更多") { onHold(day); true }
                    },
                )
            }
        },
        Modifier.matchParentSize(),
    ) { cells, room ->
        val high = room.maxHeight / 6
        val placed = cells.map { it.measure(Constraints.fixed(room.maxWidth / 7, high)) }
        layout(room.maxWidth, room.maxHeight) { placed.forEachIndexed { i, cell -> cell.place(i % 7 * room.maxWidth / 7, i / 7 * high) } }
    }
}

private fun spoken(day: LocalDate, today: LocalDate, notes: MonthNotes): String {
    val tide = notes.tides.find { day in it.from..it.last }
    return listOfNotNull(
        "${Words.sayDate(day)}，${Words.sayWeekday(day)}", if (day == today) "今天" else null, notes.counts[day]?.let { Words.howMany(it, "件事") },
        tide?.let { if (it.isLikely) "生理期可能来" else "生理期" },
    ).joinToString("，")
}
