package dev.kinbridge.network

import kotlinx.serialization.json.*
import java.io.IOException

internal class ReplyRejected : IOException("发送失败")

internal typealias ToolCall = Pair<String, JsonObject>

/** Accumulate wire text. Partial reference prefixes are held until the next delta. */

internal class ReplyStream(initial: String = "", afterSeq: Long? = null, history: ToolHistory = ToolHistory()) {
    private val reached = history.tools.toMutableList()
    val toolSteps: List<ToolCallRecord> get() = reached.toList()
    val tools: List<ToolCall> get() = reached.map { it.name to (it.arguments ?: JsonObject(emptyMap())) }
    var toolSummary: String? = history.toolSummary
        private set
    val canResume get() = !buffer.hasPending
    private var pendingEvent: String? = null
    private var buffer = StreamingRefBuffer()
    private val wire = StringBuilder(initial)
    var userSeq: Long? = null
        private set
    var assistantSeq: Long? = null
        private set
    var lastFrameSeq: Long? = afterSeq
        private set
    var completed: Boolean = false
        private set

    fun accept(line: String): String {
        val frame = line.trim()
        if (completed || frame.isEmpty() || frame.startsWith(':')) return wire.toString()
        if (frame.startsWith("event:")) {
            pendingEvent = frame.substringAfter(':').trim()
            return wire.toString()
        }
        val sse = frame.startsWith("data:")
        val name = if (sse) pendingEvent else null
        val data = if (sse) {
            pendingEvent = null
            frame.substringAfter(':').trim()
        } else frame
        if (data == "[DONE]") {
            completed = true
            return wire.toString()
        }
        if (name == "error") throw ReplyRejected()
        if (data.isEmpty()) {
            if (name == "done") completed = true
            return wire.toString()
        }
        val event = try {
            Json.parseToJsonElement(data).jsonObject
        } catch (e: IllegalArgumentException) {
            throw IOException("回复不完整", e)
        }
        fun value(key: String) = (event[key] as? JsonPrimitive)?.contentOrNull
        val type = name ?: value("type") ?: value("event")
        val frameSeq = value("seq")?.toLongOrNull()
        if (frameSeq != null && frameSeq <= (lastFrameSeq ?: -1L)) return wire.toString()
        if (value("type") == "error" || value("event") == "error" || value("ok") == "false") throw ReplyRejected()
        if (frameSeq != null) lastFrameSeq = frameSeq
        val seq = (value("sessionSeq") ?: value("session_seq"))?.toLongOrNull()
        val role = value("role")
        if (role == "assistant") assistantSeq = seq ?: assistantSeq
        else userSeq = userSeq ?: value("userSeq")?.toLongOrNull() ?: seq
        if (role in setOf("user", "system", "tool") || type in setOf("reasoning", "hidden", "internal", "analysis", "tool_result") ||
            value("hidden") == "true" || value("public") == "false") return wire.toString()
        if (type == "tool") {
            reached.acceptTool(event)
            return wire.toString()
        }
        val delta = value("delta") ?: value("chunk") ?: value("token")
        val text = value("reply") ?: value("text") ?: value("content") ?: value("answer")
        val isTerminal = type in listOf("done", "final", "complete")
        if (isTerminal) {
            toolSummary = value("toolSummary") ?: toolSummary
            completed = true
        }
        if (delta == null && !text.isNullOrEmpty() && (isTerminal || type == "message")) {
            wire.clear()
            buffer = StreamingRefBuffer()
        }
        if (type !in listOf("ack", "meta", "status", "thinking", "tool")) wire.append(buffer.append(delta ?: text.orEmpty()))
        return wire.toString()
    }

    fun finish(): String {
        if (!completed) throw IOException("回复中断，等待恢复")
        return wire.append(buffer.flush()).toString()
    }
}
