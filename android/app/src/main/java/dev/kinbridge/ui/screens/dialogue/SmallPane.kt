package dev.kinbridge.ui.screens.dialogue

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.Memory
import dev.kinbridge.ui.RecalledMemory
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.LocalShellSpace
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.glass.messageGlass
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.keepLastLine
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.roundToInt

/** What the small pane is about, and the words it belongs to, in px of the root. */
@Immutable
internal sealed interface Small {
    val at: Rect

    /** Where a phrase came from; several when none of them shows in the words. */
    data class Source(val memories: List<Ref>, override val at: Rect) : Small

    /** She understood it wrong: this is how it was. */
    data class Wrong(val row: TalkRow.Said, override val at: Rect) : Small
}

/** What can be done about a memory from here. */
internal interface MemoryDeeds {
    fun correct(memory: Memory, text: String, onDone: () -> Unit)
    fun leaveOut(one: RecalledMemory)
    fun hush(one: RecalledMemory)
    fun forget(one: RecalledMemory)
    fun correct(row: TalkRow.Said, text: String, onDone: () -> Unit)
}

/** A small pane that grows from the words it is about, and stays clear of the keyboard. */
@Composable
internal fun SmallPane(small: Small?, memories: List<RecalledMemory>, deeds: MemoryDeeds, onClose: () -> Unit) {
    var shown by remember { mutableStateOf(small) }
    val there = remember { Animatable(0f) }
    val isReduced = LocalReducedMotion.current
    LaunchedEffect(small) {
        if (small != null) {
            shown = small
            there.animateTo(1f, if (isReduced) LivingMotion.hush() else LivingMotion.springOf(340f, 28.8f))
        } else {
            there.animateTo(0f, tween(LivingMotion.LeaveMs))
            shown = null
        }
    }
    val what = shown ?: return
    val shell = LocalShellSpace.current
    val keyboard = WindowInsets.ime
    val held = heldByBack(small != null, onClose)
    Box(Modifier.fillMaxSize()) {
        if (small != null) Spacer(Modifier.matchParentSize().pointerInput(onClose) { detectTapGestures { onClose() } }.clearAndSetSemantics { })
        Column(
            Modifier
                .layout { pane, screen ->
                    val edge = 14.dp.roundToPx()
                    val most = screen.maxWidth - 2 * edge
                    val all = pane.measure(Constraints(minWidth = minOf(248.dp.roundToPx(), most), maxWidth = minOf(344.dp.roundToPx(), most)))
                    val gap = 10.dp.roundToPx()
                    val low = screen.maxHeight - max(keyboard.getBottom(this), shell.dockFoot.roundToPx()) - gap
                    val head = shell.head.roundToPx() + gap
                    // What comes before the words stays in sight, as long as there is room below them.
                    val isAbove = what.at.bottom + gap + all.height > low && what.at.top - gap - all.height >= head
                    val x = (what.at.center.x - all.width / 2f).roundToInt().coerceIn(edge, max(edge, screen.maxWidth - edge - all.width))
                    val y = (if (isAbove) what.at.top - gap - all.height else what.at.bottom + gap).roundToInt().coerceIn(head, max(head, low - all.height))
                    layout(screen.maxWidth, screen.maxHeight) {
                        all.placeWithLayer(x, y) {
                            val share = there.value
                            alpha = share.coerceIn(0f, 1f)
                            if (!isReduced) {
                                transformOrigin = TransformOrigin(((what.at.center.x - x) / all.width).coerceIn(0f, 1f), if (isAbove) 1f else 0f)
                                scaleX = (0.88f + 0.12f * share) * (1f - 0.08f * held())
                                scaleY = scaleX
                            }
                        }
                    }
                }
                .background(LivingGlassTheme.colors.depth.copy(alpha = 0.90f), RoundedCornerShape(24.dp))
                .messageGlass(24.dp)
                .pointerInput(Unit) { detectTapGestures { } }
                .semantics {
                    paneTitle = if (what is Small.Source) "这是从哪儿来的" else "改一改她记的"
                    dismiss { onClose(); true }
                }
                .padding(18.dp, 16.dp, 18.dp, 8.dp),
        ) {
            when (what) {
                is Small.Source -> Source(memories.filter { it.memory.ref in what.memories }, deeds, onClose)
                is Small.Wrong -> Correction("", { text, done -> deeds.correct(what.row, text, done) }, onClose)
            }
        }
    }
}

/** 11月14日，你私下跟她说的. */
private fun comesFrom(memory: Memory, now: Long, zone: ZoneId): String {
    val day = memory.at?.let { Words.sayDay(Instant.ofEpochMilli(it).atZone(zone).toLocalDate(), Instant.ofEpochMilli(now).atZone(zone).toLocalDate()) }
    return listOfNotNull(day, memory.from?.let { if (it.endsWith("说")) it + "的" else it }).joinToString("，")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Source(found: List<RecalledMemory>, deeds: MemoryDeeds, onClose: () -> Unit) {
    val colors = LivingGlassTheme.colors
    val type = LivingGlassTheme.typography
    var index by remember { mutableIntStateOf(0) }
    var isWrong by remember { mutableStateOf(false) }
    val one = found.getOrNull(index % max(1, found.size)) ?: return
    val memory = one.memory
    if (isWrong) return Correction(memory.text, { text, done -> deeds.correct(memory, text, done) }) { isWrong = false }
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
            BasicText(keepLastLine(memory.text), style = type.body.copy(color = colors.ink, fontSize = 15.sp, lineHeight = 23.sp))
            val from = remember(memory) { comesFrom(memory, System.currentTimeMillis(), ZoneId.systemDefault()) }
            if (from.isNotEmpty()) BasicText(from, style = type.small.copy(color = colors.ink2))
        }
        if (found.size > 1) RoundKey(GlassIcons.ChevronRight, "下一件", { index++ })
    }
    FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(2.dp)) {
        if (one.mayCorrect) Act("记错了") { isWrong = true }
        if (one.mayLeaveOut) Act(if (one.leftOut) "这次可以提" else "这次先不提") { deeds.leaveOut(one) }
        if (one.mayQuiet) Act(if (memory.quiet) "可以再提" else "别再提") { deeds.hush(one) }
        if (one.mayForget) Act("忘掉", isDanger = true) { deeds.forget(one) }
    }
}

@Composable
private fun Act(words: String, isDanger: Boolean = false, onPress: () -> Unit) = LivingGlassButton(words, onPress, style = GlassButtonStyle.BARE, danger = isDanger)

/** The sentence as she keeps it, to be put right. */
@Composable
private fun Correction(before: String, save: (String, () -> Unit) -> Unit, onLeave: () -> Unit) {
    val colors = LivingGlassTheme.colors
    val hand = LivingGlassTheme.typography.body.copy(color = colors.ink, fontSize = 15.sp, lineHeight = 22.sp)
    var text by remember { mutableStateOf(TextFieldValue(before, TextRange(before.length))) }
    val right = text.text.trim()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        BasicTextField(
            text, { text = it },
            Modifier
                .fillMaxWidth()
                .glassWell(colors, 16.dp)
                .heightIn(min = 68.dp)
                .padding(14.dp, 11.dp)
                .focusRequester(focus)
                .semantics { contentDescription = "应该是这样" },
            textStyle = hand, maxLines = 6, cursorBrush = SolidColor(colors.lum),
            decorationBox = { words ->
                Box {
                    if (text.text.isEmpty()) BasicText("应该是这样", style = hand.copy(color = colors.ink3))
                    words()
                }
            },
        )
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            LivingGlassButton("改过来", { save(right, onLeave) }, style = GlassButtonStyle.SOLID, enabled = right.isNotEmpty() && right != before)
            LivingGlassButton("算了", onLeave, style = GlassButtonStyle.BARE)
        }
    }
}
