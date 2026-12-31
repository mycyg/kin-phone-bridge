package dev.kinbridge.ui.screens.almanac.memory

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Memory
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.More
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.almanac.pages.lineOf
import dev.kinbridge.ui.screens.almanac.pages.quiet
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import kotlinx.collections.immutable.ImmutableList

internal val voice @Composable get() = type.voiceM.copy(fontSize = 17.5.sp, lineHeight = 27.sp)


/** What came to her mind about it, the nearest first. */
@Composable
internal fun MemoryRows(found: ImmutableList<Memory>, query: String, now: Long, isBehind: Boolean, vm: KinViewModel, talk: (String) -> Unit) {
    val share by animateFloatAsState(if (isBehind) 0.5f else 1f, movesBy(LivingMotion.springOf(300f, 34f)), label = "behind")
    Sifted(found, { it.ref.raw }, Modifier.alpha(share)) { memory, place -> MemoryRow(memory, place, query, now, vm, talk) }
}

/** One thing she remembers: a sentence, its day, and where it was said. Everything one can do with it lies in its menu. */
@Composable
private fun MemoryRow(memory: Memory, place: Int, query: String, now: Long, vm: KinViewModel, talk: (String) -> Unit) {
    var isWriting by remember { mutableStateOf(false) }
    fun menu() = listOfNotNull(
        MenuItem("修正记忆", GlassIcons.Pencil) { isWriting = true },
        MenuItem("很重要", GlassIcons.Keep) { vm.memories.treasure(memory) }.takeIf { !memory.treasured },
        MenuItem(if (memory.quiet) "恢复提及" else "不再提及", GlassIcons.Mist) { vm.memories.hush(memory, !memory.quiet) },
        MenuItem("和她聊聊", GlassIcons.Presence) { talk(memory.text) },
        MenuItem("遗忘", GlassIcons.Trash, isDanger = true, opensGroup = true) { vm.memories.forget(memory) },
    )
    Column(Modifier.comesIn(place)) {
        if (place > 0) Hair(Modifier.padding(start = 36.dp, end = 10.dp))
        // In a field a long press belongs to the words.
        Row((if (isWriting) Modifier else Modifier.holdsMenu(memory.text, ::menu)).fillMaxWidth().padding(start = 4.dp, top = 13.dp, end = 2.dp, bottom = 13.dp)) {
            MemoryLight((1f - place * 0.11f).coerceAtLeast(0.14f), memory.treasured, memory.quiet)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                if (isWriting) Rewriting(memory.text, "修正记忆", voice, { next -> isWriting = false; next?.let { vm.memories.correct(memory, it) } })
                else LitWords(memory.text, query, voice, color = if (memory.quiet) glassColors.ink2 else glassColors.ink)
                val small = memory.whence(now)
                if (small.isNotEmpty()) Words(small, Modifier.padding(top = 2.dp), type.small.withNumerals(), glassColors.ink2, 2)
            }
            More("这条记忆", Modifier.offset(y = (-9).dp), ::menu)
        }
    }
}

/** What you told her yourself needs no word about where it comes from. */
private val FromYou = Regex("^你(?:私下)?跟她说的?$")

/** 昨天，温室自动化小组: the day, and where it was said if not simply by you. */
internal fun Memory.whence(now: Long): String {
    val where = from?.takeUnless(FromYou::matches)?.let { if (it.endsWith("说")) "${it}的" else it }
    return listOfNotNull(at?.let { Words.sayDayOf(it, now) }, where, "不再提及".takeIf { quiet }).joinToString("，")
}

/** How strongly it came up: a small light, stronger or weaker. What matters to her stands there with its full light, and does not glow. */
@Composable
private fun MemoryLight(strength: Float, isTreasured: Boolean, isQuiet: Boolean) {
    val colors = glassColors
    val glow = remember(colors) { Glow(colors.lum) }
    val light by animateFloatAsState(if (isTreasured) 1f else if (isQuiet) strength * 0.35f else strength, movesBy(LivingMotion.Release), label = "light")
    val says = if (isTreasured) Modifier.semantics { contentDescription = "很重要" } else Modifier
    // As high as the first line of the sentence it stands beside.
    val line = with(LocalDensity.current) { lineOf(voice).toDp() }
    Box(Modifier.size(24.dp, line).then(says).drawBehind {
        val middle = Offset(size.width / 2f, size.height / 2f)
        if (!isTreasured) drawGlow(glow, middle.x, middle.y, (6 + 7 * light).dp.toPx(), 0.75f * light)
        drawCircle(colors.lum.copy(alpha = 0.18f + 0.82f * light), 4.dp.toPx() * (0.6f + light * 0.4f), middle)
    })
}
