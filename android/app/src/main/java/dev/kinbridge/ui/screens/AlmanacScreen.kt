package dev.kinbridge.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.*
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.scene.*
import dev.kinbridge.ui.theme.*
import android.graphics.BitmapFactory
import android.webkit.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.viewinterop.AndroidView
import java.time.LocalDate
import java.util.Base64
import kotlinx.coroutines.*

internal val almanacTitles = listOf("日历", "书架与手作", "记忆", "人物")

@Composable internal fun AlmanacScreen(state: KinUiState, vm: KinViewModel, astronomy: AstronomySnapshot,
    projection: SkyProjection, clock: SceneFrameClock) {
    val a = state.almanac
    Column(Modifier.fillMaxSize(), Arrangement.spacedBy(10.dp)) {
        LivingGlassTabs(almanacTitles, a.subTab.ordinal, { vm.selectAlmanacTab(AlmanacTab.entries[it]) },
            Modifier.fillMaxWidth().panel(20.dp))
        key(a.subTab) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (a.subTab) {
                    AlmanacTab.DAYS -> {
                        Block {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                IconKey(GlassIcons.Back, "前一天") { vm.selectDate(a.selectedDate.minusDays(1)) }
                                Words(a.selectedDate.toString(), style = type.voiceL)
                                Chip("今天") { vm.selectDate(LocalDate.now()) }
                                IconKey(GlassIcons.ChevronRight, "后一天") { vm.selectDate(a.selectedDate.plusDays(1)) }
                            }
                            DaylightBandCanvas(astronomy, state.presence.ambient.hourly24, a.dayTimeline, projection.localHour) {
                                vm.scrubOrbit(it); clock.hurry(250)
                            }
                            if (!state.settings.followLocation || state.presence.ambient.lat == null || state.presence.ambient.lon == null) Hint("暂无位置，日照按时区估算")
                        }
                        Block("周期 · 贝叶斯预测") {
                            if (a.cycles.isEmpty()) Hint("还没有周期记录")
                            a.cycles.forEach { cycle ->
                                Entry(cycle.summary)
                                Hint("预测")
                                cycle.nextPredicted?.let { Words(it) }
                                listOfNotNull(cycle.windowStart, cycle.windowEnd).takeIf { it.isNotEmpty() }
                                    ?.let { Hint(it.joinToString(" 至 ")) }
                                cycle.predictions.forEach { Entry(it) }
                                Hint("历史记录")
                                cycle.history.forEach { Entry(it) }
                            }
                        }
                        EntriesBlock("标记", a.marks) {
                            it.value("remindBeforeMinutes", "remind_before_minutes")?.let { n -> Hint("提前 $n 分钟提醒") }
                        }
                        EntriesBlock("日常", a.routines) { row ->
                            row.value("until")?.let { Hint("到 $it 为止") }
                            val skip = row.value("skipNext", "skip_next", "skippedNext", "nextSkipped") in listOf("true", "1")
                            Chip(if (skip) "恢复下次" else "跳过下次") { vm.skipNextRoutine(row.id, !skip) }
                        }
                        EntriesBlock("提醒", a.reminders)
                        EntriesBlock("心愿", a.desires) { row -> Chip("归档") { vm.archiveDesires(listOf(row.id)) } }
                    }
                    AlmanacTab.PAGES -> Pages(a, vm)
                    AlmanacTab.MEMORIES -> Memories(a, vm)
                    AlmanacTab.PEOPLE -> {
                        if (a.people.isEmpty()) Block("人物") { Hint("还没有人物记录") }
                        a.people.sortedByDescending { it.isOwner }.forEach { person ->
                            var expanded by remember(person.id) { mutableStateOf(false) }
                            Block(person.name) {
                                Hint(listOf(if (person.isOwner) "主人" else "联系人", person.calledAs).filter { it.isNotBlank() }.joinToString(" · "))
                                val refresh = a.impressionRefresh[person.id]
                                Strip {
                                    Chip(if (expanded) "收起印象" else "看看印象") { expanded = !expanded }
                                    val label = when {
                                        refresh?.running == true -> "整理中..."
                                        refresh?.hasMore == true -> "继续整理"
                                        else -> "立刻整理"
                                    }
                                    Chip(label, enabled = refresh?.running != true) { vm.refreshImpressions(person.id) }
                                }
                                when {
                                    refresh?.running == true -> Unit
                                    refresh?.failedReason != null ->
                                        Words(refresh.message ?: "整理失败：${refresh.failedReason}", color = glassColors.warn)
                                    refresh?.hasMore == true ->
                                        Words(refresh.message ?: "已整理 ${refresh.batchesRun} 批，还有剩余记忆待继续整理", color = glassColors.lum)
                                    else -> refresh?.message?.let { Hint(it) }
                                }
                                if (refresh?.failedReason != null && refresh.hasMore) {
                                    Hint("已整理 ${refresh.batchesRun} 批，还有剩余记忆待继续整理")
                                }
                                if (!expanded && person.impressions.values.any { rows -> rows.any { it.pendingSuggestions.isNotEmpty() } }) {
                                    Hint("有待确认建议")
                                }
                                if (expanded) {
                                    if (person.impressions.isEmpty()) Hint("还没有印象")
                                    person.impressions.forEach { (bucket, impressions) ->
                                        Words(bucket, style = type.voiceM)
                                        if (impressions.isEmpty()) Hint("—")
                                        impressions.forEach { Impression(person.id, it, vm) }
                                    }
                                }
                            }
                        }
                        EntriesBlock("联系规则", a.contactRules)
                    }
                }
            }
        }
    }
    a.activeCreation?.let { FileReaderSheet(it, vm::closeCreation) }
}

@Composable private fun Impression(personId: String, item: EntryUi, vm: KinViewModel) {
    Entry(item)
    item.pendingSuggestions.forEach { sug ->
        val suggestionId = if (item.pendingSuggestions.size > 1) sug.id else ""
        Column(Modifier.fillMaxWidth().glassWell(glassColors, 16.dp).padding(12.dp), Arrangement.spacedBy(6.dp)) {
            Words(if (sug.action == "retire") "待确认移除建议" else "待确认更新建议", style = type.voiceM)
            if (sug.suggestedBucket.isNotBlank()) Hint(sug.suggestedBucket)
            if (sug.suggestedText.isNotBlank()) Words(sug.suggestedText)
            if (sug.reason.isNotBlank()) Hint(sug.reason)
            Strip {
                Chip("采用更新") { vm.resolveImpressionSuggestion(personId, item.id, suggestionId, accept = true) }
                Chip("保留原样") { vm.resolveImpressionSuggestion(personId, item.id, suggestionId, accept = false) }
            }
        }
    }
}

internal fun EntryUi.creationPath() = value("path", "file")
    ?: payload(value("artifacts")).rows("items").firstOrNull()?.str("path")
    ?: id.ifBlank { headline }

@Composable private fun Pages(a: AlmanacState, vm: KinViewModel) {
    val shelves = listOf("手作集" to a.creations, "出门逛逛" to a.outings, "表情包" to a.memes,
        "日记" to a.diaryEntries, "来信" to a.letters, "梦境" to a.dreams, "窗边便签" to a.windowNotes, "特质" to a.traits)
    var selected by remember { mutableIntStateOf(0) }
    Strip { shelves.forEachIndexed { i, pair -> Chip(pair.first, selected == i) { selected = i } } }
    val (name, entries) = shelves[selected]
    if (entries.isEmpty()) Block(name) { Hint("这一架还是空的") }
    entries.forEach { row ->
        key(selected, row.id, row.at) {
            Block {
                when (selected) {
                    0 -> {
                        val path = remember(row) { row.creationPath() }
                        Words(row.title.ifBlank { path.substringAfterLast('/') }, style = type.voiceL)
                        if (row.text.isNotBlank()) Words(row.text)
                        Hint(row.at.orEmpty())
                        Chip("打开手作") { vm.openCreation(path) }
                    }
                    3 -> {
                        Entry(row)
                        var reply by remember { mutableStateOf("") }
                        Field(reply, "给 Kin 留一句", multi = true) { reply = it }
                        LivingGlassButton("回复日记", { vm.replyDiary(row.id, reply); reply = "" }, enabled = reply.isNotBlank())
                    }
                    4 -> Letter(row, vm)
                    else -> {
                        Entry(row)
                        if (selected == 2) row.value("base64", "imageBase64", "image")?.let {
                            if (!it.startsWith("http")) Base64Image(it)
                        }
                    }
                }
            }
        }
    }
}

internal fun EntryUi.isSealedLetter(): Boolean {
    return value("sealed") == "true" || kind in listOf("sealed", "locked") ||
        value("opened", "isOpen") == "false" || (text.isBlank() && value("openedAt", "opened_at", "readAt", "read_at") == null &&
            value("opened", "isOpen", "read") != "true" && value("sealed") != "false" && kind !in listOf("opened", "read"))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun Letter(row: EntryUi, vm: KinViewModel) {
    Words(row.title.ifBlank { "写给你" }, style = type.title3)
    Hint(row.at.orEmpty())
    if (row.isSealedLetter()) {
        val c = glassColors
        Box(Modifier.fillMaxWidth().height(116.dp).glassWell(c, 16.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(78.dp).background(Brush.radialGradient(listOf(c.wax1, c.wax2)), CircleShape)
                .border(3.dp, c.wax1, CircleShape).clip(CircleShape)
                .combinedClickable(onClick = { vm.openLetter(row.id) }, onLongClick = { vm.openLetter(row.id) }),
                contentAlignment = Alignment.Center) { Words("启封", style = type.voiceM, color = c.waxInk) }
        }
        row.value("placeholder")?.let { Hint(it) }
        row.value("unlockAt", "unlock_at", "openAt", "deliverAt")?.let { Hint("启封时间  $it") }
    } else if (row.text.isBlank()) {
        Chip("读这封信") { vm.openLetter(row.id) }
    } else SelectionContainer { Words(row.text, style = type.voiceL) }
}

@Composable private fun Memories(a: AlmanacState, vm: KinViewModel) {
    var query by remember { mutableStateOf(a.recallQuery) }
    var correcting by remember { mutableStateOf<EntryUi?>(null) }
    Block("找回一段记忆") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(query, "关键词", Modifier.weight(1f)) { query = it }
            IconKey(GlassIcons.Search, "搜索") { vm.recall(query) }
        }
        a.recallResults.forEach { entry ->
            Entry(entry)
            Chip("修正") { correcting = entry }
        }
    }
    EntriesBlock("事件脉络", a.eventThreads)
    EntriesBlock("企业微信事件", listOfNotNull(a.wechatStatus) + a.wechatEvents)
    EntriesBlock("记忆睡眠", listOfNotNull(a.memorySleep))
    EntriesBlock("别处", a.elsewhereItems)
    correcting?.let { row ->
        var edit by remember(row) { mutableStateOf(row.text) }
        Sheet("修正记忆", { correcting = null }) {
            Field(edit, "新的记忆", multi = true) { edit = it }
            LivingGlassButton("保存", { vm.correct(row.id, edit); correcting = null }, enabled = edit.isNotBlank())
        }
    }
}

private fun decode(value: String) = Base64.getMimeDecoder().decode(value.substringAfter("base64,"))

@Composable private fun Base64Image(value: String) {
    val bitmap by produceState<ImageBitmap?>(null, value) {
        this.value = withContext(Dispatchers.Default) {
            runCatching { val bytes = decode(value); BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }
    bitmap?.let { Image(it, "图片", Modifier.fillMaxWidth()) } ?: Hint("图片暂不可用")
}

@Composable internal fun FileReaderSheet(file: FilePreviewUi, close: () -> Unit) {
    val extension = file.path.substringAfterLast('.').lowercase()
    val mime = file.mime.substringBefore(';')
    Sheet(file.path.substringAfterLast('/'), close) {
        when {
            extension in listOf("html", "htm", "svg") || mime in listOf("text/html", "image/svg+xml") -> {
                val data = if (file.base64) file.content.substringAfter("base64,")
                    else Base64.getEncoder().encodeToString(file.content.toByteArray())
                val kind = if (extension == "svg" || mime == "image/svg+xml") "image/svg+xml" else "text/html"
                AndroidView(factory = { context ->
                    WebView(context).apply {
                        settings.apply {
                            javaScriptEnabled = false
                            allowFileAccess = false
                            allowContentAccess = false
                            blockNetworkLoads = true
                            domStorageEnabled = false
                            setSupportMultipleWindows(false)
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                                if (request.url.scheme == "data") null else WebResourceResponse("text/plain", "UTF-8", null)
                        }
                        loadData(data, kind, "base64")
                    }
                }, modifier = Modifier.fillMaxWidth().height(480.dp), onRelease = { it.destroy() })
            }
            mime.startsWith("image/") || extension in listOf("png", "jpg", "jpeg", "webp", "gif") -> Base64Image(file.content)
            else -> SelectionContainer {
                val text = if (!file.base64) file.content else runCatching { decode(file.content).decodeToString() }.getOrDefault("无法读取文件")
                Words(text, style = if (extension in listOf("txt", "md", "markdown")) type.voiceM else type.body.copy(fontFamily = FontFamily.Monospace))
            }
        }
    }
}
