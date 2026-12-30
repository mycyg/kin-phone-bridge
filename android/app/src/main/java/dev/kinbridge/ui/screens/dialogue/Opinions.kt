package dev.kinbridge.ui.screens.dialogue

import androidx.compose.runtime.*
import dev.kinbridge.network.networkResult
import dev.kinbridge.ui.*
import dev.kinbridge.ui.actions.TalkRequests
import dev.kinbridge.ui.glass.GlassSheet
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.type
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

internal fun ChatTurnUi.selections(active: String?): List<JsonObject> {
    val sid = session?.raw ?: return emptyList()
    val mid = message?.raw ?: return emptyList()
    val seq = sessionSeq ?: return emptyList()
    if (sid != active || seq < 0 || role != "assistant" || status != "CONFIRMED" || text.isBlank() || text.trim() == "（内容已撤回）") return emptyList()
    fun select(index: Int?) = buildJsonObject {
        put("sessionId", sid)
        put("messageId", mid)
        put("seq", seq)
        put("kind", kind)
        index?.let { put("blockIndex", it) }
    }
    if (kind == "kin-said") return listOf(select(null))
    if (kind != "assistant") return emptyList()
    val blocks = runCatching { Json.parseToJsonElement(blocksJson.orEmpty()) as? JsonArray }.getOrNull() ?: return emptyList()
    val rawContent = blocks.any { (it as? JsonObject)?.str("type") != "text" }
    return blocks.mapIndexedNotNull { index, entry ->
        val block = entry as? JsonObject ?: return@mapIndexedNotNull null
        if (block.str("type") != "text" || block.str("text") == null || block.str("text") == "（内容已撤回）" ||
            block.str("public") == "false" || listOf("hidden", "interrupted", "withdrawn", "erased").any { block.flag(it) }) null
        else {
            val original = if ("blockIndex" in block) (block["blockIndex"] as? JsonPrimitive)?.intOrNull else index.takeIf { rawContent }
            original?.takeIf { it >= 0 }?.let(::select)
        }
    }
}

@Composable
internal fun Opinions(vm: KinViewModel, selection: JsonObject, crew: Crew?, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var rows by remember(selection) { mutableStateOf(emptyList<JsonObject>()) }
    var problem by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val ids = remember(selection) { mutableMapOf<String, String>() }
    suspend fun reload() {
        rows = vm.opinion(TalkRequests.opinion("list", selection)).rows("requests")
    }
    fun act(action: String, row: JsonObject = emptyObject, expert: String? = null, allow: Boolean? = null) {
        if (busy) return
        busy = true
        scope.launch {
            problem = networkResult {
                val id = expert?.let { ids.getOrPut(it) { UUID.randomUUID().toString() } } ?: row.str("requestId")
                if (action != "list") {
                    val summary = (row["summary"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val offset = row.int("nextOffset") ?: summary.codePointCount(0, summary.length)
                    val answer = vm.opinion(TalkRequests.opinion(action, selection, id, expert,
                        row.obj("approval").str("approvalId"), allow, offset))
                    if (action == "output") {
                        rows = rows.map {
                            if (it != row) it else row + buildJsonObject {
                                put("summary", summary + (answer["text"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                                put("nextOffset", answer.int("nextOffset"))
                                put("truncated", answer.int("nextOffset") != null)
                            }
                        }
                        return@networkResult
                    }
                    if (expert != null) ids.remove(expert)
                }
                reload()
            }.isFailure
            busy = false
        }
    }
    LaunchedEffect(selection) { vm.tasks.readCrew(); act("list") }
    LaunchedEffect(rows, busy) {
        if (busy || problem) return@LaunchedEffect
        val running = rows.firstOrNull { it.str("state") == "running" && it.obj("approval").isEmpty() } ?: return@LaunchedEffect
        delay(2000)
        act("status", running)
    }
    GlassSheet("听听别人怎么说", close) {
        crew?.helpers?.filter { it.ready }?.forEach { member ->
            LivingGlassButton("问问" + member.helper.name, { act("start", expert = member.helper.ref.raw) }, enabled = !busy)
        }
        if (!busy && !problem && rows.isEmpty() && crew?.helpers.orEmpty().none { it.ready })
            Words("现在没有能问的帮手", style = type.body)
        if (problem) LivingGlassButton("没读到，再试一次", { act("list") })
        rows.forEach { row ->
            val name = crew?.helpers?.find { it.helper.ref.raw == row.str("specialistId") }?.helper?.name ?: "帮手"
            val approval = row.obj("approval")
            val state = row.str("state")
            Words(name + " · " + when {
                approval.isNotEmpty() -> "等你点头"
                state == "completed" -> "说完了"
                state == "running" -> "正在想"
                state == "cancelled" -> "停下了"
                else -> "没读到"
            }, style = type.body)
            if (approval.isNotEmpty()) {
                LivingGlassButton("同意", { act("approve", row, allow = true) })
                LivingGlassButton("不同意", { act("approve", row, allow = false) })
            }
            if (state == "running") LivingGlassButton("停下", { act("cancel", row) })
            row.str("summary")?.let { Words(plain(it), style = type.body) }
            if (row.flag("truncated")) LivingGlassButton("接着看", { act("output", row) })
            if (state == "completed" && !row.flag("delivered")) LivingGlassButton("告诉她", { act("tell", row) })
        }
    }
}
