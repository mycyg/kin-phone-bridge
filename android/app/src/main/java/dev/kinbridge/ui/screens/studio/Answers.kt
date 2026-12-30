package dev.kinbridge.ui.screens.studio

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.Claim
import dev.kinbridge.ui.Helper
import dev.kinbridge.ui.Quota
import dev.kinbridge.ui.RoomEvent
import dev.kinbridge.ui.RoomItem
import dev.kinbridge.ui.Weave
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.Frost
import dev.kinbridge.ui.art.FrostState
import dev.kinbridge.ui.art.Strand
import dev.kinbridge.ui.art.Threads
import dev.kinbridge.ui.art.Tie
import dev.kinbridge.ui.art.rememberFrostState
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalPlaceNow
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.LocalRimAngle
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.directionalBrush
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.glass.rubber
import dev.kinbridge.ui.screens.Sheet
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val PaneCorner = 18.dp
private val Gap = 12.dp
/** So much of the next answer looks in beside the one in front. */
private val LooksIn = 44.dp
/** An answer with more characters than this is read on a pane of its own. */
private const val LongAnswer = 460

/** Wiped over this much of its width, the glass is opened. */
private const val Enough = 0.34f

/** Where the frost begins: below the face and the name, however large that is set. */
private val crown: Dp @Composable get() = (38f + 24f * LocalDensity.current.fontScale).dp

/** How far a round of separate answers has come on this screen. */
private enum class Stage { SEALED, THAWING, OPEN }

/** One question, answered apart: behind frost until all are in, then one in front with the next looking in, and below them where they meet. */
@Composable
internal fun ApartRound(
    round: RoomItem.Answers, quotas: Map<String, Quota>, menuOf: (RoomEvent) -> List<MenuItem>, onUnseal: () -> Unit, onOpened: () -> Unit, onBelow: (Int) -> Unit, modifier: Modifier = Modifier,
) {
    val frost = rememberFrostState(isOpen = !round.sealed)
    val haptics = rememberLivingGlassHaptics()
    var stage by remember { mutableStateOf(if (round.sealed) Stage.SEALED else Stage.OPEN) }
    var isAsked by remember { mutableStateOf(false) }
    var isFresh by remember { mutableStateOf(false) }
    val hasWords = !round.sealed && round.answers.any { it.text != null }
    val opened by rememberUpdatedState(onOpened)
    // What the room begins with stands there from the first moment.
    var wasThere by remember { mutableStateOf(true) }
    // The light begins its way once there is something for it to bring out, wherever the seal was broken.
    LaunchedEffect(round.sealed, hasWords) {
        if (round.sealed) {
            // The host did not open it after all, or it has never been asked.
            isAsked = false
            stage = Stage.SEALED
            frost.freezeAgain()
        } else if (stage == Stage.SEALED) {
            if (!hasWords) delay(1_600)
            stage = Stage.THAWING
        }
    }
    // While the words are on their way the glass is already getting warm.
    LaunchedEffect(isAsked) {
        if (!isAsked || stage != Stage.SEALED) return@LaunchedEffect
        if (frost.thawed < 0.3f) animate(frost.thawed, 0.3f, animationSpec = tween(700)) { value, _ -> if (stage == Stage.SEALED) frost.wipe(value * 0.9f) }
        delay(6_000)
        if (stage == Stage.SEALED) {
            isAsked = false
            frost.freezeAgain()
        }
    }
    LaunchedEffect(stage) {
        if (stage != Stage.THAWING) return@LaunchedEffect
        opened()
        delay(120)
        isFresh = true
        frost.thaw()
        delay(1_650)
        stage = Stage.OPEN
    }
    fun open() {
        if (isAsked || !round.complete || !round.sealed) return
        isAsked = true
        haptics.click()
        onUnseal()
    }
    var chosen by remember { mutableStateOf<String?>(null) }
    val weave = round.weave
    val lit = remember(chosen, weave) { weave?.claims?.find { it.ref.raw == chosen } }
    val belt = rememberBelt(round.answers.size)
    var reading by remember { mutableStateOf<RoomEvent?>(null) }
    reading?.let { answer -> Sheet(answer.by?.name.orEmpty(), { reading = null }) { Prose(answer.text.orEmpty(), type.body.copy(fontSize = 16.sp, lineHeight = 27.sp)) } }
    Column(modifier.fillMaxWidth()) {
        Words(roundSays(round), Modifier.padding(start = 2.dp, bottom = 11.dp), type.label, glassColors.ink2)
        val isReduced = LocalReducedMotion.current
        AnimatedContent(
            stage != Stage.SEALED,
            transitionSpec = {
                (fadeIn(tween(if (isReduced) LivingMotion.HushMs else 200)) togetherWith fadeOut(tween(LivingMotion.LeaveMs)))
                    .using(SizeTransform(clip = false) { _, _ -> LivingMotion.sizes(273f, 30f) })
            },
            label = "answers",
        ) { isApart ->
            if (isApart) OpenAnswers(round, belt, frost.takeUnless { stage == Stage.OPEN }, quotas, { event -> lit?.let { quotesIn(event, it) } }, menuOf) { reading = it }
            else SealedAnswers(round, frost, quotas, isAsked, ::open)
        }
        if (round.sealed) {
            if (round.complete) LivingGlassButton("揭开看看", ::open, Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 50.dp), GlassButtonStyle.KEY, enabled = !isAsked)
        } else if (weave != null && stage == Stage.OPEN) ComesInBelow(wasThere, onBelow) { Meeting(round, weave, chosen, isFresh, belt) { chosen = it } }
        SideEffect { wasThere = false }
    }
}

/** Nobody has finished yet, or not everybody: nobody sees anything but the shadow of writing. */
@Composable
internal fun WritingRound(part: Part.Writing, quotas: Map<String, Quota>, modifier: Modifier = Modifier) {
    val frost = rememberFrostState()
    Column(modifier.fillMaxWidth()) {
        Words(writingSays(part), Modifier.padding(start = 2.dp, bottom = 11.dp), type.label, glassColors.ink2)
        PaneRow(part.seats.coerceIn(1, 5)) { index, from, across ->
            val done = index < part.written
            val who = if (done) part.ready.getOrNull(index) else part.names.getOrNull(index - part.written)
            FrostPane(who, null, who?.let { quotas[it.ref.raw]?.left }, isWriting = !done, if (done) 1f else 0.45f, frost, index, from, across)
        }
    }
}

/** All panes side by side, as narrow as they have to be, under one sheet of frost. A finger wipes it off. */
@Composable
private fun SealedAnswers(round: RoomItem.Answers, frost: FrostState, quotas: Map<String, Quota>, isAsked: Boolean, onOpen: () -> Unit) {
    val open by rememberUpdatedState(onOpen)
    val mayOpen by rememberUpdatedState(round.complete && round.sealed && !isAsked)
    val haptics = rememberLivingGlassHaptics()
    PaneRow(
        round.seats.coerceIn(1, 5),
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (!mayOpen) return@awaitEachGesture
                val tracker = VelocityTracker()
                val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                if (start == null) {
                    // Neither drawn sideways nor up and down: it was pressed.
                    if (currentEvent.changes.none { it.pressed } && currentEvent.changes.all { !it.isConsumed }) open()
                    return@awaitEachGesture
                }
                var way = start.position.x - down.position.x
                var wasEnough = false
                val ended = horizontalDrag(start.id) { change ->
                    tracker.addPointerInputChange(change)
                    way += change.positionChange().x
                    change.consume()
                    // It never comes off altogether before there is something to read behind it.
                    val share = (abs(way) / size.width).coerceAtMost(1f)
                    frost.wipe(0.52f * share * (2f - share))
                    val isEnough = share > Enough
                    if (isEnough && !wasEnough) haptics.tick()
                    wasEnough = isEnough
                }
                val speed = if (ended) tracker.calculateVelocity().x / density else 0f
                if (wasEnough || abs(speed) > 520f) open() else frost.freezeAgain()
            }
        },
    ) { index, from, across ->
        val answer = round.answers.getOrNull(index)
        FrostPane(answer?.by, answer?.missing(), answer?.by?.let { quotas[it.ref.raw]?.left }, isWriting = answer == null, if (answer == null) 0.4f else 1f, frost, index, from, across)
    }
}

@Composable
private fun PaneRow(count: Int, modifier: Modifier = Modifier, pane: @Composable (index: Int, from: Dp, across: Dp) -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth().height(114.dp + crown)) {
        val gap = 8.dp
        val wide = (maxWidth - gap * (count - 1)) / count
        val across = maxWidth
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            repeat(count) { index -> Box(Modifier.width(wide).fillMaxSize()) { pane(index, (wide + gap) * index, across) } }
        }
    }
}

@Composable
private fun FrostPane(
    who: Helper?, says: String?, left: Float?, isWriting: Boolean, written: Float, frost: FrostState, index: Int, from: Dp, across: Dp,
) {
    val colors = glassColors
    Box(Modifier.fillMaxSize().answerGlass()) {
        Frost(
            frost, LocalPlaceNow.current.season, Modifier.fillMaxSize(), written, crown, index + 1, from, across,
            sealedWords = listOfNotNull(who?.name, says ?: if (isWriting) "还在写" else "写完了，还封着").joinToString("，"),
        ) { }
        Column(Modifier.padding(start = 12.dp, top = 12.dp, end = 8.dp), Arrangement.spacedBy(6.dp)) {
            if (who != null) {
                FaceOf(who, left = left, isBusy = isWriting)
                Words(who.name, style = type.label, lines = 1)
            } else Words(if (isWriting) "还在写" else "写完了", style = type.label, color = colors.ink2, lines = 1)
            if (says != null) Words(says, style = type.small, color = colors.ink2, lines = 1)
        }
    }
}

/** The belt on which open answers lie: one stands in front, the next looks in. The finger draws it, and it comes to rest at the nearest. */
@Stable
internal class Belt(private val scope: CoroutineScope, private val count: Int) {
    val x = Animatable(0f)
    var front by mutableIntStateOf(0)
        private set
    var isReduced = false
    var room = 0f
    var wide = 0f
    var gap = 0f

    fun stop(index: Int): Float {
        val most = (count * wide + (count - 1) * gap - room).coerceAtLeast(0f)
        return -(index * (wide + gap) - (room - wide) / 2f).coerceIn(0f, most)
    }

    /** How near the answer at [index] is to standing in front, 0..1. */
    fun near(index: Int): Float {
        if (count < 2 || wide <= 0f) return 1f
        var at = 0f
        for (i in 0 until count - 1) {
            val here = stop(i)
            val next = stop(i + 1)
            if (x.value <= here) at = i + ((here - x.value) / (here - next).coerceAtLeast(1f)).coerceIn(0f, 1f)
        }
        return (1f - abs(index - at)).coerceIn(0f, 1f)
    }

    fun turnTo(index: Int, velocity: Float = 0f) {
        front = index.coerceIn(0, count - 1)
        scope.launch { x.animateTo(stop(front), if (isReduced) LivingMotion.hush() else LivingMotion.springOf(210f, 27f, 0.5f), velocity) }
    }

    fun follow(way: Float, from: Float, density: Float) {
        val to = from + way
        val last = stop(count - 1)
        val shown = if (to > 0f) rubber(to, 160f * density) else if (to < last) last + rubber(to - last, 160f * density) else to
        scope.launch { x.snapTo(shown) }
    }

    fun letGo(velocity: Float, density: Float) {
        val land = x.value + velocity * 0.16f
        var best = (0 until count).minBy { abs(stop(it) - land) }
        if (abs(velocity) > 500f * density) best = front - (if (velocity > 0f) 1 else -1)
        turnTo(best, velocity)
    }
}

@Composable
private fun rememberBelt(count: Int): Belt {
    val scope = rememberCoroutineScope()
    return remember(count) { Belt(scope, count.coerceAtLeast(1)) }.also { it.isReduced = LocalReducedMotion.current }
}

@Composable
private fun OpenAnswers(
    round: RoomItem.Answers, belt: Belt, frost: FrostState?, quotas: Map<String, Quota>, quotesOf: (RoomEvent) -> List<String>?, menuOf: (RoomEvent) -> List<MenuItem>, onRead: (RoomEvent) -> Unit,
) {
    val density = LocalDensity.current.density
    Layout(
        content = {
            round.answers.forEachIndexed { index, answer ->
                AnswerPane(answer, index, round.answers.size, answer.by?.let { quotas[it.ref.raw]?.left }, belt, frost, quotesOf(answer), { menuOf(answer) }) { onRead(answer) }
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(belt) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val tracker = VelocityTracker()
                    // Drawn to the right at the first answer, it is the room that goes.
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over -> if (belt.front > 0 || over < 0f) change.consume() }
                    if (start == null || !start.isConsumed) return@awaitEachGesture
                    val from = belt.x.value
                    var way = 0f
                    val ended = horizontalDrag(start.id) { change ->
                        tracker.addPointerInputChange(change)
                        way += change.positionChange().x
                        change.consume()
                        belt.follow(way, from, density)
                    }
                    belt.letGo(if (ended) tracker.calculateVelocity().x else 0f, density)
                }
            },
    ) { panes, constraints ->
        val wide = if (panes.size < 2) constraints.maxWidth else constraints.maxWidth - LooksIn.roundToPx()
        belt.room = constraints.maxWidth.toFloat()
        belt.wide = wide.toFloat()
        belt.gap = Gap.toPx()
        val high = panes.maxOf { it.maxIntrinsicHeight(wide) }
        val placed = panes.map { it.measure(Constraints.fixed(wide, high)) }
        layout(constraints.maxWidth, high) {
            placed.forEachIndexed { index, pane ->
                pane.placeWithLayer((index * (belt.wide + belt.gap)).toInt(), 0) {
                    translationX = belt.x.value
                    alpha = 0.46f + 0.54f * belt.near(index)
                }
            }
        }
    }
}

@Composable
private fun AnswerPane(
    answer: RoomEvent, index: Int, count: Int, left: Float?, belt: Belt, frost: FrostState?, quotes: List<String>?, menu: () -> List<MenuItem>, onRead: () -> Unit,
) {
    val by = answer.by ?: return
    val words = @Composable {
        val text = answer.text
        val isLong = text != null && (text.length > LongAnswer || text.count { it == '\n' } > 14)
        Column(Modifier.padding(start = 18.dp, top = 54.dp, end = 18.dp, bottom = if (isLong) 6.dp else 20.dp)) {
            if (text != null) Prose(
                text, type.body.copy(fontSize = 15.5.sp, lineHeight = 25.sp), if (isLong) Modifier.heightIn(max = 330.dp).endsSoftly() else Modifier,
                if (quotes != null && quotes.isEmpty()) glassColors.ink3 else glassColors.ink, quotes.orEmpty(),
            ) else answer.missing()?.let { Words(it, color = glassColors.ink2) }
            if (isLong) LivingGlassButton("读全文", onRead, Modifier.offset(x = (-14).dp), GlassButtonStyle.BARE)
        }
    }
    Box(
        Modifier
            .answerGlass(isFront = belt.front == index)
            .holdsMenu(Words.beside(by.name, "的回答"), menu)
            .pointerInput(index, belt) { detectTapGestures { if (belt.front != index) belt.turnTo(index) } }
            .semantics { if (count > 1) customActions = listOf(CustomAccessibilityAction("拿到前面来") { belt.turnTo(index); true }) },
    ) {
        if (frost == null) words()
        else Frost(frost, LocalPlaceNow.current.season, Modifier.fillMaxSize(), 1f, 46.dp, index + 1) { words() }
        Row(Modifier.padding(start = 16.dp, top = 15.dp, end = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            FaceOf(by, left = left)
            Words(by.name, style = type.body, lines = 1)
        }
    }
}

/** A warm hand was there and has gone again. */
private fun FrostState.freezeAgain() {
    if (thawed > 0.3f) wipe(0.27f)
    letGo(0f)
}

/** What a point stands for in one answer: its own words, none where it is not in there, null where nobody can tell. */
internal fun quotesIn(answer: RoomEvent, claim: Claim): List<String>? {
    if (claim.quotes.isEmpty()) return if (claim.by.any { it.ref == answer.by?.ref }) null else emptyList()
    return claim.quotes.filter { it.seq == answer.seq || it.seq == null && it.by.ref == answer.by?.ref }.map { it.text }
}

/** Text that goes on below fades where it is cut. */
private fun Modifier.endsSoftly(): Modifier = clipToBounds().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
    val goes = Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - 70.dp.toPx(), endY = size.height)
    onDrawWithContent {
        drawContent()
        drawRect(goes, blendMode = BlendMode.DstIn)
    }
}

/** The glass an answer is written on. */
@Composable
private fun Modifier.answerGlass(isFront: Boolean = false): Modifier {
    val colors = glassColors
    val angle = LocalRimAngle.current
    val light = animateFloatAsState(if (isFront) 1f else 0f, tween(260), label = "front")
    return clip(RoundedCornerShape(PaneCorner)).drawWithCache {
        val body = directionalBrush(size, angle, 0f to colors.spec.copy(alpha = 0.12f), 0.6f to colors.spec.copy(alpha = 0.045f), 1f to colors.spec.copy(alpha = 0.045f))
        val rim = directionalBrush(size, angle, 0f to colors.spec.copy(alpha = 0.46f), 0.4f to colors.spec.copy(alpha = 0.15f), 1f to colors.spec.copy(alpha = 0.09f))
        val width = 1.dp.toPx()
        val round = CornerRadius(PaneCorner.toPx() - width / 2f)
        val stroke = Stroke(width)
        val inside = Size(size.width - width, size.height - width)
        onDrawBehind {
            drawRect(body)
            drawRect(body, alpha = 0.5f * light.value)
            drawRoundRect(rim, Offset(width / 2f, width / 2f), inside, round, style = stroke)
        }
    }
}

/** Something that comes in below what one reads: first it is measured, then it is there, and the list has made room for it in that very moment. */
@Composable
private fun ComesInBelow(wasThere: Boolean, onBelow: (Int) -> Unit, content: @Composable () -> Unit) {
    val height = remember { intArrayOf(0) }
    var isMeasured by remember { mutableStateOf(wasThere) }
    val isThere = isMeasured
    Layout({ content() }) { measurables, constraints ->
        val parts = measurables.map { it.measure(constraints) }
        height[0] = parts.sumOf { it.height }
        layout(constraints.maxWidth, if (isThere) height[0] else 0) { if (isThere) parts.fold(0) { y, part -> part.place(0, y); y + part.height } }
    }
    if (isThere) return
    LaunchedEffect(Unit) {
        withFrameMillis { }
        onBelow(height[0])
        isMeasured = true
    }
}

/** 想到一起的地方: a thread for everybody, a knot wherever two say the same. Its words light up in the answers. */
@Composable
private fun Meeting(round: RoomItem.Answers, weave: Weave, chosen: String?, isFresh: Boolean, belt: Belt, onChoose: (String?) -> Unit) {
    val seats = remember(round.answers, weave) { (round.answers.mapNotNull { it.by } + weave.claims.flatMap { it.by }).distinctBy { it.ref } }
    val knots = remember(weave, seats) { weave.claims.map { knotOf(it, seats) } }
    if (knots.isEmpty()) return
    val strands = seats.map { Strand(it.name, signOf(it)) }
    val ties = remember(knots) { knots.map { Tie(it.key, it.says, it.by, it.note) } }
    val open = remember(weave.open) { openSays(weave.open) }
    fun light(key: String?) {
        onChoose(key)
        val by = knots.find { it.key == key }?.by ?: return
        if (belt.front !in by) by.firstOrNull()?.let(belt::turnTo)
    }
    Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
        Words("想到一起的地方", Modifier.padding(bottom = 14.dp), type.title3.copy(fontSize = 21.sp, lineHeight = 28.sp))
        Threads(strands, ties, chosen, ::light, onPick = { _, strand -> belt.turnTo(strand) }, isFresh = isFresh)
        if (open != null) Words("还没说清：$open", Modifier.padding(top = 6.dp), type.label, glassColors.ink2)
    }
}
