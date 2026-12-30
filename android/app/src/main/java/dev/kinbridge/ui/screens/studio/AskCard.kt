package dev.kinbridge.ui.screens.studio

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.Approval
import dev.kinbridge.ui.Helper
import dev.kinbridge.ui.Question
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.LocalRimAngle
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.directionalBrush
import dev.kinbridge.ui.glass.fadesAtItsEnds
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.word
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Something that waits for a word from you. */
@Immutable
internal sealed interface Asked {
    val ref: Ref
    @Immutable data class Nod(val approval: Approval, val unseen: Unseen? = null) : Asked { override val ref get() = approval.ref }
    @Immutable data class Word(val question: Question) : Asked { override val ref get() = question.ref }
}

/** 不行, 允许这一次, 这件事里都允许. */
internal enum class Verdict { NO, ONCE, FOR_THE_TASK }

private val CardCorner = 24.dp

/** The light of an answered card runs this long before the card folds. */
private const val LightMs = 210L

/** An answered card is gone well before this. */
private const val StillHereMs = 2_500L

/** A card that has just come up under the finger does not take the second half of a double tap. */
private const val JustCameMs = 420L

/** By then what was unfolded has its full height. */
private const val UnfoldedMs = 320L

/** The brightest glass on the page: who wants what, what it means, and the keys to answer with. */
@Composable
internal fun AskCard(
    asked: Asked, left: Float?, others: Int, onVerdict: (Verdict) -> Unit, onExplain: () -> Unit, onPick: (String) -> Unit, onNext: () -> Unit, modifier: Modifier = Modifier,
) {
    val haptics = rememberLivingGlassHaptics()
    val scope = rememberCoroutineScope()
    val isReduced = LocalReducedMotion.current
    val light = remember(asked.ref) { Animatable(0f) }
    var touch by remember { mutableStateOf(Offset.Unspecified) }
    var isYes by remember(asked.ref) { mutableStateOf(false) }
    var isAnswered by remember(asked.ref) { mutableStateOf(false) }
    val came = remember(asked.ref) { System.currentTimeMillis() }
    // The card gives its light to the key that was pressed, and only then the answer goes.
    fun answer(yes: Boolean, act: () -> Unit) {
        if (isAnswered || System.currentTimeMillis() - came < JustCameMs) return
        isAnswered = true
        isYes = yes
        if (yes) haptics.click() else haptics.lowTick()
        scope.launch {
            if (!isReduced) {
                launch { light.animateTo(1f, tween(460, easing = Spreading)) }
                delay(LightMs)
            }
            act()
            // Still here after that: the answer did not arrive, and can be given once more.
            delay(StillHereMs)
            isAnswered = false
            light.snapTo(0f)
        }
    }
    Column(
        modifier
            .fillMaxWidth()
            .pointerInput(Unit) { awaitEachGesture { touch = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position } }
            .brightGlass({ if (isYes) light.value else 0f }, { if (isAnswered && !isYes) 0.4f else 1f }) { touch }
            .then(if (isOnItsSide()) Modifier.padding(14.dp, 11.dp, 10.dp, 10.dp) else Modifier.padding(16.dp, 15.dp, 14.dp, 14.dp))
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        // On its side the card has little height: its keys stay, and its words go by above them.
        val read = rememberScrollState()
        val words = if (isOnItsSide()) Modifier.weight(1f, fill = false).fadesAtItsEnds(read).verticalScroll(read) else Modifier
        when (asked) {
            is Asked.Nod -> {
                val approval = asked.approval
                val isHere = asked.unseen != Unseen.FAR
                Column(words) {
                    AskHead(approval.by, approval.text, asked.unseen?.says ?: approval.consequence, left, others, onNext)
                    if (isHere) approval.command?.let { WhatWillRun(it.text, standsOpen = !approval.isTold, Modifier.padding(start = if (approval.by == null) 0.dp else 34.dp)) }
                }
                if (isHere) NodKeys(approval, asked.unseen == null, { verdict -> answer(verdict != Verdict.NO) { onVerdict(verdict) } }, { answer(false, onExplain) })
            }
            is Asked.Word -> {
                val question = asked.question
                Column(words) { AskHead(question.by, question.text ?: Words.beside(question.by.name, "想问你一件事"), null, left, others, onNext) }
                Picks(question) { choice -> answer(true) { onPick(choice) } }
            }
        }
    }
}

@Composable
private fun AskHead(by: Helper?, says: String, then: String?, left: Float?, others: Int, onNext: () -> Unit) {
    val colors = glassColors
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (by != null) FaceOf(by, Modifier.padding(top = 1.dp), 30.dp, left, isBusy = true)
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Words(says, style = if (isOnItsSide()) type.voiceL.copy(fontSize = 17.sp, lineHeight = 23.sp) else type.voiceL.copy(fontSize = 18.sp, lineHeight = 26.sp))
            if (then != null) Words(then, style = type.label, color = colors.ink2)
        }
        if (others > 0) Box(
            Modifier.glassKey(colors, 16.dp).glassClickable(16.dp, onClick = onNext).heightIn(min = 32.dp).padding(horizontal = 12.dp),
            Alignment.Center,
        ) { Words("还有 $others 件", style = type.small, lines = 1) }
    }
}

@Composable
private fun NodKeys(approval: Approval, isRead: Boolean, onVerdict: (Verdict) -> Unit, onExplain: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = if (approval.command == null) 14.dp else if (isOnItsSide()) 0.dp else 6.dp), Arrangement.spacedBy(8.dp)) {
        LivingGlassButton("不行", { onVerdict(Verdict.NO) }, Modifier.weight(1f).heightIn(min = 50.dp))
        // The bright key is for what one has been able to read.
        if (isRead) SplitKey(approval, onVerdict, onExplain, Modifier.weight(1.75f))
        else LivingGlassButton("不看也允许", { onVerdict(Verdict.ONCE) }, Modifier.weight(1.75f).heightIn(min = 50.dp))
    }
}

/** 到底会执行什么: the very words that would run, for whoever wants to see them. They stand open from the beginning where the title alone does not tell enough, but no higher than six lines. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WhatWillRun(command: String, standsOpen: Boolean, modifier: Modifier = Modifier) {
    val colors = glassColors
    var isOpen by remember(command, standsOpen) { mutableStateOf(standsOpen) }
    val turn = animateFloatAsState(if (isOpen) 90f else 0f, movesBy(LivingMotion.Lens), label = "what")
    val isLying = isOnItsSide()
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(isOpen) {
        if (!isLying || !isOpen || standsOpen) return@LaunchedEffect
        delay(UnfoldedMs)
        view.bringIntoView()
    }
    Column(Modifier.bringIntoViewRequester(view)) {
        Row(
            modifier.glassClickable(14.dp) { isOpen = !isOpen }.semantics { stateDescription = if (isOpen) "展开着" else "收着" }.heightIn(min = 48.dp).padding(start = 6.dp, end = 14.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            GlassIcon(GlassIcons.ChevronRight, colors.ink2, Modifier.width(14.dp).graphicsLayer { rotationZ = turn.value })
            Words("到底会执行什么", style = type.label, color = colors.ink2, lines = 1)
        }
        Grows(isOpen) { CodeWell(command, Modifier.padding(top = 2.dp, bottom = 8.dp).semantics { contentDescription = "会执行 $command" }, wraps = true, most = if (isLying) Dp.Infinity else if (standsOpen) 130.dp else 170.dp) }
    }
}

/** One key in two halves: yes to this, and what else yes can mean. */
@Composable
private fun SplitKey(approval: Approval, onVerdict: (Verdict) -> Unit, onExplain: () -> Unit, modifier: Modifier = Modifier) {
    val menus = LocalMenus.current
    val colors = glassColors
    Row(modifier.heightIn(min = 50.dp).lightBelow(), Arrangement.spacedBy(1.5.dp)) {
        Box(Modifier.weight(1f).heightIn(min = 50.dp).solidHalf(isFirst = true) { onVerdict(Verdict.ONCE) }.padding(horizontal = 10.dp), Alignment.Center) {
            Words("允许这一次", style = type.body.copy(fontWeight = FontWeight.Medium, textAlign = TextAlign.Center), color = colors.onSolid, lines = 2)
        }
        Box(
            Modifier.width(50.dp).heightIn(min = 50.dp).solidHalf(isFirst = false) {
                val forTheTask = when {
                    approval.mayAllowForTask -> MenuItem("这件事里都允许", GlassIcons.Check, "同样的事不再问") { onVerdict(Verdict.FOR_THE_TASK) }
                    approval.asksEachTime -> MenuItem("这件事里都允许", GlassIcons.Check, "这一步每次都得问", isEnabled = false)
                    else -> null
                }
                menus.open("别的回答", listOfNotNull(forTheTask, MenuItem("不行，说说原因", GlassIcons.Reply, opensGroup = forTheTask != null, act = onExplain)))
            }.semantics { contentDescription = "别的回答" },
            Alignment.Center,
        ) { GlassIcon(GlassIcons.ChevronDown, colors.onSolid, 17.dp) }
    }
}

@Composable
private fun Modifier.solidHalf(isFirst: Boolean, onPress: () -> Unit): Modifier {
    val colors = glassColors
    val shape = if (isFirst) RoundedCornerShape(25.dp, 6.dp, 6.dp, 25.dp) else RoundedCornerShape(6.dp, 25.dp, 25.dp, 6.dp)
    return clip(shape).drawWithCache {
        val body = Brush.verticalGradient(listOf(lerp(colors.spec, colors.lum, 0.62f), lerp(colors.depth, colors.lum, 0.90f)))
        val edge = Brush.verticalGradient(0f to colors.spec.copy(alpha = 0.85f), 0.12f to colors.spec.copy(alpha = 0f))
        onDrawBehind {
            drawRect(body)
            drawRect(edge)
        }
    }.glassClickable(6.dp, onClick = onPress)
}

/** The light the solid key throws under itself. */
@Composable
private fun Modifier.lightBelow(): Modifier {
    val colour = glassColors.lum
    val glow = remember(colour) { Glow(colour) }
    return drawWithCache {
        val reach = Size(size.width * 0.62f, size.height * 0.95f)
        onDrawBehind { drawOval(glow.brush.around(size.width / 2f, size.height * 0.62f, reach.width, reach.height), Offset(size.width / 2f - reach.width, size.height * 0.62f - reach.height), Size(reach.width * 2f, reach.height * 2f), 0.34f) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Picks(question: Question, onPick: (String) -> Unit) {
    val choices = remember(question) { listOfNotNull(question.asksFor?.let { "可以，${it.word}吧" }) + choicesIn(question.text) }
    if (choices.isEmpty()) return Spacer(Modifier.height(2.dp))
    FlowRow(Modifier.fillMaxWidth().padding(start = 42.dp, top = 13.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        choices.forEach { choice -> LivingGlassButton(choice, { onPick(choice) }, Modifier.heightIn(min = 48.dp)) }
    }
}

private val Spreading = CubicBezierEasing(0.2f, 0.6f, 0.3f, 1f)

/** Glass full of the light of the place. [spread] is how far the light has run out from [from], [strength] how bright it still is. */
@Composable
private fun Modifier.brightGlass(spread: () -> Float, strength: () -> Float, from: () -> Offset): Modifier {
    val colors = glassColors
    val angle = LocalRimAngle.current
    val burst = remember(colors) { Glow(mix(colors.lum, colors.spec, 0.5f)) }
    val below = remember(colors) { Glow(colors.lum) }
    return drawBehind {
        // What it throws on the pane under it.
        val high = 26.dp.toPx()
        drawOval(below.brush.around(size.width / 2f, size.height, size.width * 0.52f, high), Offset(-size.width * 0.02f, size.height - high), Size(size.width * 1.04f, high * 2f), 0.30f * strength())
    }.clip(RoundedCornerShape(CardCorner)).drawWithCache {
        val body = directionalBrush(size, angle, 0f to colors.lum.copy(alpha = 0.31f), 0.58f to colors.lum.copy(alpha = 0.14f), 1f to colors.lum.copy(alpha = 0.14f))
        val width = 1.dp.toPx()
        val line = Stroke(width)
        val corner = CornerRadius(CardCorner.toPx() - width / 2f)
        val edge = Brush.verticalGradient(0f to lerp(colors.lum, colors.spec, 0.55f).copy(alpha = 0.74f), 0.16f to colors.lum.copy(alpha = 0.50f), 1f to colors.lum.copy(alpha = 0.50f))
        val inside = Size(size.width - width, size.height - width)
        onDrawBehind {
            drawRect(colors.plane, alpha = 0.40f)
            drawRect(body, alpha = strength())
            drawRoundRect(edge, Offset(width / 2f, width / 2f), inside, corner, strength(), line)
            val far = spread()
            val at = from()
            if (far > 0f && at.x.isFinite()) {
                val radius = (0.10f + far * 1.5f) * size.width
                drawCircle(burst.brush.around(at.x, at.y, radius), radius, at, if (far < 0.25f) far * 3f else 0.75f - 0.65f * (far - 0.25f) / 0.75f)
            }
        }
    }
}

/** The place above the field where a card comes up, and from which it is gone once it is answered; the next one takes its place. */
@Composable
internal fun AskPlace(asked: Asked?, modifier: Modifier = Modifier, card: @Composable (Asked) -> Unit) {
    val isReduced = LocalReducedMotion.current
    AnimatedContent(
        asked, modifier.fillMaxWidth(), contentKey = { one -> one?.let { it.ref to ((it as? Asked.Nod)?.unseen == Unseen.FAR) } }, contentAlignment = Alignment.BottomCenter, label = "asked",
        transitionSpec = {
            if (isReduced) fadeIn(LivingMotion.hush()) togetherWith fadeOut(LivingMotion.hush()) using null
            else (fadeIn(tween(240, 70)) + slideInVertically(tween(320, easing = Spreading)) { it / 6 }) togetherWith fadeOut(tween(LivingMotion.LeaveMs)) using SizeTransform(clip = false) { _, _ -> LivingMotion.sizes(273f, 30f) }
        },
    ) { one -> if (one != null) card(one) else Spacer(Modifier.fillMaxWidth()) }
}
