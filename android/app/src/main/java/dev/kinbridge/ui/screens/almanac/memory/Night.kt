package dev.kinbridge.ui.screens.almanac.memory

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
internal fun Night(plan: TidyUp?, refresh: Int, isTidying: Boolean, link: LinkState, vm: KinViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val away = PutAwayShelf.items
    var previous by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(link, plan?.ran) {
        if (link == LinkState.ONLINE) dev.kinbridge.network.networkResult { vm.sleepHistory() }
            .onSuccess { (summary, items) ->
                previous = summary
                PutAwayShelf.restoreList(context, items)
            }.onFailure { previous = "上次整理记录读取失败" }
    }
    val reading = rememberReading(refresh, vm, isThere = plan?.ran == true) { vm.memories.previewTidyUp() }
    LaunchedEffect(plan) {
        val now = System.currentTimeMillis()
        PutAwayShelf.open(context, now)
        if (plan?.ran == true) PutAwayShelf.put(context, plan.letGo, now)
    }
    if (plan == null && link != LinkState.ONLINE && away.isEmpty()) return
    val changes = remember(plan) { if (plan == null || plan.ran) persistentListOf() else plan.changes() }
    val says = plan?.let { if (it.ran) "${Words.nightSays(it)}。" else "今晚${Words.nightSays(it)}。" }
    MemorySheet("记忆整理", null, modifier) {
        previous?.let { Words(it, Modifier.padding(6.dp, 2.dp), quiet, glassColors.ink2) }
        if (says != null) Words(says, Modifier.padding(6.dp, 2.dp).semantics { liveRegion = LiveRegionMode.Polite }, quiet, glassColors.ink2)
        else Missing(reading, link, 2) { }
        if (changes.isEmpty() && plan?.hasMore == true) {
            LivingGlassButton("加载更多", { vm.memories.loadMoreTidyUp() }, enabled = !isTidying)
        }
        if (changes.isNotEmpty()) {
            Changes(changes.take(ShownChanges), isTidying)
            val total = maxOf(plan?.archiveTotal ?: 0, changes.size)
            if (total > ShownChanges || plan?.hasMore == true) Fold("还有${Words.howMany(total - ShownChanges, "处")}") {
                var shown by remember(refresh) { mutableIntStateOf(ShownChanges + 20) }
                LazyColumn(Modifier.heightIn(max = 480.dp).padding(start = 6.dp, end = 10.dp)) {
                    items((minOf(shown, changes.size) - ShownChanges).coerceAtLeast(0)) { index ->
                        if (index > 0) Hair()
                        ChangeRow(changes[index + ShownChanges], isTidying)
                    }
                    if (changes.size > shown || plan?.hasMore == true) item {
                        LivingGlassButton("加载更多", {
                            if (shown + 20 > changes.size && plan?.hasMore == true) vm.memories.loadMoreTidyUp()
                            shown += 20
                        }, enabled = !isTidying)
                    }
                }
            }
            LivingGlassButton(if (isTidying) "正在整理" else "立刻整理", { vm.memories.tidyUp() }, Modifier.padding(start = 6.dp, top = 8.dp, bottom = 6.dp), enabled = !isTidying)
        }
        val (tonight, before) = away.partition { it.item.text.isNotEmpty() }
        if (tonight.isNotEmpty()) {
            Words("已归档记忆", Modifier.padding(start = 6.dp, top = 12.dp), quiet, glassColors.ink2)
            Sifted(tonight, { it.item.back!!.raw }) { one, place -> AwayRow(
                if (one.at > 0) "${Words.sayWhen(one.at, System.currentTimeMillis())} · ${one.item.text}" else one.item.text,
                listOf(one), place, vm) }
        }
        if (before.isNotEmpty()) Fold("已归档") {
            val today = LocalDate.now()
            val days = before.groupBy { Words.sayDay(Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()).toLocalDate(), today) }.entries.toList()
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                items(days.size) { place ->
                    val (day, those) = days[place]
                    AwayRow("${day}归档 ${those.size} 条", those, place, vm)
                }
            }
        }
    }
}

@Composable
private fun AwayRow(says: String, away: List<PutAway>, place: Int, vm: KinViewModel) = Column {
    val context = LocalContext.current
    if (place > 0) Hair(Modifier.padding(start = 6.dp, end = 14.dp))
    Row(Modifier.fillMaxWidth().padding(start = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Words(says.take(2000), Modifier.weight(1f).padding(vertical = 10.dp), lines = 4)
        LivingGlassButton("恢复", {
            away.forEach { one -> vm.memories.bringBack(one.item) { PutAwayShelf.take(context, one) } }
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
    var expanded by remember(change) { mutableStateOf(false) }
    val toggle = Modifier.clickable { expanded = !expanded }
    val lines = if (expanded) 24 else 4
    val colors = glassColors
    val done by animateFloatAsState(if (isTidying) 1f else 0f, movesBy(LivingMotion.springOf(60f, 15f)), label = "tidying")
    val thread = colors.lum.copy(alpha = 0.50f)
    val old = type.body
    val new = voice.copy(lineHeight = 26.sp)
    if (change.after == null) {
        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp).graphicsLayer { alpha = 1f - 0.65f * done }, Arrangement.spacedBy(14.dp)) {
            Words(change.before.first().take(2000), toggle.weight(1f), color = colors.ink2, lines = lines)
            change.why?.let { Words(it, Modifier.padding(top = 3.dp), type.small, colors.ink2, 1) }
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(change.before.size) { index ->
                val text = change.before[index]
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
                    Words(text.take(2000), toggle.padding(start = 22.dp, top = 2.dp, bottom = 2.dp), old, colors.ink2, lines)
                }
            }
        }
        val glow = remember(colors) { Glow(colors.lum) }
        Words(
            change.after.take(2000), toggle.drawBehind {
                val middle = Offset(3.5.dp.toPx(), 4.dp.toPx() + lineOf(new) / 2)
                drawGlow(glow, middle.x, middle.y, (9 + 6 * done).dp.toPx(), 0.6f)
                drawCircle(colors.lum, 3.5.dp.toPx(), middle)
            }.padding(start = 22.dp, top = 4.dp, bottom = 2.dp), new, lines = lines,
        )
    }
}
