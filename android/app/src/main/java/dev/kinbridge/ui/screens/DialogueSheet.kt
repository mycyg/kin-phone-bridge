package dev.kinbridge.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.*
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.scene.*
import dev.kinbridge.ui.theme.*
import android.media.MediaDataSource
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.launch
import dev.kinbridge.network.LinkState
import java.util.Base64

@Composable internal fun DialogueSheet(state: KinUiState, vm: KinViewModel, chrome: State<Float>) {
    val d = state.dialogue
    val presence = state.selectedTab == KinTab.PRESENCE
    val expanded = d.detent != DialogueDetent.PEEK
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf("") }
    fun collapse() { vm.setDetent(DialogueDetent.PEEK) }
    BackHandler(expanded) { collapse() }
    BoxWithConstraints(Modifier.fillMaxSize().imePadding().clipToBounds()) {
        val height = constraints.maxHeight.toFloat()
        val peek = with(LocalDensity.current) { if (presence) 124.dp.toPx() else 0f }
        val anchors = remember(height, peek) { listOf((height - peek).coerceAtLeast(0f), height * .43f, 0f) }
        val y = remember { Animatable(anchors[d.detent.ordinal]) }
        var showBody by remember { mutableStateOf(expanded) }
        LaunchedEffect(d.detent, anchors) {
            if (expanded) showBody = true
            y.animateTo(anchors[d.detent.ordinal], LivingGlassDimens.DialogueSpring)
            showBody = expanded
        }
        var dragging by remember { mutableStateOf(false) }
        fun move(dy: Float) {
            dragging = true
            scope.launch { y.snapTo((y.value + dy).coerceIn(0f, anchors.first())) }
        }
        fun settle(speed: Float) {
            if (!dragging) return
            dragging = false
            val target = anchors.indices.minBy { kotlin.math.abs(anchors[it] - y.value - speed * .14f) }
            vm.setDetent(DialogueDetent.entries[target])
            scope.launch { y.animateTo(anchors[target], LivingGlassDimens.DialogueSpring) }
        }
        val nested = remember(anchors) { object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y < 0 && y.value > 0) {
                    move(available.y)
                    return available
                }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0) {
                    move(available.y)
                    return available
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!dragging) return Velocity.Zero
                settle(available.y)
                return available
            }
        } }
        if (expanded) Spacer(Modifier.matchParentSize().background(glassColors.void.copy(.38f))
            .clickable(interactionSource = null, indication = null) { collapse() })
        val showChat = expanded || dragging || showBody
        Column(Modifier.align(Alignment.TopCenter).padding(horizontal = 10.dp).fillMaxWidth()
            .graphicsLayer { translationY = y.value; alpha = chrome.value }
            .layout { measurable, bounds ->
                val visible = if (showChat) (bounds.maxHeight - y.value.toInt()).coerceAtLeast(1) else 54.dp.roundToPx()
                val child = measurable.measure(bounds.copy(minHeight = visible, maxHeight = visible))
                layout(child.width, child.height) { child.place(0, 0) }
            }.panel(26.dp, true).background(glassColors.plane.copy(if (showChat) .68f else .18f))
            .nestedScroll(nested).padding(horizontal = 12.dp)) {
            Row(Modifier.fillMaxWidth().height(54.dp)
                .draggable(rememberDraggableState { move(it) }, Orientation.Vertical, onDragStopped = { settle(it) })
                .clickable { vm.setDetent(if (!expanded) DialogueDetent.HALF else DialogueDetent.FULL) },
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
                    Spacer(Modifier.size(38.dp, 4.dp).background(glassColors.ink3, CircleShape))
                    Words(if (!expanded) "和 Kin 说一句…" else "对话", style = type.label)
                }
                if (showChat) Chip("悄悄话") { vm.openShutter() }
                IconKey(GlassIcons.Voice, "语音陪伴") { vm.setVoiceActive(true) }
                if (expanded) IconKey(GlassIcons.Close, "收起") { collapse() }
            }
            if (showChat) {
                val list = rememberLazyListState()
                LaunchedEffect(d.messages.lastOrNull()?.id) { if (list.firstVisibleItemIndex <= 1) list.scrollToItem(0) }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = true,
                    verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
                    items(d.messages.asReversed(), key = { it.id }) { turn ->
                        val mine = turn.role == "user"
                        val seq = turn.sessionSeq
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                            Box(Modifier.widthIn(max = 420.dp).fillMaxWidth(.9f)
                                .background(if (mine) glassColors.raised else glassColors.lifted.copy(.54f), RoundedCornerShape(18.dp))
                                .clickable(enabled = !mine && seq != null) { seq?.let(vm::showProvenance) }.padding(12.dp)) {
                                Words(turn.text, style = type.voiceM)
                            }
                            when (turn.status) {
                                "PENDING" -> Hint("发送中…")
                                "STREAMING" -> Hint("Kin 正在回复…")
                                "STREAMING_PARTIAL" -> LivingGlassButton("回复中断 · 取回后文", { vm.refresh() })
                                "FAILED" -> turn.requestId?.let { id -> LivingGlassButton("没送到，再试一次", { vm.retryOutbox(id) }) }
                            }
                        }
                    }
                    item {
                        if (state.connectivity.linkState == LinkState.MAC_OFFLINE)
                            Hint("更早记录存于 Mac 本地 · Mac 在线后可继续加载", Modifier.panel(20.dp).padding(10.dp))
                        else if (d.hasMoreOlder && d.messages.any { it.sessionSeq != null })
                            LivingGlassButton(if (d.loadingOlder) "读取中…" else "加载更早记录", vm::loadOlderChat, enabled = !d.loadingOlder)
                        else if (d.messages.isEmpty()) Hint("今天想聊点什么？")
                    }
                }
                Composer(draft, { draft = it }, d.sending || d.streamingText.isNotEmpty(), vm::abortChat, vm::openShutter) {
                    vm.sendMessage(draft); draft = ""
                }
            }
        }
    }
    if (d.shutterActive) ShutterMistOverlay(d, vm)
    if (d.voiceActive) VoiceCompanionOverlay(d, vm) { text ->
        draft = text
        vm.clearTranscript()
        vm.setVoiceActive(false)
        vm.setDetent(DialogueDetent.FULL)
    }
    d.provenanceSheet?.let { info ->
        Sheet("记忆溯源", vm::closeProvenance) {
            val text = d.messages.find { it.role == "assistant" && it.sessionSeq == info.sessionSeq }?.text.orEmpty()
            var selected by remember(info) { mutableStateOf<String?>(null) }
            val highlight = glassColors.lum.copy(.32f)
            Text(buildAnnotatedString {
                append(text)
                info.spans.filter { selected == null || it.sourceId == selected }.forEach {
                    if (it.start >= 0 && it.end in it.start..text.length)
                        addStyle(SpanStyle(background = highlight), it.start, it.end)
                }
            }, color = glassColors.ink, style = type.voiceM)
            if (info.litFrom.isEmpty()) Hint("这句话没有引用记忆")
            info.litFrom.forEach { source ->
                Column(Modifier.clickable { selected = if (selected == source.id) null else source.id }) { Entry(source) }
                if (info.canExclude) Chip("这次聊别带这条") { vm.excludeSource(info.sessionSeq, source.id) }
            }
            var confirm by remember { mutableStateOf(false) }
            if (info.canDelete) LivingGlassButton(if (confirm) "确认抹除" else "从记忆中抹除这一句",
                { if (confirm) vm.deleteMessageMemory(info.sessionSeq) else confirm = true }, danger = true)
        }
    }
}

@Composable internal fun IconKey(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, action: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = action), contentAlignment = Alignment.Center) {
        GlassIcon(icon, glassColors.lum, contentDescription = label)
    }
}

@Composable private fun Composer(draft: String, edit: (String) -> Unit, sending: Boolean, stop: () -> Unit,
    plus: (() -> Unit)? = null, send: () -> Unit) {
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (plus != null) IconKey(GlassIcons.Plus, "打开悄悄话", plus)
        Field(draft, "说一句", Modifier.weight(1f), multi = true, onChange = edit)
        if (sending) IconKey(GlassIcons.Stop, "停止回复", stop)
        else IconKey(GlassIcons.Send, "发送") { if (draft.isNotBlank()) send() }
    }
}

@Composable private fun ShutterMistOverlay(d: DialogueState, vm: KinViewModel) {
    var draft by remember { mutableStateOf("") }
    Sheet("悄悄话", vm::closeShutter, scroll = false) {
        Hint("悄悄话 · 不会记住 · 仅内存保留")
        LazyColumn(Modifier.weight(1f).fillMaxWidth().background(Brush.verticalGradient(
            listOf(glassColors.spec.copy(.08f), glassColors.depth.copy(.5f), glassColors.spec.copy(.12f))), RoundedCornerShape(22.dp)),
            reverseLayout = true, contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (d.shutterStreaming.isNotBlank()) item { Words(d.shutterStreaming, style = type.voiceM) }
            items(d.shutterMessages.asReversed()) { turn ->
                Words((if (turn.role == "user") "小光  " else "Kin  ") + turn.text, style = type.voiceM)
            }
        }
        Composer(draft, { draft = it }, d.shutterSending, vm::abortChat) { vm.sendWhisper(draft); draft = "" }
    }
}

@Composable private fun VoiceCompanionOverlay(d: DialogueState, vm: KinViewModel, compose: (String) -> Unit) {
    val permissions = Permissions.current
    val notices = Notices.current
    fun close() {
        if (d.voiceRecording) vm.recordVoice(false)
        vm.clearSpeech()
        vm.setVoiceActive(false)
    }
    Sheet("语音陪伴", ::close) {
        GlassBeadCanvas(Modifier.size(168.dp).align(Alignment.CenterHorizontally), rimAngleDeg = Rim.current,
            beadOpen = FloatSource { if (d.voiceRecording) 1f else .15f }) {
            GlassIcon(if (d.voiceRecording) GlassIcons.Stop else GlassIcons.Voice, glassColors.spec, Modifier.size(42.dp))
        }
        LivingGlassButton(if (d.voiceRecording) "结束录音" else "开始录音",
            { if (d.voiceRecording) vm.recordVoice(false) else permissions.microphone() },
            Modifier.fillMaxWidth(), GlassButtonStyle.SOLID)
        d.voiceTranscript?.let {
            Words(it, style = type.voiceM)
            Chip("带回对话编辑", enabled = !d.voiceRecording) { compose(it) }
        }
        d.messages.lastOrNull { it.role == "assistant" }?.let { turn ->
            LivingGlassButton("朗读回复", { vm.speak(turn.text) }, enabled = !d.voiceRecording)
        }
        if (d.voicePendingList.isNotEmpty()) Heading("留在手机上的录音")
        d.voicePendingList.forEach { item ->
            Hint("${timeAt(item.createdAtMs)} · ${item.durationMs / 1000.0} 秒")
            Strip {
                Chip("重新转写") { vm.hear(item.id) }
                Chip("删除录音") { vm.deleteVoicePending(item.id) }
            }
        }
        DisposableEffect(d.speech) {
            val player = d.speech?.let { audio ->
                MediaPlayer().apply {
                    fun fail() { notices.show("无法播放这条回复"); vm.clearSpeech() }
                    runCatching {
                        require(audio.base64)
                        val bytes = Base64.getMimeDecoder().decode(audio.content.substringAfter("base64,"))
                        setDataSource(object : MediaDataSource() {
                            override fun getSize() = bytes.size.toLong()
                            override fun close() = Unit
                            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                                if (position < 0 || position >= bytes.size) return -1
                                val count = minOf(size, bytes.size - position.toInt())
                                bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
                                return count
                            }
                        })
                        setOnPreparedListener { it.start() }
                        setOnCompletionListener { vm.clearSpeech() }
                        setOnErrorListener { _, _, _ -> fail(); true }
                        prepareAsync()
                    }.onFailure { fail() }
                }
            }
            onDispose { player?.release() }
        }
    }
}
