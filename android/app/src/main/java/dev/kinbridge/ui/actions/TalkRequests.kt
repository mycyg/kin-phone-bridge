package dev.kinbridge.ui.actions

import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.ShutterTurnUi
import kotlinx.serialization.json.*

/** What can be done about what she remembers of one thing said. */
enum class SaidAct(internal val key: String) { TREASURE("memorable"), HUSH("quiet"), UNHUSH("unquiet"), FORGET("delete") }

internal object TalkRequests {
    /** The phone has a way of its own to talk to her; the number of the request is added where the words wait to be sent. */
    fun say(text: String, replyTo: Long?, files: List<dev.kinbridge.ui.Receipt> = emptyList()) = sends("app/chat/send") {
        put("text", text)
        known("replyToSeq", replyTo)
        if (files.isNotEmpty()) put("attachments", JsonArray(files.map { it.wire() }))
    }
    fun opinion(action: String, selection: JsonObject, requestId: String? = null, expert: String? = null,
                approval: String? = null, allow: Boolean? = null, offset: Int? = null) = sends("chat/second-opinion") {
        put("action", action)
        put("sessionId", selection.getValue("sessionId"))
        if (action == "start" || action == "list") put("selection", selection)
        known("requestId", requestId)
        known("specialistId", expert)
        if (action == "approve") { known("approvalId", approval); known("allow", allow) }
        if (action == "output") known("offset", offset)
    }
    val elsewhere = reads("elsewhere")
    fun recalled(session: Ref, message: Ref, seq: Long?) = reads("chat/provenance", "sessionId" to session.raw, "messageId" to message.raw, "align" to "lexical")
        .copy(aside = seq?.let { mapOf("sessionSeq" to it.toString()) }.orEmpty())
    fun leaveOut(session: Ref, memory: Ref, out: Boolean) = sends("chat/provenance/exclude") {
        put("sessionId", session.raw)
        put("memoryId", memory.raw)
        put("exclude", out)
    }
    fun remember(session: Ref, message: Ref, act: SaidAct) = memory(session, message, act.key)
    fun correct(session: Ref, message: Ref, text: String) = memory(session, message, "correct") { put("correction", text) }
    private fun memory(session: Ref, message: Ref, action: String, more: JsonObjectBuilder.() -> Unit = {}) = sends("chat/message-memory") {
        put("sessionId", session.raw)
        put("messageId", message.raw)
        put("action", action)
        more()
    }
    /** What is whispered stays between the two: it goes along each time, because nobody keeps it. */
    fun whisperText(text: String) = text.take(4000).dropLastWhile { it.isHighSurrogate() }
    fun whisper(text: String, before: List<ShutterTurnUi>, includeMood: Boolean = true) = sends("chat/ephemeral") {
        put("text", whisperText(text))
        put("includeMood", includeMood)
        putJsonArray("history") {
            before.takeLast(20).forEach { turn ->
                addJsonObject {
                    put("role", turn.role)
                    put("text", whisperText(turn.wire))
                }
            }
        }
    }
    fun speak(text: String, tone: String?) = sends("speak") {
        put("text", text)
        known("voiceId", tone)
    }
}
