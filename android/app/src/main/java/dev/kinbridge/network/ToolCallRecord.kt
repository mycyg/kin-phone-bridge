package dev.kinbridge.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

@Serializable
data class ToolCallRecord(
    val name: String,
    val id: String? = null,
    val arguments: JsonObject? = null,
    val summary: String? = null,
    val status: String? = null,
    val count: Int? = null,
    val detail: String? = null,
    val durationMs: Long? = null,
)

@Serializable
internal data class ToolHistory(val tools: List<ToolCallRecord> = emptyList(), val toolSummary: String? = null) {
    fun encode(): String? = when {
        toolSummary != null -> Json.encodeToString(this)
        tools.isEmpty() -> null
        tools.all { it == ToolCallRecord(it.name) } -> tools.joinToString("\n") { it.name }
        else -> Json.encodeToString(this)
    }
}

private fun JsonObject.word(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

private fun parseArguments(element: JsonElement?): JsonObject? = when (element) {
    is JsonObject -> element
    is JsonPrimitive -> if (element.isString) element.content.trim().takeIf { it.startsWith("{") }
        ?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() } else null
    else -> null
}

internal fun MutableList<ToolCallRecord>.acceptTool(event: JsonObject) {
    val id = event.word("id")
    val index = if (id == null) -1 else indexOfFirst { it.id == id }
    val old = getOrNull(index)
    val status = event.word("status") ?: old?.status
    if (status == "running" && (old?.status == "done" || old?.status == "error")) return
    val name = event.word("name") ?: event.word("tool") ?: old?.name ?: event.word("text")
        ?: if (event.word("summary") != null || id != null) "" else return
    val rawArgs = event["arguments"] ?: event["args"]
    val parsedArgs = parseArguments(rawArgs) ?: old?.arguments
    val fallbackDetail = if (parsedArgs == null) (rawArgs as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() && it != "{}" } else null
    val step = ToolCallRecord(
        name.trim(), id, parsedArgs,
        event.word("summary") ?: old?.summary?.takeIf { status == old.status }, status,
        event.word("count")?.toIntOrNull() ?: old?.count, event.word("detail") ?: old?.detail ?: fallbackDetail,
        event.word("durationMs")?.toLongOrNull()?.takeIf { it >= 0 } ?: old?.durationMs,
    )
    if (index < 0) add(step) else this[index] = step
}

internal fun toolHistory(value: JsonElement?): ToolHistory {
    val obj = value as? JsonObject
    val rows = (obj?.get("tools") ?: value) as? JsonArray
    val steps = buildList<ToolCallRecord> {
        rows?.forEach { row ->
            when (row) {
                is JsonObject -> acceptTool(row)
                is JsonPrimitive -> row.contentOrNull?.let { add(ToolCallRecord(it)) }
                else -> Unit
            }
        }
        if (rows == null && obj?.word("name") != null) acceptTool(obj)
    }
    return ToolHistory(steps, obj?.word("toolSummary"))
}

internal fun decodeTools(raw: String?): ToolHistory {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return ToolHistory()
    return if (value.first() in "{[") toolHistory(runCatching { Json.parseToJsonElement(value) }.getOrNull())
    else ToolHistory(value.lines().filter(String::isNotBlank).map(::ToolCallRecord))
}
