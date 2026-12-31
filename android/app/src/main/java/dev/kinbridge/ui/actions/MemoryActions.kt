package dev.kinbridge.ui.actions

import dev.kinbridge.ui.*
import dev.kinbridge.ui.actions.MemoryRequests.Act
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job

/** 日历册 › 记忆. */
class MemoryActions internal constructor(private val desk: Desk) {
    private fun memory(state: KinUiState, change: (MemoryState) -> MemoryState) = state.copy(memory = change(state.memory))

    /** What was found stands in [MemoryState.found] when this is over; null when there is nothing to look for. */
    fun search(query: String): Job? {
        desk.change { memory(it.copy(almanac = it.almanac.copy(recallQuery = query, recallResults = persistentListOf()))) { old -> old.copy(found = persistentListOf()) } }
        return if (query.isBlank()) null else desk.read(MemoryRequests.search(query))
    }
    /** What she took in last stands in [MemoryState.found] as long as nothing is looked for. A host that needs a question for an answer says nothing here, and nobody is told. */
    suspend fun lately() {
        val answer = try {
            desk.ask(MemoryRequests.search(""))
        } catch (stop: CancellationException) {
            throw stop
        } catch (_: Exception) {
            return
        }
        desk.change { if (it.almanac.recallQuery.isBlank()) memory(it) { old -> old.copy(found = answer.parseFound(desk.zone)) } else it }
    }
    private val again get() = desk.state.almanac.recallQuery.takeIf(String::isNotBlank)?.let { listOf(MemoryRequests.search(it)) }.orEmpty()

    /** A memory is seen in two places: where one searched for it, and under what she said with it in mind. Null takes it away. */
    private fun changed(state: KinUiState, one: Memory, change: (Memory) -> Memory?): KinUiState {
        val found = state.memory.found.mapNotNull { if (it.ref == one.ref) change(it) else it }
        val seen = state.dialogue.recalled?.let { recalled ->
            recalled.copy(memories = recalled.memories.mapNotNull { row -> if (row.memory.ref == one.ref) change(row.memory)?.let { row.copy(memory = it) } else row }.toImmutableList())
        }
        return state.copy(memory = state.memory.copy(found = found.toImmutableList()), dialogue = state.dialogue.copy(recalled = seen))
    }
    private fun act(one: Memory, act: Act, change: (Memory) -> Memory) = desk.act(Deed(one.about, MemoryRequests.act(one, act)) { changed(it, one, change) })
    private val Memory.about get() = "memory/${ref.raw}"

    fun treasure(one: Memory) = act(one, Act.TREASURE) { it.copy(treasured = true) }
    /** She keeps it, but does not bring it up herself; [hushed] false lets her again. */
    fun hush(one: Memory, hushed: Boolean = true) = act(one, if (hushed) Act.HUSH else Act.UNHUSH) { it.copy(quiet = hushed) }
    fun correct(one: Memory, text: String, onDone: () -> Unit = {}): Job? = text.trim().takeIf { it.isNotEmpty() && it != one.text }?.let { right ->
        desk.act(Deed(one.about, MemoryRequests.correct(one, right), again, Words.Doing.SAVE, said = Words.corrected, done = { onDone() }) {
            changed(it, one) { old -> old.copy(text = right) }
        })
    }
    fun forget(one: Memory) { desk.later(Deed(one.about, MemoryRequests.act(one, Act.FORGET)) { changed(it, one) { null } }, Words.forgotten) }

    /** What one looks at. After a change the same is read again, not the list it began with. */
    @Volatile private var threadsInSight = MemoryRequests.threads()
    @Volatile private var wechatInSight = MemoryRequests.wechat(everything = true)

    internal fun matchesList(route: String, query: Map<String, String>): Boolean {
        val current = if (route == "memories/events") threadsInSight else wechatInSight
        return current.query["query"] == query["query"] && current.query["status"] == query["status"]
    }

    fun readTopics() = desk.read(MemoryRequests.topics)
    fun readThreads(query: String? = null): Job {
        threadsInSight = MemoryRequests.threads(query?.ifBlank { null })
        return desk.read(threadsInSight)
    }
    /** How it went, which the list leaves out. */
    fun readThread(one: Ref) = desk.read(MemoryRequests.thread(one))
    /** What is null stays as it is. */
    fun correctThread(one: EventThread, title: String? = null, text: String? = null, why: String? = null, onDone: () -> Unit = {}): Job? {
        val name = title?.trim()?.takeIf { it.isNotEmpty() && it != one.title }
        val words = text?.trim()?.takeIf { it.isNotEmpty() && it != one.text }
        if (name == null && words == null) return null
        return desk.act(Deed("threads", MemoryRequests.correctThread(one, name, words, why?.ifBlank { null }), listOf(threadsInSight, MemoryRequests.thread(one.ref)),
            Words.Doing.SAVE, done = { onDone() }) { state ->
            memory(state) { it.copy(threads = it.threads.map { old -> if (old.ref == one.ref) old.copy(title = name ?: old.title, text = words ?: old.text) else old }.toImmutableList()) }
        })
    }
    /** Two stories that are one: [one] goes into [into]. */
    fun joinThreads(one: EventThread, into: EventThread, why: String? = null) =
        desk.act(Deed("threads", MemoryRequests.joinThread(one, into, why?.ifBlank { null }), listOf(threadsInSight, MemoryRequests.thread(into.ref))) { state ->
            memory(state) { it.copy(threads = it.threads.filterNot { old -> old.ref == one.ref }.toImmutableList()) }
        })

    fun previewTidyUp() = desk.read(MemoryRequests.tidyPreview())
    fun loadMoreTidyUp() = desk.state.memory.tidyUp?.takeIf { it.hasMore }?.let {
        desk.read(MemoryRequests.tidyPreview(it.nextOffset))
    }
    private fun next(ask: Ask, offset: Int?) = offset?.let {
        desk.read(ask.copy(query = ask.query + ("offset" to it.toString())))
    }
    fun olderThreads() = next(threadsInSight, desk.state.memory.nextThreads)
    fun moreWeChat() = next(wechatInSight, desk.state.memory.nextWeChat)
    fun readWeChatStatus() = desk.read(MemoryRequests.wechatStatus)
    fun readElsewhere() = desk.read(reads("elsewhere"))
    /** Takes a while: [Slow.TIDY_MEMORY]. Afterwards [MemoryState.tidyUp] holds what was put away, each to be brought back. */
    fun tidyUp() = desk.act(Deed(Slow.TIDY_MEMORY, MemoryRequests.tidyUp, again, learn = { state, answer -> state.withSection("memory/sleep/run", answer, desk.now, zone = desk.zone) },
        says = Words::nightTidied))
    fun bringBack(one: TidyItem, onRestored: () -> Unit = {}): Job? = one.back?.let { away ->
        desk.act(Deed("away/${away.raw}", MemoryRequests.bringBack(away), again,
            says = { if (it.restoredMemory()) Words.broughtBack else "恢复失败，记忆可能已过保留期" },
            done = { if (it.restoredMemory()) onRestored() },
            learn = { state, answer ->
                if (!answer.restoredMemory()) state else memory(state) {
                    it.copy(tidyUp = it.tidyUp?.let { night -> night.copy(letGo = night.letGo.filterNot { old -> old.back == away }.toImmutableList()) })
                }
            }))
    }

    // 微信

    internal fun refreshWeChat() = desk.read(wechatInSight)

    /** Without [state] show all non-archived conversations. */
    fun readWeChat(state: WeChatState? = null, query: String? = null): Job {
        wechatInSight = MemoryRequests.wechat(state, query?.ifBlank { null }, everything = state == null)
        return desk.read(wechatInSight)
    }
    /** With its notes and decisions, which the list leaves out. */
    fun readWeChatEvent(one: Ref) = desk.read(MemoryRequests.wechatEvent(one))
    /** What is null stays as it is. */
    fun changeWeChat(one: WeChatEvent, title: String? = null, text: String? = null, state: WeChatState? = null, onDone: () -> Unit = {}) =
        desk.act(Deed("wechat-events", MemoryRequests.changeWeChat(one, title?.trim(), text?.trim(), state), listOf(wechatInSight), Words.Doing.SAVE, done = { onDone() }) { known ->
            memory(known) {
                it.copy(wechat = it.wechat.map { old ->
                    if (old.ref == one.ref) old.copy(title = title ?: old.title, text = text ?: old.text, state = state ?: old.state) else old
                }.toImmutableList())
            }
        })
    fun putAway(one: WeChatEvent, away: Boolean = true) = changeWeChat(one, state = if (away) WeChatState.AWAY else WeChatState.ONGOING)
    fun joinWeChat(into: WeChatEvent, others: List<WeChatEvent>, note: String? = null): Job? {
        val gone = others.map { it.ref }.toImmutableSet() - into.ref
        if (gone.isEmpty()) return null
        return desk.act(Deed("wechat-events", MemoryRequests.joinWeChat(into, others.filter { it.ref in gone }, note?.ifBlank { null }), listOf(wechatInSight)) { state ->
            memory(state) { it.copy(wechat = it.wechat.filterNot { old -> old.ref in gone }.toImmutableList()) }
        })
    }
    /** Looks into the chats once more. Takes a while: [Slow.SYNC_WECHAT]. */
    fun syncWeChat() = desk.act(Deed(Slow.SYNC_WECHAT, MemoryRequests.syncWeChat, listOf(wechatInSight, MemoryRequests.wechatStatus), says = Words::chatsRead))
}
