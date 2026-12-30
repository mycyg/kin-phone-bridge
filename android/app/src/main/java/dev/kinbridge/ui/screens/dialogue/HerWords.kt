package dev.kinbridge.ui.screens.dialogue

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.MovableLight
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.flow.first

/** Lines that are set one after the other, so that what is there stays where it is while more comes. */
internal val herHand: TextStyle
    @Composable get() = LivingGlassTheme.typography.voiceM.copy(fontSize = 17.sp, lineHeight = 29.sp, lineBreak = LineBreak.Simple)

/** She begins once your words have landed. */
private const val UntilTheyLand = 360

/** What she has said and what is written down: plain words, some of them lit. */
@Composable
internal fun HerWords(words: String, lit: List<Lit>, open: Ref?, modifier: Modifier = Modifier, onLit: (Lit, Rect) -> Unit = { _, _ -> }) {
    val colors = LivingGlassTheme.colors
    val set = remember(words) { written(words) }
    val pick by rememberUpdatedState(onLit)
    val spot = remember { WordsPlace() }
    val text = remember(set, lit) {
        if (lit.isEmpty()) return@remember set.text
        buildAnnotatedString {
            append(set.text)
            lit.forEach { one ->
                val from = set.placeOf(one.from)
                val to = set.placeOf(one.to)
                if (to > from) addLink(LinkAnnotation.Clickable(one.memory.raw, null) { pick(one, spot.boundsOf(from, to)) }, from, to)
            }
        }
    }
    val rises = remember { Animatable(0f) }
    LaunchedEffect(lit.isEmpty()) { rises.animateTo(if (lit.isEmpty()) 0f else 1f, tween(if (lit.isEmpty()) 170 else 720)) }
    val lines = remember(lit, set) { lit.map { LitLine(set.placeOf(it.from), set.placeOf(it.to), it.memory) } }
    BasicText(
        text, modifier.onGloballyPositioned { spot.at = it }.drawWithCache { underline(colors.lum, colors.depth, lines, open, spot) { rises.value } },
        herHand.copy(color = colors.ink), onTextLayout = { spot.layout = it },
    )
}

private class LitLine(val from: Int, val to: Int, val memory: Ref)

/** Where her words stand now, asked only when a phrase is touched or drawn. */
private class WordsPlace {
    var layout by mutableStateOf<TextLayoutResult?>(null)
    var at: LayoutCoordinates? = null

    fun boundsOf(from: Int, to: Int): Rect {
        val home = at?.takeIf { it.isAttached }?.positionInRoot() ?: return Rect.Zero
        val set = layout ?: return Rect.Zero
        val line = set.getLineForOffset(to - 1)
        val left = if (set.getLineForOffset(from) == line) set.getHorizontalPosition(from, true) else set.getLineLeft(line)
        return Rect(left, set.getLineTop(line), set.getHorizontalPosition(to, true), set.getLineBottom(line)).translate(home)
    }
}

/** A line of light under what came from a memory: it runs from the beginning of the phrase to its end, over the end of a line as well. */
private fun CacheDrawScope.underline(light: Color, deep: Color, lines: List<LitLine>, open: Ref?, place: WordsPlace, share: () -> Float): DrawResult {
    if (lines.isEmpty()) return onDrawWithContent { drawContent() }
    val ink = MovableLight.straight(0f to light, 1f to mix(deep, light, 0.46f))
    val glow = MovableLight.straight(0f to light.copy(alpha = 0.26f), 1f to light.copy(alpha = 0.10f))
    val thick = 1.5.dp.toPx()
    val below = 1.5.dp.toPx()
    return onDrawWithContent {
        val set = place.layout
        val shown = share()
        if (set != null && shown > 0f) for (one in lines) {
            val last = minOf(one.to, set.layoutInput.text.length)
            if (one.from >= last) continue
            val end = set.getLineForOffset(last - 1)
            for (line in set.getLineForOffset(one.from)..end) {
                val left = if (line == set.getLineForOffset(one.from)) set.getHorizontalPosition(one.from, true) else set.getLineLeft(line)
                val right = if (line == end) set.getHorizontalPosition(last, true).let { if (it <= left) set.getLineRight(line) else it } else set.getLineRight(line)
                val foot = set.getLineBottom(line) - below
                val wide = (right - left) * shown
                if (one.memory == open) drawRect(glow.along(left, 0f, right, 0f), Offset(left, set.getLineTop(line)), Size(wide, foot - set.getLineTop(line)))
                drawRect(ink.along(left, 0f, right, 0f), Offset(left, foot), Size(wide, thick))
            }
        }
        drawContent()
    }
}

/** So far down the lines are open. */
private fun row(hand: Hand, high: Float): Float = high * hand.lines.value

/** She is at it: first a small bead that breathes, then the point of light where her pen is. */
@Stable
private class Hand {
    var layout by mutableStateOf<TextLayoutResult?>(null)
        private set
    var at by mutableFloatStateOf(0f)

    /** The room of each line, with some to the sides for the light. */
    var rooms = emptyList<Rect>()
        private set

    /** The line she is in. */
    val line: Int
        get() {
            val words = layout?.takeIf { it.layoutInput.text.isNotEmpty() } ?: return 0
            return words.getLineForOffset((at - 1f).roundToInt().coerceIn(0, words.layoutInput.text.length - 1))
        }

    fun isSet(words: TextLayoutResult) {
        val wide = words.size.width.toFloat()
        rooms = List(words.lineCount) { Rect(-wide, words.getLineTop(it), wide * 2f, words.getLineBottom(it)) }
        layout = words
    }

    /** Runs while she thinks. */
    var breath by mutableFloatStateOf(0f)
    val lines = Animatable(1f)
}

/**
 * What she says while one looks on. The lines are set before the first letter shows, and the glass opens one line at a time.
 *
 * @param isLate she had begun before anybody was looking: go on where she is.
 * @param isElsewhere one reads further up: then no line is added, or what one reads would move.
 * @param onDone everything stands there, in the same place in which it is set from now on.
 */
@Composable
internal fun Writing(words: String, isWhole: Boolean, isLate: Boolean, isElsewhere: () -> Boolean, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LivingGlassTheme.colors
    val style = herHand
    val hand = remember { Hand() }
    val pen = remember { Pen(if (isLate) (words.length - Soft).coerceAtLeast(0f) else 0f) }
    val isReduced = LocalReducedMotion.current
    val now by rememberUpdatedState(words)
    val whole by rememberUpdatedState(isWhole)
    val done by rememberUpdatedState(onDone)
    val thinks = words.isEmpty()
    val think = animateFloatAsState(if (thinks) 1f else 0f, tween(320), label = "think")
    val comes = remember { Animatable(if (thinks && !isReduced) 0f else 1f) }
    LaunchedEffect(Unit) { comes.animateTo(1f, tween(300, UntilTheyLand)) }
    LaunchedEffect(isReduced) {
        var last = withFrameNanos { it }
        while (true) {
            val frame = withFrameNanos { it }
            val seconds = ((frame - last) / 1e9f).coerceAtMost(0.25f)
            last = frame
            if (now.isEmpty()) {
                if (!isReduced) hand.breath += seconds
                continue
            }
            if (isReduced) hand.at = if (whole) now.length + Soft else now.length.toFloat()
            else {
                pen.step(seconds, now, whole)
                hand.at = pen.at
            }
            if (whole && hand.at >= now.length + Soft) break
        }
        snapshotFlow { isElsewhere() || hand.lines.isRunning }.first { !it }
        done()
    }
    val set = remember(words, isWhole) { written(words, isWhole) }
    val line by remember { derivedStateOf { hand.line } }
    LaunchedEffect(line) {
        if (isElsewhere()) snapshotFlow { isElsewhere() }.first { !it }
        hand.lines.animateTo(line + 1f, tween(if (isReduced) 0 else 240))
    }
    BasicText(
        set.text,
        // As wide as its room even while it is empty: without a size nothing can be painted with light.
        modifier
            .fillMaxWidth()
            .semantics { if (words.isEmpty()) contentDescription = "她在想" }
            .layout { measurable, constraints ->
                val all = measurable.measure(constraints)
                val row = style.lineHeight.toPx()
                val high = ceil(row * hand.lines.value).toInt().coerceIn(row.toInt(), maxOf(all.height, row.toInt()))
                layout(all.width, high) { all.place(0, 0) }
            }
            .drawWithContent {
                val room = 12.dp.toPx()
                clipRect(-room, -room, size.width + room, row(hand, style.lineHeight.toPx()) + room) { this@drawWithContent.drawContent() }
            }
            .drawWithCache { byHand(hand, colors.lum, colors.spec, colors.depth, style.lineHeight.toPx(), { think.value }) { comes.value } },
        style.copy(color = colors.ink), onTextLayout = hand::isSet,
    )
}

private fun CacheDrawScope.byHand(hand: Hand, light: Color, bright: Color, deep: Color, row: Float, think: () -> Float, comes: () -> Float): DrawResult {
    val glow = Glow(light)
    val wet = MovableLight.straight(0f to Color.Black, 1f to Color.Transparent)
    val layer = Paint()
    val heart = MovableLight.round(0f to mix(light, bright, 0.7f), 0.55f to mix(deep, light, 0.6f), 1f to mix(deep, light, 0.25f))
    return onDrawWithContent {
        val set = hand.layout
        val thought = think()
        var x = 7.5.dp.toPx()
        var y = row / 2f
        if (set != null && set.layoutInput.text.isNotEmpty()) {
            val length = set.layoutInput.text.length
            inkUpTo(set, hand, length, wet, layer)
            val letter = (hand.at - 1f).roundToInt().coerceIn(0, length - 1)
            val line = set.getLineForOffset(letter)
            val dry = (hand.at - 2f).coerceAtLeast(0f)
            x = x * thought + (1f - thought) * (placeOf(set, dry, line) + 5.dp.toPx())
            y = set.getLineTop(line) + row / 2f
        }
        val leaves = comes() * if (set == null || set.layoutInput.text.isEmpty()) 1f else ((set.layoutInput.text.length + Soft - hand.at) / Soft).coerceIn(0f, 1f)
        val breath = 0.5f + 0.5f * sin(hand.breath * 2f * PI.toFloat() / 1.9f)
        val radius = (3.5f + (4f - 1.4f * breath) * thought).dp.toPx() * (0.4f + 0.6f * leaves)
        drawGlow(glow, x, y, radius * (2.6f + 0.4f * breath), (0.55f + 0.25f * breath) * leaves)
        drawCircle(heart.around(x, y - radius * 0.2f, radius), radius, Offset(x, y), alpha = leaves)
    }
}

/** Where a pen stands that is [letter] letters far, in the line it is in. */
private fun placeOf(set: TextLayoutResult, letter: Float, line: Int): Float {
    val from = set.getLineStart(line)
    val to = set.getLineEnd(line)
    val at = letter.coerceIn(from.toFloat(), to.toFloat())
    val before = floor(at).toInt()
    val left = if (before >= to) set.getLineRight(line) else set.getHorizontalPosition(before, true)
    val right = if (before + 1 >= to) set.getLineRight(line) else set.getHorizontalPosition(before + 1, true)
    return left + (right - left) * (at - before)
}

/** Draws what is written, with the last letters still coming up. */
private fun ContentDrawScope.inkUpTo(set: TextLayoutResult, hand: Hand, length: Int, wet: MovableLight, layer: Paint) {
    val at = hand.at
    if (at >= length + Soft) return drawContent()
    val dry = (at - Soft).coerceAtLeast(0f)
    val first = set.getLineForOffset(floor(dry).toInt().coerceIn(0, length - 1))
    val last = set.getLineForOffset((ceil(at).toInt() - 1).coerceIn(0, length - 1))
    val self = this
    if (first > 0) clipRect(-size.width, 0f, size.width * 2f, set.getLineTop(first)) { self.drawContent() }
    for (line in first..last) {
        val box = hand.rooms[line]
        val from = set.getLineStart(line).toFloat()
        val to = set.getLineEnd(line).toFloat()
        // The ink runs out over nine letters, which may begin in the line above.
        val head = placeOf(set, at.coerceIn(from, to), line)
        val tail = placeOf(set, dry.coerceIn(from, to), line)
        val canvas = drawContext.canvas
        canvas.saveLayer(box, layer)
        clipRect(box.left, box.top, box.right, box.bottom) { self.drawContent() }
        val wide = (head - tail).coerceAtLeast(1f)
        val a = inkOn(dry.coerceIn(from, to), at)
        val b = inkOn(at.coerceIn(from, to), at)
        // Along the line the gradient goes from a to b; it is laid out so that it reaches full ink and none at its ends.
        val step = if (a - b > 0.01f) wide / (a - b) else wide
        val begin = tail - step * (1f - a)
        drawRect(wet.along(begin, 0f, begin + step, 0f), box.topLeft, box.size, blendMode = BlendMode.DstIn)
        canvas.restore()
    }
}

/** The words she says it with while nothing can be read yet, beside the small bead. */
@Composable
internal fun Thinking(modifier: Modifier = Modifier) {
    val colors = LivingGlassTheme.colors
    val there = remember { Animatable(0f) }
    LaunchedEffect(Unit) { there.animateTo(1f, tween(260, UntilTheyLand + 80)) }
    BasicText("在想", modifier.graphicsLayer { alpha = there.value }, herHand.copy(color = colors.ink3))
}
