package dev.kinbridge.ui.screens.almanac.memory

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.EventThread
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.glass.Again
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.almanac.pages.quiet
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.launch

/** A sheet of glass with a name, a line under it, and rows from edge to edge. */
@Composable
internal fun MemorySheet(name: String, under: String?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().panel().padding(12.dp, 16.dp, 6.dp, 12.dp)) {
        Words(name, Modifier.padding(horizontal = 6.dp), type.title3)
        if (under != null) Words(under, Modifier.padding(start = 6.dp, top = 2.dp, end = 6.dp, bottom = 4.dp), quiet, glassColors.ink2)
        content()
    }
}

/** What took more than one talk. Each opens as a thread; it can be renamed, rewritten, and two that are one can be joined. */
@Composable
internal fun Stories(
    threads: ImmutableList<EventThread>, hasMore: Boolean, refresh: Int, asked: String, link: LinkState, now: Long, vm: KinViewModel, talk: (String) -> Unit, modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    // Nothing yet is not nothing at all: they are read when one comes, and once more when one looks for something else.
    val reading = rememberReading(asked to refresh, vm, isThere = false) { vm.memories.readThreads(asked) }
    // While she cannot be asked, that is said once, by what stands above.
    if (threads.isEmpty() && link != LinkState.ONLINE) return
    MemorySheet("事件脉络", null, modifier) {
        if (reading.isBusy || reading.isLost) return@MemorySheet Missing(reading, link, 3) { }
        Sifted(threads, { it.ref.raw }) { thread, place ->
            Column {
                if (place > 0) Hair(Modifier.padding(start = 6.dp, end = 14.dp))
                Story(thread, threads, open == thread.ref.raw, { open = if (open == thread.ref.raw) null else thread.ref.raw }, now, vm, talk)
            }
        }
        if (hasMore) dev.kinbridge.ui.glass.LivingGlassButton("加载更早", { vm.memories.olderThreads() })
        if (threads.isEmpty() && !hasMore) Missing(reading, link, 3) {
            Words(if (asked.isEmpty()) "暂无持续跟进的事件" else "未找到相关事件", Modifier.padding(6.dp, 8.dp), quiet, glassColors.ink2)
        }
    }
}

@Composable
private fun Story(thread: EventThread, all: ImmutableList<EventThread>, isOpen: Boolean, toggle: () -> Unit, now: Long, vm: KinViewModel, talk: (String) -> Unit) {
    var isNaming by remember { mutableStateOf(false) }
    var isWriting by remember { mutableStateOf(false) }
    var into by remember { mutableStateOf<EventThread?>(null) }
    var isJoining by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // The list leaves out how it went; once told it is kept while the list is read again.
    var told by remember { mutableStateOf<EventThread?>(null) }
    LaunchedEffect(thread) { if (thread.course.isNotEmpty() || thread.settled.isNotEmpty()) told = thread }
    val whole = told?.takeIf { thread.course.isEmpty() }
        ?.let { thread.copy(course = it.course, settled = thread.settled.ifEmpty { it.settled }, open = thread.open.ifEmpty { it.open }) } ?: thread
    fun write() { if (!isOpen) toggle(); isWriting = true }
    fun menu() = listOfNotNull(
        MenuItem("重命名", GlassIcons.Pencil) { isNaming = true },
        MenuItem("编辑", GlassIcons.Diary) { write() },
        joining(all.filter { it.ref != thread.ref }, { it.title }) { into = it },
        MenuItem("和她聊聊", GlassIcons.Presence) { talk(thread.title) },
    )
    val colors = glassColors
    StoryRow(
        thread.title, spanOf(thread.began, thread.at, now),
        if (whole.open.isNotEmpty()) Standing("标记为进行中", mix(colors.lum, colors.plane, 0.25f)) else if (whole.settled.isNotEmpty()) Standing("标记已结束", colors.ok) else null,
        isOpen, toggle, ::menu, isNaming, { next -> isNaming = false; next?.let { vm.memories.correctThread(thread, title = it) } },
        question = into?.let { other ->
            {
                Question("确认合并到「${other.title}」？合并后无法拆分。", "合并", {
                    isJoining = true
                    scope.launch { vm.memories.joinThreads(thread, other).join(); isJoining = false; into = null }
                }, { into = null }, isBusy = isJoining)
            }
        },
    ) {
        val reading = rememberReading(thread.ref, vm, isThere = whole.course.isNotEmpty()) { vm.memories.readThread(thread.ref) }
        val gist = thread.text.orEmpty()
        if (isWriting) Rewriting(gist, "编辑事件", voice, { next -> isWriting = false; next?.let { vm.memories.correctThread(thread, text = it) } })
        else if (gist.isNotEmpty()) Words(gist, style = voice)
        val knots = remember(whole, now) { whole.knots(now) }
        if (knots.isNotEmpty()) KnotLine(knots) else if (reading.isBusy) Waiting(lines = 3) else if (reading.isLost) Again({ reading.again() })
    }
}

/** Which of the [others] it is the same as. */
internal fun <T> joining(others: List<T>, name: (T) -> String, choose: (T) -> Unit): MenuItem? =
    if (others.isEmpty()) null else MenuItem("合并至其他事件", GlassIcons.Link, within = others.map { MenuItem(name(it)) { choose(it) } })

/** 昨天到今天, or only the one day. */
internal fun spanOf(from: Long?, until: Long?, now: Long): String {
    val first = from?.let { Words.sayDayOf(it, now) }
    val last = until?.let { Words.sayDayOf(it, now) }
    return if (first == null || last == null || first == last) last ?: first.orEmpty() else "${first}到$last"
}
