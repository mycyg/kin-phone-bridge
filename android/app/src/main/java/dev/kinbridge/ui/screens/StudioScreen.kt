package dev.kinbridge.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.*
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.scene.*
import dev.kinbridge.ui.theme.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import kotlinx.serialization.json.*

internal val StudioTaskUi.safeTitle get() = if (tainted) "私密任务" else title.ifBlank { "Kin 的任务" }
private val groups = listOf("等你点头", "正在做", "做完的", "收起来")
private val specialists = listOf("Claude", "Codex", "AGY", "Gemini")
private val tiers = listOf("先问你", "先问 Kin", "件事内放行", "放手做")
private val permissions = listOf("ask_owner", "ask_kin", "task", "full")

@Composable internal fun StudioScreen(s: StudioState, vm: KinViewModel) {
    var launch by remember { mutableStateOf(false) }
    var archived by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 76.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(Modifier.fillMaxWidth().panel().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Words("工作室", Modifier.weight(1f), type.title2)
                    Chip(if (s.watchServiceActive) "后台盯着 · 已开" else "后台盯着", s.watchServiceActive) {
                        vm.watchTask(!s.watchServiceActive)
                    }
                    IconKey(GlassIcons.Refresh, "刷新") { vm.refresh() }
                }
            }
            StudioGroup.entries.forEach { group ->
                val tasks = s.tasks.filter { it.group == group }
                item {
                    Row(Modifier.fillMaxWidth().panel(18.dp).clickable(enabled = group == StudioGroup.ARCHIVED) {
                        archived = !archived
                    }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Words(groups[group.ordinal], Modifier.weight(1f), type.voiceM)
                        Hint(tasks.size.toString())
                        if (group == StudioGroup.ARCHIVED) GlassIcon(GlassIcons.ChevronRight, glassColors.lum,
                            Modifier.graphicsLayer { rotationZ = if (archived) 90f else 0f })
                    }
                }
                if (group != StudioGroup.ARCHIVED || archived) items(tasks) { task ->
                    Block(modifier = Modifier.clickable { vm.selectTask(task.id) }) {
                        Words(task.safeTitle, style = type.voiceL)
                        Hint("协作席位 ${task.workerCount}" + if (task.approvals.isNotEmpty()) "   ·   ${task.approvals.size} 项待确认" else "")
                        if (!task.tainted) task.approvals.firstOrNull()?.takeUnless { it.tainted }?.let { Words(it.summary, lines = 2) }
                    }
                }
            }
        }
        LivingGlassButton("新任务", { launch = true }, Modifier.align(Alignment.BottomEnd).padding(10.dp),
            GlassButtonStyle.SOLID, icon = GlassIcons.Plus)
    }
    if (launch) StudioLaunchSheet(s, vm) { launch = false }
    s.selectedTaskId?.let { id -> key(id) { StudioRoomSheet(id, s, vm) } }
}

@Composable private fun StudioRoomSheet(id: String, s: StudioState, vm: KinViewModel) {
    val task = s.tasks.find { it.id == id }
    val privateTask = task?.tainted != false || s.roomTainted
    var inspect by remember { mutableStateOf(false) }
    var knot by remember(s.generation) { mutableStateOf<WeaveKnotUi?>(null) }
    val reduced = vm.state.value.settings.reducedMotion
    val events = remember(s.roomEvents, s.unsealedBatches) {
        s.roomEvents.distinctBy { if (it.blind && it.batchId !in s.unsealedBatches) "blind:${it.batchId}" else it.id }
    }
    Sheet(if (privateTask) "私密任务" else task.safeTitle, { vm.selectTask(null) }, scroll = false) {
        Strip {
            Chip("任务详情") { inspect = true }
            s.seats.forEach { seat ->
                Row(Modifier.glassKey(glassColors, 24.dp).clickable { inspect = true }.padding(10.dp),
                    Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                    val c = glassColors
                    val color = when (seat.name.lowercase()) {
                        "claude" -> c.whoClaude
                        "codex" -> c.whoCodex
                        "agy" -> c.whoAgy
                        else -> c.whoGemini
                    }
                    Canvas(Modifier.size(18.dp)) {
                        val stroke = Stroke(2.dp.toPx())
                        drawCircle(c.ink3.copy(.4f), style = stroke)
                        seat.quotaFraction?.let { drawArc(color, -90f, it.toFloat() * 360, false, style = stroke) }
                    }
                    Words(seat.name, style = type.label)
                    if (seat.claudeCnDesensitize) GlassIcon(GlassIcons.Shield, c.lum, Modifier.size(16.dp), "已脱敏")
                }
            }
        }
        val list = rememberLazyListState()
        LaunchedEffect(events.lastOrNull()?.id) { if (list.firstVisibleItemIndex == 0) list.scrollToItem(0) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(s.pendingQuestions.asReversed()) { q ->
                var answer by remember(q.id) { mutableStateOf("") }
                Block {
                    Words(q.headline)
                    Field(answer, "回复 Kin", multi = true) { answer = it }
                    Chip("回复", enabled = answer.isNotBlank()) { vm.replyQuestion(id, q.id, answer) }
                }
            }
            items(events.asReversed(), key = { "event:" + it.id }) { e ->
                val batch = e.batchId
                if (e.blind && batch !in s.unsealedBatches) {
                    if (batch != null) BlindFrostReveal(batch, reduced) { vm.unseal(id, batch) }
                    else Hint("尚未揭晓")
                } else {
                    Column(Modifier.fillMaxWidth().glassWell(glassColors, 18.dp).padding(12.dp), Arrangement.spacedBy(8.dp)) {
                        Hint(e.actor.ifBlank { "Kin" })
                        EvidenceText(e, knot)
                        e.kinNotes.forEach { Hint("Kin · " + it.headline) }
                        e.files.forEach { f ->
                            val path = f.value("path", "file") ?: f.id.ifBlank { f.headline }
                            LivingGlassButton(path.substringAfterLast('/'), { vm.openWorkFile(id, path) })
                        }
                        if (e.knots.isNotEmpty()) Heading("交汇处")
                        e.knots.forEach { k ->
                            Words(k.text, Modifier.fillMaxWidth().background(
                                if (k == knot) glassColors.depth else glassColors.raised, RoundedCornerShape(12.dp))
                                .clickable { knot = if (knot == k) null else k }.padding(10.dp))
                            if (k == knot) k.evidence.forEach { Words(it.headline, color = glassColors.lum) }
                        }
                    }
                }
            }
            if (events.isEmpty()) item { Hint("暂无房间消息") }
            if (events.any { it.seq != null }) item {
                LivingGlassButton(if (s.loadingOlderRoom) "读取中…" else "加载更早记录", vm::loadOlderRoom, enabled = !s.loadingOlderRoom)
            }
        }
        if (s.pendingApprovals.isNotEmpty()) ApprovalBar(s, privateTask, vm)
        if (!privateTask) Steering(s, vm)
    }
    if (inspect) StudioInspectorSheet(id, s, task, privateTask, vm) { inspect = false }
    s.filePreview?.let { FileReaderSheet(it, vm::closeWorkFile) }
}

@Composable private fun EvidenceText(event: StudioRoomEventUi, knot: WeaveKnotUi?) {
    val source = displayText(event.text, emptyMap())
    val mark = SpanStyle(background = glassColors.warn.copy(.4f))
    Text(buildAnnotatedString {
        append(source)
        knot?.evidence?.forEach { e ->
            val target = e.value("eventId", "event_id", "sourceId", "seq")
            if (target != null && target != event.id && target != event.seq?.toString()) return@forEach
            val start = e.value("start", "from")?.toIntOrNull()
            val end = e.value("end", "to")?.toIntOrNull()
            if (start != null && end != null && start >= 0 && end in start..source.length) addStyle(mark, start, end)
            else if (e.text.isNotBlank()) Regex(Regex.escape(e.text)).findAll(source).forEach {
                addStyle(mark, it.range.first, it.range.last + 1)
            }
        }
    }, color = glassColors.ink, style = type.voiceM)
}

@Composable private fun ApprovalBar(studio: StudioState, privateTask: Boolean, vm: KinViewModel) {
    val approvals = studio.pendingApprovals
    var index by remember(approvals) { mutableIntStateOf(0) }
    val approval = approvals[index]
    var more by remember(approval) { mutableStateOf(false) }
    val canAlways = studio.canAlwaysAllow(approval)
    Column(Modifier.fillMaxWidth().heightIn(max = 214.dp).verticalScroll(rememberScrollState())
        .glassKey(glassColors, 18.dp).padding(10.dp), Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Words(if (privateTask || approval.tainted) "私密任务需要确认" else approval.summary.ifBlank { "需要小光确认" },
                Modifier.weight(1f))
            if (approvals.size > 1) Chip("${index + 1} / ${approvals.size}") { index = (index + 1) % approvals.size }
        }
        if (approval.highRisk) Words("高风险操作", color = glassColors.danger)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LivingGlassButton("拒绝", { vm.answerApproval(approval, false) }, Modifier.weight(1f), GlassButtonStyle.KEY)
            LivingGlassButton("允许一次", { vm.answerApproval(approval, true) }, Modifier.weight(1.4f), GlassButtonStyle.SOLID)
            if (canAlways) IconKey(GlassIcons.Menu, "更多授权方式") { more = !more }
        }
        if (canAlways && more) LivingGlassButton("本任务总是允许", { vm.answerApproval(approval, true, true) })
    }
}

@Composable private fun Steering(s: StudioState, vm: KinViewModel) {
    val recipients = listOf("Kin") + specialists.map { "@$it" } + "@all"
    val target = recipients.firstOrNull { s.roomDraft.startsWith("$it ") } ?: "Kin"
    val message = s.roomDraft.removePrefix("$target ")
    fun edit(to: String, text: String) { vm.editRoomDraft(if (to == "Kin") text else "$to $text") }
    if (s.conflictBanner != null) {
        Row(Modifier.background(glassColors.warn.copy(.14f), RoundedCornerShape(14.dp)).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Words(s.conflictBanner, Modifier.weight(1f), type.label, glassColors.warn)
            Chip("核对后重发", enabled = message.isNotBlank()) { vm.tellRoom() }
        }
    }
    Strip { recipients.forEach { name -> Chip(name, name == target) { edit(name, message) } } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Field(message, "补充一句", Modifier.weight(1f), multi = true) { edit(target, it) }
        if (s.conflictBanner == null) IconKey(GlassIcons.Send, "发送") { if (message.isNotBlank()) vm.tellRoom() }
    }
}

@Composable private fun StudioInspectorSheet(id: String, s: StudioState, task: StudioTaskUi?, privateTask: Boolean,
    vm: KinViewModel, close: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    Sheet("任务详情", close) {
        LivingGlassTabs(listOf("席位与控制", "结果与改动", "检查点与输出"), tab, { tab = it })
        when (tab) {
            0 -> {
                s.seats.forEach { seat ->
                    Block(seat.name) {
                        seat.quotaFraction?.let { Hint("已用额度 ${(it * 100).toInt()}%") }
                        Strip {
                            tiers.forEachIndexed { i, label ->
                                Chip(label, seat.permission == permissions[i] || seat.tier == i + 1) {
                                    vm.changeSeat(id, seat.id, permissions[i], seat.claudeCnDesensitize)
                                }
                            }
                        }
                        if (seat.name.contains("Claude", true) || seat.id.contains("claude", true))
                            Toggle("发给 Claude 前脱敏", seat.claudeCnDesensitize) {
                                vm.changeSeat(id, seat.id, seat.permission, it)
                            }
                    }
                }
                if (!privateTask) {
                    var title by remember { mutableStateOf(task?.title.orEmpty()) }
                    Field(title, "任务名") { title = it }
                    Chip("重命名", enabled = title.isNotBlank()) { vm.rename(id, title) }
                }
                val archived = task?.group == StudioGroup.ARCHIVED
                Strip {
                    Chip(if (archived) "恢复任务" else "收起来") { vm.archive(id, !archived) }
                    LivingGlassButton("停止执行", { vm.cancelRun(id) }, danger = true)
                }
            }
            1 -> if (!privateTask) {
                RecipeChip { vm.saveRecipe(id) }
                task?.results?.forEach { Entry(it) }
                val visible = s.roomEvents.filterNot { it.blind && it.batchId !in s.unsealedBatches }
                visible.filter { it.type in listOf("result", "diff", "change", "final", "completed", "output") || it.files.isNotEmpty() }
                    .ifEmpty { visible.takeLast(1) }.forEach { event ->
                        Words(event.text)
                        event.files.forEach { row ->
                            val path = row.value("path") ?: row.id.ifBlank { row.headline }
                            Chip(path.substringAfterLast('/')) { vm.openWorkFile(id, path) }
                        }
                    }
                if (s.recipes.isNotEmpty()) EntriesBlock("已存配方", s.recipes)
            } else Hint("私密任务的结果留在 Mac 上")
            2 -> {
                var confirm by remember { mutableStateOf<String?>(null) }
                EntriesBlock("检查点", s.checkpoints) { cp ->
                    if (confirm == cp.id) Strip {
                        Chip("取消") { confirm = null }
                        LivingGlassButton("确认回滚", { vm.restoreCheckpoint(id, cp.id); confirm = null }, danger = true)
                    } else Chip("回滚到这里") { confirm = cp.id }
                }
                if (!privateTask) {
                    LivingGlassButton("读取输出", { vm.openOutput(id) })
                    SelectionContainer { Column { s.outputPages.forEach { Entry(it) } } }
                    s.outputCursor?.let { cursor -> Chip("下一页") { vm.openOutput(id, cursor) } }
                }
            }
        }
    }
}

@Composable private fun RecipeChip(save: () -> Unit) = Chip("保存为配方", action = save)

@Composable private fun StudioLaunchSheet(s: StudioState, vm: KinViewModel, close: () -> Unit) {
    var crew by remember { mutableStateOf(setOf<String>()) }
    var blind by remember { mutableStateOf(false) }
    var tier by remember { mutableIntStateOf(0) }
    Sheet("新任务", close) {
        Field(s.launchDraft, "想让 Kin 和大家做什么？", multi = true, onChange = vm::editLaunchDraft)
        Hint("协作席位")
        Strip {
            specialists.forEach { name ->
                Chip(name, name in crew) { crew = if (name in crew) crew - name else crew + name }
            }
        }
        Toggle("并行盲审", blind) { blind = it }
        Strip { tiers.forEachIndexed { i, label -> Chip(label, i == tier) { tier = i } } }
        LivingGlassButton("交给 Kin", {
            vm.launchTask(options = buildJsonObject {
                put("crew", JsonArray(crew.map { JsonPrimitive(it.lowercase()) }))
                put("blind", blind)
                put("permission", permissions[tier])
            })
            close()
        }, Modifier.fillMaxWidth(), GlassButtonStyle.SOLID, enabled = s.launchDraft.isNotBlank())
    }
}
