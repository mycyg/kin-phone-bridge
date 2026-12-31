package dev.kinbridge.ui.actions

import dev.kinbridge.ui.EventThread
import dev.kinbridge.ui.Memory
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.WeChatEvent
import dev.kinbridge.ui.WeChatState
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.put

internal object MemoryRequests {
    val topics = reads("memories/topics", "offset" to "0", "limit" to "40")
    fun threads(query: String? = null, limit: Int = 20, offset: Int = 0) = reads("memories/events", "offset" to offset.toString(), "query" to query, "limit" to limit.toString())
    fun thread(id: Ref) = reads("memories/event", "id" to id.raw)
    fun tidyPreview(offset: Int = 0, limit: Int = 30) = reads("memory/sleep/preview",
        "limit" to limit.toString(), "offset" to offset.toString(), "max_chars" to "280")
    val wechatStatus = reads("wechat-archive/status")

    fun search(query: String) = sends("recall") { put("query", query) }
    /** The host finds a memory by its old words as well. */
    fun correct(memory: Memory, text: String) = sends("correct") {
        put("id", memory.ref.raw)
        put("text", text)
        put("memory", memory.text)
    }
    enum class Act(internal val key: String) { TREASURE("memorable"), HUSH("quiet"), UNHUSH("unquiet"), FORGET("delete") }
    fun act(memory: Memory, act: Act) = sends("memories/action") {
        put("action", act.key)
        put("id", memory.ref.raw)
        known("kind", memory.kind?.raw)
    }

    fun correctThread(thread: EventThread, title: String?, text: String?, why: String?) = sends("memories/event/revise") {
        put("action", "correct")
        put("id", thread.ref.raw)
        put("expectedRevision", thread.revision ?: 0)
        known("reason", why)
        known("title", title)
        known("text", text)
    }
    /** [thread] goes into [into]. */
    fun joinThread(thread: EventThread, into: EventThread, why: String?) = sends("memories/event/revise") {
        put("action", "merge")
        put("id", thread.ref.raw)
        put("expectedRevision", thread.revision ?: 0)
        put("targetId", into.ref.raw)
        put("targetRevision", into.revision ?: 0)
        known("reason", why)
    }

    val tidyUp = sends("memory/sleep/run")
    fun bringBack(away: Ref) = sends("memory/sleep/restore") { put("archive_id", away.raw) }

    private val states = mapOf(WeChatState.ONGOING to "ongoing", WeChatState.WAITING to "pending", WeChatState.SETTLED to "resolved", WeChatState.AWAY to "archived")
    /** Without a state the host tells of what still goes on, and with [everything] of what is settled or put away too. */
    fun wechat(state: WeChatState? = null, query: String? = null, limit: Int = 20, everything: Boolean = false, offset: Int = 0) =
        reads("wechat-archive/events", "offset" to offset.toString(), "compact" to "1", "status" to (state?.let(states::getValue) ?: "all".takeIf { everything }), "query" to query, "limit" to limit.toString())
    fun wechatEvent(id: Ref) = reads("wechat-archive/event", "eventId" to id.raw)
    fun progress(event: WeChatEvent, note: String) = sends("wechat-archive/event/update") {
        put("eventId", event.ref.raw)
        put("expectedRevision", requireNotNull(event.revision))
        putJsonObject("addProgress") { put("note", note) }
    }
    fun changeWeChat(event: WeChatEvent, title: String? = null, text: String? = null, state: WeChatState? = null) = sends("wechat-archive/event/update") {
        put("eventId", event.ref.raw)
        known("expectedRevision", event.revision)
        known("title", title)
        known("status", state?.let(states::getValue))
        known("summary", text)
    }
    fun joinWeChat(into: WeChatEvent, others: List<WeChatEvent>, note: String?) = sends("wechat-archive/event/merge") {
        put("targetEventId", into.ref.raw)
        known("expectedRevision", into.revision)
        words("sourceEventIds", others.map { it.ref.raw })
        known("progressNote", note)
    }
    val syncWeChat = sends("wechat-archive/sync")
}
