package dev.kinbridge.ui.screens.dialogue

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.ToolStepStatus
import dev.kinbridge.ui.ToolStepUi
import dev.kinbridge.ui.screens.ToolDetail
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.keepLastLine
import dev.kinbridge.ui.theme.withNumerals
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** What parts one thing said from the next. When it was said stands in here, for a moment. */
internal val Gap = 20.dp

/** What you say stands to the right of this line. */
internal val MineBegins = 84.dp

/** What can be done with a turn; one object for all of them, so that a turn is drawn again only when it changes itself. */
@Stable
internal interface TurnDeeds {
    fun menuOf(row: TalkRow.Said): List<MenuItem>
    fun again(row: TalkRow.Mine)
    fun fetchRest()
    fun openLit(lit: Lit, at: Rect)
    fun openRest(row: TalkRow.Hers, at: Rect)
    fun goOn()
}

/** Kin，13:32: what a turn is called, for its menu and for those who listen. */
internal fun nameOf(row: TalkRow.Said): String {
    val who = if (row is TalkRow.Hers) "Kin" else Words.you
    return row.turn?.createdAtMs?.let { "$who，${Words.sayTime(it)}" } ?: who
}

/** Something new first makes room for itself; then it is there. What stood there before moves over. */
internal fun Modifier.makesRoom(isNew: Boolean, showsItself: Boolean = true): Modifier = composed {
    val isReduced = LocalReducedMotion.current
    val comes = remember { isNew }
    if (!comes) return@composed this
    val room = remember { Animatable(if (isReduced) 1f else 0f) }
    val light = remember { Animatable(if (showsItself) 0f else 1f) }
    LaunchedEffect(Unit) { room.animateTo(1f, LivingMotion.Words) }
    LaunchedEffect(Unit) { light.animateTo(1f, if (isReduced) LivingMotion.hush() else tween(280, 90)) }
    layout { measurable, constraints ->
        val all = measurable.measure(constraints)
        val high = (all.height * room.value.coerceIn(0f, 1f)).roundToInt()
        layout(all.width, high) { all.placeWithLayer(0, high - all.height) { alpha = light.value } }
    }
}

/** A finger that rests on it presses it down a little, before its menu comes. */
private fun Modifier.leansUnderAFinger(isMine: Boolean): Modifier = composed {
    var isHeld by remember { mutableStateOf(false) }
    val size = animateFloatAsState(if (isHeld) 0.98f else 1f, LivingMotion.Lens, label = "held")
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val isBrief = withTimeoutOrNull(120L) { waitForUpOrCancellation(PointerEventPass.Initial) ?: Unit }
            if (isBrief == null) {
                isHeld = true
                waitForUpOrCancellation(PointerEventPass.Initial)
            }
            isHeld = false
        }
    }.graphicsLayer {
        transformOrigin = TransformOrigin(if (isMine) 1f else 0f, 0.5f)
        scaleX = size.value
        scaleY = size.value
    }
}

/** The hour in the gap below a turn, for as long as it takes to read it. */
@Composable
private fun ToldTime(at: Long?, isTold: Boolean, isMine: Boolean, onOver: () -> Unit) {
    val there = animateFloatAsState(if (isTold) 1f else 0f, tween(if (isTold) 220 else 170), label = "told")
    LaunchedEffect(isTold) {
        if (isTold) {
            delay(3200)
            onOver()
        }
    }
    if (at == null || !isTold && there.value == 0f) return
    val type = LivingGlassTheme.typography
    BasicText(
        Words.sayTime(at),
        Modifier
            .layout { words, _ ->
                val all = words.measure(Constraints())
                layout(all.width, 0) { all.place(0, 1.dp.roundToPx()) }
            }
            .graphicsLayer {
                alpha = there.value
                translationY = (there.value - 1f) * 4.dp.toPx()
            }
            .padding(horizontal = if (isMine) 6.dp else 0.dp),
        type.small.withNumerals().copy(color = LivingGlassTheme.colors.ink2),
    )
}

/** One turn: its words, and below them whatever there is to say about them. */
@Composable
private fun Turn(
    row: TalkRow.Said, isNew: Boolean, showsItself: Boolean, isKept: Boolean, deeds: TurnDeeds,
    foot: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    val isMine = row is TalkRow.Mine
    var isTold by remember { mutableStateOf(false) }
    val at = row.turn?.createdAtMs
    val name = nameOf(row)
    val glow = LivingGlassTheme.colors.lum
    val kept = animateFloatAsState(if (isKept) 1f else 0f, tween(420), label = "kept")
    Column(
        Modifier
            .makesRoom(isNew, showsItself)
            .fillMaxWidth()
            .padding(start = if (isMine) MineBegins else 0.dp, end = if (isMine) 0.dp else 14.dp, bottom = Gap),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start,
    ) {
        Column(
            Modifier
                .leansUnderAFinger(isMine)
                .keptLight(glow, isMine) { kept.value }
                .holdsMenu(name) { deeds.menuOf(row) }
                .then(if (at == null) Modifier else Modifier.clickable(null, null, onClickLabel = "查看发送时间") { isTold = !isTold })
                .semantics(mergeDescendants = false) { contentDescription = if (isKept) "$name，记着" else name },
            horizontalAlignment = if (isMine) Alignment.End else Alignment.Start, content = content,
        )
        ToldTime(at, isTold, isMine) { isTold = false }
        foot()
    }
}

/** She keeps this: a point of light at its side. */
private fun Modifier.keptLight(light: Color, isMine: Boolean, share: () -> Float): Modifier = drawWithCache {
    val glow = Glow(light)
    onDrawBehind {
        val shown = share()
        if (shown <= 0.01f) return@onDrawBehind
        val at = Offset(if (isMine) -11.dp.toPx() else -12.dp.toPx(), if (isMine) size.height - 20.dp.toPx() else 14.dp.toPx())
        drawGlow(glow, at.x, at.y, 10.dp.toPx() * shown, 0.7f)
        drawCircle(light, 3.dp.toPx() * shown, at)
    }
}

@Composable
internal fun MyTurn(row: TalkRow.Mine, isNew: Boolean, isKept: Boolean, flight: Flight, deeds: TurnDeeds) {
    val flies = remember { isNew && flight.isFor(row.key, row.words) }
    val isLost = row.way == Way.LOST
    Turn(row, isNew, showsItself = !flies, isKept, deeds, foot = {
        Foot(isLost) { FootKey("发送失败，请重试", LivingGlassTheme.colors.warn) { deeds.again(row) } }
        Foot(row.way == Way.ON_ITS_WAY) { FootWords("发送中") }
    }) {
        row.carried?.let { Plate(it.origin, it.label) }
        Bubble(
            row.words,
            Modifier
                .onGloballyPositioned { if (flies) flight.lands(row.key, Rect(it.positionInRoot(), it.size.toSize())) }
                .graphicsLayer { alpha = if (flies && flight.carries(row.key)) 0f else if (isLost) 0.78f else 1f },
            isLost,
        )
    }
}

/** What you said, on a small piece of glass as wide as its longest line. */
@Composable
internal fun Bubble(words: String, modifier: Modifier = Modifier, isLost: Boolean = false, glass: () -> Float = { 1f }) {
    val colors = LivingGlassTheme.colors
    val set = remember(words) { keepLastLine(words, 3) }
    val lines = remember { arrayOfNulls<TextLayoutResult>(1) }
    BasicText(
        set,
        modifier
            .ownGlass(colors, LocalIsPale.current, isLost, glass)
            .layout { measurable, constraints ->
                val all = measurable.measure(constraints)
                val text = lines[0]
                val sides = 30.dp.roundToPx()
                val wide = if (text == null || text.lineCount < 2) all.width else (0 until text.lineCount).maxOf { ceil(text.getLineRight(it)).toInt() } + sides
                layout(wide.coerceIn(0, all.width), all.height) { all.place(0, 0) }
            }
            .padding(horizontal = 15.dp, vertical = 9.dp),
        myHand.copy(color = colors.ink), onTextLayout = { lines[0] = it },
    )
}

internal val myHand: TextStyle
    @Composable get() = LivingGlassTheme.typography.body.copy(fontSize = 15.5.sp, lineHeight = 23.5.sp, lineBreak = LineBreak.Heading)

/** The glass of your own words: lit from above, with one corner that points to you. */
private fun Modifier.ownGlass(colors: LivingGlassColors, isPale: Boolean, isLost: Boolean, share: () -> Float): Modifier = drawWithCache {
    val line = 1.dp.toPx()
    val round = CornerRadius(20.dp.toPx())
    val point = CornerRadius(7.dp.toPx())
    fun shape(inset: Float) = Path().apply { addRoundRect(RoundRect(Rect(inset, inset, size.width - inset, size.height - inset), round, round, point, round)) }
    val whole = shape(0f)
    val edge = shape(line / 2f)
    val body = if (isPale) Brush.verticalGradient(listOf(colors.ink.copy(alpha = 0.13f), colors.ink.copy(alpha = 0.10f)))
    else Brush.verticalGradient(listOf(colors.spec.copy(alpha = 0.19f), colors.spec.copy(alpha = 0.10f)))
    val rim = if (isLost) Brush.verticalGradient(listOf(colors.warn.copy(alpha = 0.70f), colors.warn.copy(alpha = 0.70f)))
    else if (isPale) Brush.verticalGradient(listOf(colors.ink.copy(alpha = 0.16f), colors.ink.copy(alpha = 0.08f)))
    else Brush.verticalGradient(0f to colors.spec.copy(alpha = 0.29f), 0.18f to colors.spec.copy(alpha = 0.13f), 1f to colors.spec.copy(alpha = 0.13f))
    val stroke = if (isLost) Stroke(line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))) else Stroke(line)
    onDrawBehind {
        val shown = share()
        if (shown <= 0.01f) return@onDrawBehind
        drawPath(whole, body, alpha = shown)
        drawPath(edge, rim, alpha = shown, style = stroke)
    }
}

/** What came along with the words: a small plate above them. */
@Composable
private fun Plate(origin: Origin, label: String) {
    val colors = LivingGlassTheme.colors
    val body = if (LocalIsPale.current) colors.ink.copy(alpha = 0.07f) else colors.spec.copy(alpha = 0.07f)
    Row(
        Modifier
            .padding(bottom = 6.dp)
            .drawBehind { drawRoundRect(body, cornerRadius = CornerRadius(14.dp.toPx())) }
            .padding(start = 9.dp, top = 5.dp, end = 12.dp, bottom = 5.dp),
        Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
    ) {
        GlassIcon(origin.icon, colors.ink2, 15.dp)
        BasicText(label, Modifier.weight(1f, fill = false), LivingGlassTheme.typography.small.copy(color = colors.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** What there is to know about what she said beyond its words. */
internal data class HerSide(
    val lit: List<Lit> = emptyList(), val open: Ref? = null,
    /** Her memories are being looked through. */
    val isAsked: Boolean = false,
    /** 还想起了两件事: what came to her mind without showing in the words. */
    val rest: String? = null,
    /** Nothing did. */
    val isBare: Boolean = false,
    val isKept: Boolean = false,
    /** You stopped her here. */
    val isCut: Boolean = false,
    /** What she is doing with these words now: 在念. */
    val reads: String? = null,
)

@Composable
internal fun HerTurn(row: TalkRow.Hers, isNew: Boolean, isWatched: Boolean, side: HerSide, isElsewhere: () -> Boolean, deeds: TurnDeeds) {
    // What stood there before is simply there; what is said from now on is written.
    var isWriting by remember { mutableStateOf(row.isLive || isNew && isWatched) }
    var isLate by remember { mutableStateOf(!isNew && row.words.isNotEmpty()) }
    LaunchedEffect(row.isLive) { if (row.isLive) isWriting = true }
    // Between the last letter and the answer as it is kept there is a moment without either.
    val last = remember { arrayOf("") }
    if (row.words.isNotEmpty()) last[0] = row.words
    val words = if (row.isLive) last[0] else row.words
    val asks = rememberPulse(side.isAsked)
    Turn(row, isNew, showsItself = words.isNotEmpty(), side.isKept, deeds, foot = {
        Foot(row.isBroken && !isWriting) { FootKey("回复中断，继续加载", LivingGlassTheme.colors.warn) { deeds.fetchRest() } }
        Foot(side.isCut && !row.isBroken && !isWriting) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FootWords("已停止")
                FootKey("接着说", LivingGlassTheme.colors.accent) { deeds.goOn() }
            }
        }
        Foot(side.rest != null) { side.rest?.let { FootKey(it, LivingGlassTheme.colors.accent) { deeds.openRest(row, it) } } }
        Foot(side.isBare) { FootWords("这句没用到以前的记忆") }
        Foot(side.reads != null) { side.reads?.let { FootWords(it) } }
    }) {
        Box(Modifier.graphicsLayer { alpha = asks() }.semantics { if (row.isLive) liveRegion = LiveRegionMode.Polite }) {
            if (isWriting) {
                Writing(words, isWhole = !row.isLive, isLate, isElsewhere, onDone = {
                    isWriting = false
                    isLate = true
                })
                if (words.isEmpty()) Thinking(Modifier.padding(start = 25.dp))
            } else HerWords(words, side.lit, side.open, onLit = deeds::openLit)
        }
    }
}

/** 1, or going up and down softly while something is asked for. */
@Composable
private fun rememberPulse(isOn: Boolean): () -> Float {
    val light = remember { Animatable(1f) }
    LaunchedEffect(isOn) {
        if (isOn) {
            delay(180)
            while (true) {
                light.animateTo(0.55f, tween(700))
                light.animateTo(1f, tween(700))
            }
        } else light.animateTo(1f, tween(240))
    }
    return remember { { light.value } }
}

/** A line below a turn that comes and goes. */
@Composable
private fun ColumnScope.Foot(isThere: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        isThere, enter = expandVertically(LivingMotion.sizes(187f, 24f)) + fadeIn(tween(240, 60)),
        exit = fadeOut(tween(LivingMotion.LeaveMs)) + shrinkVertically(tween(210)),
    ) { content() }
}

@Composable
private fun FootWords(words: String) = BasicText(
    words, Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, LivingGlassTheme.typography.small.copy(color = LivingGlassTheme.colors.ink2),
)

@Composable
private fun FootKey(words: String, colour: Color, onPress: (Rect) -> Unit) {
    // Written on pale glass the warm words would be lost.
    val ink = if (LocalIsPale.current) LivingGlassTheme.colors.ink else colour
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Box(
        Modifier.onGloballyPositioned { place[0] = it }.heightIn(min = 44.dp)
            .glassClickable(16.dp) { onPress(place[0]?.takeIf { it.isAttached }?.boundsInRoot() ?: Rect.Zero) }.padding(horizontal = 9.dp),
        Alignment.CenterStart,
    ) { BasicText(words, style = LivingGlassTheme.typography.small.copy(fontSize = 13.sp, color = ink)) }
}

/** 今天, 昨天, 12月28日. */
@Composable
internal fun DayLine(date: LocalDate, today: LocalDate, isNew: Boolean) = Box(
    Modifier.makesRoom(isNew).fillMaxWidth().padding(top = 8.dp, bottom = 16.dp), Alignment.Center,
) {
    // The web parts the same conversation with the same words.
    val says = if (date == today.minusDays(2)) "前天" else Words.sayDay(date, today)
    BasicText(says, style = LivingGlassTheme.typography.small.withNumerals().copy(color = LivingGlassTheme.colors.ink3))
}

internal fun repeatsDidHeader(says: String, steps: List<ToolStepUi>): Boolean =
    steps.size == 1 && steps[0].summary == says

internal fun canExpandDid(says: String, steps: List<ToolStepUi>): Boolean =
    steps.isNotEmpty() && (!repeatsDidHeader(says, steps) || steps[0].detail != null)

/** 她想了想温室的事. */
@Composable
internal fun DidLine(says: String, steps: List<ToolStepUi>, status: ToolStepStatus, isNew: Boolean) {
    var open by remember { mutableStateOf(false) }
    val colors = LivingGlassTheme.colors
    val style = LivingGlassTheme.typography.small.copy(color = colors.ink2)
    val repeatsHeader = repeatsDidHeader(says, steps)
    val expandable = canExpandDid(says, steps)
    Column(Modifier.makesRoom(isNew).fillMaxWidth().padding(end = 40.dp, bottom = 9.dp), Arrangement.spacedBy(6.dp)) {
        val toggle = if (!expandable) Modifier else Modifier.glassClickable(10.dp) { open = !open }
        Row(toggle.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BasicText(Words.toolStepGlyph(status), style = if (status == ToolStepStatus.ERROR) style.copy(color = colors.danger) else style)
            BasicText(says, Modifier.weight(1f, fill = false), style, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (expandable) BasicText(if (open) "▴" else "▾", style = style)
        }
        if (open && expandable) for (step in steps) {
            if (!repeatsHeader) BasicText("${Words.toolStepGlyph(step.status)}  ${step.summary}", style = style)
            step.detail?.let { ToolDetail(it) }
        }
    }
}

/** What is left of what was whispered. */
@Composable
internal fun ClearedLine(minutes: Int) = Row(
    Modifier.makesRoom(true).fillMaxWidth().padding(top = 4.dp, bottom = 18.dp), Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
) {
    val colors = LivingGlassTheme.colors
    GlassIcon(GlassIcons.Mist, colors.ink3, 15.dp)
    BasicText(
        if (minutes < 1) "刚才的悄悄话，没有留下" else "$minutes 分钟悄悄话，没有留下", Modifier.widthIn(max = 280.dp),
        LivingGlassTheme.typography.small.withNumerals().copy(color = colors.ink3),
    )
}
