package dev.kinbridge.ui.screens.almanac.memory

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.WeChatEvent
import dev.kinbridge.ui.WeChatLink
import dev.kinbridge.ui.WeChatState
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.WorkFile
import dev.kinbridge.ui.art.PersonFace
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.glass.Again
import dev.kinbridge.ui.glass.Empty
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.Hair
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.glass.movesBy
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.almanac.pages.quiet
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.word
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.launch

/** Quiet colours, one for each name and always the same one. */
private val tints = listOf(0xFF7FB3A4, 0xFFD9A066, 0xFF8A9BF5, 0xFF7FCFA3, 0xFFC78FB8, 0xFF8FA4C8, 0xFFA8A08E, 0xFFD98F7F).map(::Color)
internal fun tintOf(name: String): Color = tints[name.codePoints().toArray().fold(7) { sum, letter -> (sum * 31 + letter) % 9973 } % tints.size]

@Composable
internal fun Bead(id: String, name: String, isGroup: Boolean) {
    val letter = remember(name) { name.trim().let { if (it.isEmpty()) "其他" else it.substring(0, it.offsetByCodePoints(0, 1)).uppercase() } }
    PersonFace(letter, tintOf(id), size = 34.dp, isGroup = isGroup)
}

/** Null shows what is not put away. */
internal fun WeChatEvent.fits(filter: WeChatState?): Boolean = if (filter == null) state != WeChatState.AWAY else state == filter

internal fun WeChatEvent.speaksOf(asked: String): Boolean = litRanges("$title，${text.orEmpty()}", asked).isNotEmpty()

/** What happened on 微信: with whom, how far it came. */
@Composable
internal fun WeChatPart(
    events: ImmutableList<WeChatEvent>, hasMore: Boolean, filter: WeChatState?, asked: String, reading: Reading, archive: WeChatLink?, isLooking: Boolean, link: LinkState,
    now: Long, vm: KinViewModel, talk: (String) -> Unit,
) {
    var open by rememberSaveable(filter, asked) { mutableStateOf<String?>(null) }
    if (reading.isBusy || reading.isLost) return Missing(reading, link, 4) { }
    val shown = remember(events, filter) { events.filter { it.fits(filter) }.sortedByDescending { it.at ?: 0L } }
    val there = animateFloatAsState(if (reading.isBusy) 0.5f else 1f, movesBy(LivingMotion.springOf(300f, 34f)), label = "there")
    Column(Modifier.fillMaxWidth()) {
        Sifted(shown, { it.ref.raw }, Modifier.graphicsLayer { alpha = there.value }) { event, place ->
            Column(Modifier.comesIn(place)) {
                if (place > 0) Hair(Modifier.padding(start = 54.dp, end = 10.dp))
                EventRow(event, shown, open == event.ref.raw, { open = if (open == event.ref.raw) null else event.ref.raw }, now, vm, talk)
            }
        }
        if (shown.isEmpty() && !hasMore) Missing(reading, link, 4) {
            Empty(if (asked.isNotEmpty()) "微信里没人说起「$asked」。" else if (filter == null) "微信里还没有值得记的事。" else "这里还是空的。")
        }
        if (hasMore) LivingGlassButton("加载更多", { vm.memories.moreWeChat() })
        if (archive != null) Watching(archive, isLooking, now, vm)
    }
}

/** When she looked last, and that she may look again now. */
@Composable
private fun Watching(link: WeChatLink, isLooking: Boolean, now: Long, vm: KinViewModel) {
    Hair(Modifier.padding(start = 6.dp, top = 4.dp, end = 10.dp))
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val says = if (isLooking) "正在同步新消息" else if (!link.on) "请先在电脑端启用微信归档" else Words.archiveSays(link, now)
        Words(says, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, quiet, glassColors.ink2, 2)
        if (link.on) LivingGlassButton("立即同步", { vm.memories.syncWeChat() }, style = GlassButtonStyle.BARE, icon = GlassIcons.Refresh, enabled = !isLooking)
    }
}

@Composable
private fun EventRow(event: WeChatEvent, all: List<WeChatEvent>, isOpen: Boolean, toggle: () -> Unit, now: Long, vm: KinViewModel, talk: (String) -> Unit) {
    var isNaming by remember { mutableStateOf(false) }
    var adding by remember(event.ref) { mutableStateOf(false) }
    var saving by remember(event.ref) { mutableStateOf(false) }
    var pending by remember(event.ref) { mutableStateOf<String?>(null) }
    var isWriting by remember { mutableStateOf(false) }
    var into by remember { mutableStateOf<WeChatEvent?>(null) }
    var isJoining by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // The list leaves out what happened when; once told it is kept while the list is read again.
    var told by remember { mutableStateOf<WeChatEvent?>(null) }
    LaunchedEffect(event) { if (event.notes.isNotEmpty()) told = event }
    val whole = told?.takeIf { event.notes.isEmpty() }?.let { event.copy(notes = it.notes) } ?: event
    val isOver = event.state == WeChatState.SETTLED || event.state == WeChatState.AWAY
    fun menu() = listOfNotNull(
        MenuItem(if (isOver) "标记为进行中" else "标记已结束", GlassIcons.Check) { vm.memories.changeWeChat(event, state = if (isOver) WeChatState.ONGOING else WeChatState.SETTLED) },
        MenuItem("重命名", GlassIcons.Pencil) { isNaming = true },
        MenuItem("补充进展", GlassIcons.Pencil) { if (!isOpen) toggle(); adding = true },
        MenuItem("编辑", GlassIcons.Diary) { if (!isOpen) toggle(); isWriting = true },
        joining(all.filter { it.ref != event.ref }, { it.title }) { into = it },
        MenuItem("和她聊聊", GlassIcons.Presence) { talk(event.title) },
        if (event.state == WeChatState.AWAY) null else MenuItem("归档", GlassIcons.Away, opensGroup = true) { vm.memories.putAway(event) },
    )
    val colors = glassColors
    val chats = Words.inARow(event.chats)
    StoryRow(
        event.title, listOfNotNull(chats.ifEmpty { null }, event.at?.let { Words.sayAgo(it, now) }).joinToString("，"),
        event.state?.let {
            Standing(it.word, when (it) {
                WeChatState.ONGOING -> mix(colors.lum, colors.plane, 0.25f)
                WeChatState.WAITING -> colors.warn
                WeChatState.SETTLED -> colors.ok
                WeChatState.AWAY -> colors.ink3
            })
        },
        isOpen, toggle, ::menu, isNaming, { next -> isNaming = false; next?.let { vm.memories.changeWeChat(event, title = it) } },
        bead = { Bead(chats.ifEmpty { event.ref.raw }, chats.ifEmpty { event.title }, isGroup = true) },
        question = into?.let { other ->
            {
                Question("确认合并到「${other.title}」？合并后无法拆分。", "合并", {
                    isJoining = true
                    scope.launch { vm.memories.joinWeChat(other, listOf(event))?.join(); isJoining = false; into = null }
                }, { into = null }, isBusy = isJoining)
            }
        },
    ) {
        val reading = rememberReading(event.ref, vm, isThere = false) { vm.memories.readWeChatEvent(event.ref) }
        fun append(note: String) {
            if (saving) return
            pending = note
            saving = true
            scope.launch {
                vm.addProgress(whole, note) { pending = null }.join()
                saving = false
            }
        }
        if (adding) Rewriting("", "补充进展", voice, { note ->
            adding = false
            note?.let(::append)
        })
        pending?.let { note ->
            Words(note, style = voice)
            if (!saving) dev.kinbridge.ui.glass.LivingGlassButton("重试", { append(note) })
        }
        val gist = event.text.orEmpty()
        if (isWriting) Rewriting(gist, "编辑事件", voice, { next -> isWriting = false; next?.let { vm.memories.changeWeChat(event, text = it) } })
        else if (gist.isNotEmpty()) Words(gist, style = voice)
        val knots = remember(whole, now) { whole.knots(now) }
        if (knots.isNotEmpty()) KnotLine(knots) else if (reading.isBusy) Waiting(lines = 3)
        if (reading.isLost) Again({ reading.again() })
        if (whole.files.isNotEmpty()) FilesUsed(whole.files)
    }
}

/** What it was about, by what it is; the name is the small print. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilesUsed(files: ImmutableList<WorkFile>) {
    val colors = glassColors
    FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        files.forEach { file ->
            Row(
                Modifier.glassKey(colors, 20.dp).heightIn(min = 40.dp).padding(horizontal = 14.dp).semantics(mergeDescendants = true) { },
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                GlassIcon(GlassIcons.File, colors.ink2, 15.dp)
                Words(file.kind.word, style = type.label, lines = 1)
                Words(file.name, Modifier.weight(1f, fill = false), type.small, colors.ink2, 1)
            }
        }
    }
}
