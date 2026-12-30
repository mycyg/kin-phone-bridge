package dev.kinbridge.ui.screens.almanac.memory

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.TidyReason
import dev.kinbridge.ui.TidyUp
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.glass.Fold
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.almanac.pages.lineOf
import dev.kinbridge.ui.screens.almanac.pages.quiet
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.word
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch

private const val ShownChanges = 3

/** One thing the night would do: put [before] away, or let them run into the one sentence [after]. */
@Immutable
internal data class Change(val before: ImmutableList<String>, val after: String?, val why: String?)

private fun pairsOf(text: String): Set<String> = text.filter(Char::isLetterOrDigit).windowed(2).toSet()

/** How much of the shorter one stands in the other, 0..1. */
internal fun alike(a: String, b: String): Float {
    val (x, y) = pairsOf(a) to pairsOf(b)
    return if (x.isEmpty() || y.isEmpty()) 0f else x.count { it in y } / minOf(x.size, y.size).toFloat()
}

/** What is alike stands with the sentence it becomes: the plan names only the two ends, so the words have to tell. */
internal fun TidyUp.changes(): ImmutableList<Change> {
    val alone = letGo.toMutableList()
    val joined = merged.map { after ->
        val before = alone.filter { it.why != TidyReason.EXPIRED && alike(it.text, after) >= 0.4f }
        alone -= before.toSet()
        Change(before.map { it.text }.toImmutableList(), after, null)
    }
    return (joined + alone.map { Change(persistentListOf(it.text), null, it.why?.word) }).toImmutableList()
}

/** What she would put away and join tonight, as it is and as it will be. It can be done now, and what was put away can come back. */
@Composable
internal fun Night(plan: TidyUp?, isTidying: Boolean, link: LinkState, vm: KinViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val away = PutAwayShelf.items
    var previous by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(link, plan?.ran) {
        if (link == LinkState.ONLINE) dev.kinbridge.network.networkResult { vm.sleepHistory() }
            .onSuccess { (summary, items) ->
                previous = summary
                PutAwayShelf.restoreList(items)
            }.onFailure { previous = "没读到上次的整理" }
    }
    val reading = rememberReading(Unit, vm, isThere = plan != null) { vm.memories.previewTidyUp() }
    LaunchedEffect(plan) {
        val now = System.currentTimeMillis()
        PutAwayShelf.open(context, now)
        if (plan?.ran == true) PutAwayShelf.put(context, plan.letGo, now)
    }
    if (plan == null && link != LinkState.ONLINE && away.isEmpty()) return
    val changes = remember(plan) { if (plan == null || plan.ran) persistentListOf() else plan.changes() }
    val says = plan?.let { if (it.ran) "${Words.nightSays(it)}。" else "今晚${Words.nightSays(it)}。" }
    MemorySheet("夜里整理", null, modifier) {
        previous?.let { Words(it, Modifier.padding(6.dp, 2.dp), quiet, glassColors.ink2) }
        if (says != null) Words(says, Modifier.padding(6.dp, 2.dp).semantics { liveRegion = LiveRegionMode.Polite }, quiet, glassColors.ink2)
        else Missing(reading, link, 2) { }
        if (changes.isNotEmpty()) {
            Changes(changes.take(ShownChanges), isTidying)
            if (changes.size > ShownChanges) Fold("还有${Words.howMany(changes.size - ShownChanges, "处")}") { Changes(changes.drop(ShownChanges), isTidying) }
            LivingGlassButton(if (isTidying) "正在理" else "现在就理", { vm.memories.tidyUp() }, Modifier.padding(start = 6.dp, top = 8.dp, bottom = 6.dp), enabled = !isTidying)
        }
        val (tonight, before) = away.partition { it.item.text.isNotEmpty() }
        if (tonight.isNotEmpty()) {
            Words("刚收起来的", Modifier.padding(start = 6.dp, top = 12.dp), quiet, glassColors.ink2)
            Sifted(tonight, { it.item.back!!.raw }) { one, place -> AwayRow(one.item.text, listOf(one), place, vm) }
        }
        if (before.isNotEmpty()) Fold("收起来的") {
            val today = LocalDate.now()
            before.groupBy { Words.sayDay(Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()).toLocalDate(), today) }.entries.forEachIndexed { place, (day, those) ->
                key(day) { AwayRow("${day}收起来${Words.howMany(those.size, "条")}", those, place, vm) }
            }
        }
    }
}

@Composable
private fun AwayRow(says: String, away: List<PutAway>, place: Int, vm: KinViewModel) = Column {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    if (place > 0) Hair(Modifier.padding(start = 6.dp, end = 14.dp))
    Row(Modifier.fillMaxWidth().padding(start = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Words(says, Modifier.weight(1f).padding(vertical = 10.dp))
        LivingGlassButton("拿回来", {
            PutAwayShelf.take(context, away)
            scope.launch { if (vm.fails { away.map { vm.memories.bringBack(it.item) }.forEach { it?.join() } }) PutAwayShelf.back(context, away) }
        }, style = GlassButtonStyle.BARE)
    }
}

@Composable
private fun Changes(changes: List<Change>, isTidying: Boolean) = Column(Modifier.padding(start = 6.dp, end = 10.dp)) {
    changes.forEachIndexed { i, change ->
        if (i > 0) Hair()
        ChangeRow(change, isTidying)
    }
}

/** Two lines run into one; what is out of date only fades. While it happens one can watch it. */
@Composable
private fun ChangeRow(change: Change, isTidying: Boolean) {
    val colors = glassColors
    val done by animateFloatAsState(if (isTidying) 1f else 0f, movesBy(LivingMotion.springOf(60f, 15f)), label = "tidying")
    val thread = colors.lum.copy(alpha = 0.50f)
    val old = type.body
    val new = voice.copy(lineHeight = 26.sp)
    if (change.after == null) {
        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp).graphicsLayer { alpha = 1f - 0.65f * done }, Arrangement.spacedBy(14.dp)) {
            Words(change.before.first(), Modifier.weight(1f), color = colors.ink2)
            change.why?.let { Words(it, Modifier.padding(top = 3.dp), type.small, colors.ink2, 1) }
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        change.before.forEach { text ->
            Box(Modifier.fillMaxWidth().drawBehind {
                // From the middle of the line down to the sentence they all become.
                val x = 3.5.dp.toPx()
                val y = 2.dp.toPx() + lineOf(old) / 2
                val bend = 7.dp.toPx()
                drawPath(Path().apply {
                    moveTo(14.dp.toPx(), y)
                    lineTo(x + bend, y)
                    quadraticTo(x, y, x, y + bend)
                    lineTo(x, size.height + 4.dp.toPx() + lineOf(new) / 2)
                }, thread, style = Stroke(1.dp.toPx()))
            }.graphicsLayer { alpha = 1f - 0.8f * done; translationY = 10.dp.toPx() * done }) {
                Words(text, Modifier.padding(start = 22.dp, top = 2.dp, bottom = 2.dp), old, colors.ink2)
            }
        }
        val glow = remember(colors) { Glow(colors.lum) }
        Words(
            change.after, Modifier.drawBehind {
                val middle = Offset(3.5.dp.toPx(), 4.dp.toPx() + lineOf(new) / 2)
                drawGlow(glow, middle.x, middle.y, (9 + 6 * done).dp.toPx(), 0.6f)
                drawCircle(colors.lum, 3.5.dp.toPx(), middle)
            }.padding(start = 22.dp, top = 4.dp, bottom = 2.dp), new,
        )
    }
}
