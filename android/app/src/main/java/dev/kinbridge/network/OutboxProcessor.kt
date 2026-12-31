package dev.kinbridge.network

import androidx.room.withTransaction
import dev.kinbridge.data.local.ChatMessageEntity
import dev.kinbridge.data.local.KinLocalDatabase
import dev.kinbridge.data.local.OutboxItemEntity
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.actions.PeopleRequests
import dev.kinbridge.ui.payload
import dev.kinbridge.ui.str
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.util.UUID

data class ReconcileTurn(
    val sessionSeq: Long?,
    val clientRequestId: String?,
    val role: String,
    val text: String,
    val createdAtMs: Long? = null,
    val messageId: String? = null,
    val sessionId: String? = null,
    val tools: List<String> = emptyList(),
    val kind: String? = null,
    val blocksJson: String? = null,
    val attachmentsJson: String? = null,
    val lastFrameSeq: Long? = null,
    val retracted: Boolean = false,
    val toolSteps: List<ToolCallRecord> = emptyList(),
    val toolSummary: String? = null,
    val hasToolSnapshot: Boolean = false,
)

interface ChatMergeStore {
    suspend fun precedingUser(session: String?, seq: Long): String? = null
    suspend fun matching(role: String, seq: Long?, requestId: String?): List<ChatMessageEntity>
    suspend fun upsert(message: ChatMessageEntity)
    suspend fun delete(message: ChatMessageEntity)
    suspend fun deleteChatOutbox(requestId: String)
}

interface OutboxStore : ChatMergeStore {
    suspend fun claim(item: OutboxItemEntity, now: Long): Boolean
    suspend fun cancelHeld(id: String, now: Long): Boolean
    suspend fun get(id: String): OutboxItemEntity?
    suspend fun pending(now: Long): List<OutboxItemEntity>
    suspend fun save(item: OutboxItemEntity)
    suspend fun complete(item: OutboxItemEntity, sessionSeq: Long?)
    suspend fun confirm(turn: ReconcileTurn, partial: Boolean = false)
}

fun interface OutboxTransport {
    suspend fun send(item: OutboxItemEntity): Long?
    suspend fun command(item: OutboxItemEntity): JsonObject? {
        send(item)
        return null
    }
}

class RoomOutboxStore(
    private val db: KinLocalDatabase,
    private val schedule: (String, Long) -> Unit = { _, _ -> },
) : OutboxStore {
    private val queue = db.outboxDao()
    private val chat = db.chatMessageDao()

    override suspend fun cancelHeld(id: String, now: Long) = queue.cancelHeld(id, now) == 1
    override suspend fun claim(item: OutboxItemEntity, now: Long) = db.withTransaction {
        if (item.status == "SENDING") queue.recover(item.clientRequestId)
        queue.claim(item.clientRequestId, now) == 1
    }

    override suspend fun get(id: String) = queue.get(id)
    override suspend fun pending(now: Long) = queue.pending(now)

    override suspend fun save(item: OutboxItemEntity) {
        db.withTransaction {
            queue.upsert(item)
            if (item.kind == "CHAT_SEND") {
                val status = if (item.status in setOf("FAILED", "CONFLICT")) "FAILED" else "PENDING"
                val now = System.currentTimeMillis()
                val id = item.clientRequestId
                if (item.attemptCount == 0 && chat.get("user:$id") == null) {
                    val text = (item.requestBody()["text"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
                    chat.upsert(ChatMessageEntity("user:$id", null, id, "user", text, status, now, now, attachmentsJson = item.requestBody()["attachments"]?.toString()))
                } else chat.markUser(id, status, null, now)
            }
        }
        if (item.status == "QUEUED") schedule(item.clientRequestId, item.nextRetryAtMs)
    }

    override suspend fun complete(item: OutboxItemEntity, sessionSeq: Long?) = db.withTransaction {
        queue.delete(item)
        if (item.kind == "CHAT_SEND") {
            chat.markUser(item.clientRequestId, "CONFIRMED", sessionSeq, System.currentTimeMillis())
        }
    }

    override suspend fun precedingUser(session: String?, seq: Long) = chat.precedingUser(session, seq)
    override suspend fun matching(role: String, seq: Long?, requestId: String?) = chat.matching(role, seq, requestId)
    override suspend fun upsert(message: ChatMessageEntity) = chat.upsert(message)
    override suspend fun delete(message: ChatMessageEntity) = chat.delete(message)
    override suspend fun deleteChatOutbox(requestId: String) {
        queue.get(requestId)?.takeIf { it.kind == "CHAT_SEND" && it.status != "CONFLICT" }?.let { queue.delete(it) }
    }

    override suspend fun confirm(turn: ReconcileTurn, partial: Boolean) {
        db.withTransaction {
            // Full history may have finished this request while the stream was open.
            if (turn.clientRequestId != null && queue.get(turn.clientRequestId) == null) return@withTransaction
            val scoped = turn.copy(sessionId = turn.sessionId ?: chat.activeSession())
            // complete() removes the request together with confirming the user bubble.
            reconcileChatTurns(this@RoomOutboxStore, listOf(scoped), protectDrafts = true, partial = partial)
        }
    }
}

internal fun OutboxItemEntity.requestBody(): JsonObject = buildJsonObject {
    val path = endpoint.removePrefix("/api/v1/app/kin/").trimStart('/')
    val body = Json.parseToJsonElement(payloadJson).jsonObject
    body.forEach { (key, value) ->
        if (key != "clientRequestId") put(key, value)
    }
    expectedGeneration?.let { put("expectedGeneration", it) }
    expectedSeatRev?.let { put("expectedSeatRev", it) }
    // Studio uses strict requestId schemas. The relay header carries the same ID on every route.
    when (path) {
        "work/tell", "work/reply", "work/seat" -> put("requestId", clientRequestId)
        "app/chat/send" -> put("clientRequestId", clientRequestId)
        "app/chat/abort" -> put("clientRequestId", body.str("clientRequestId") ?: clientRequestId)
    }
}

/** An answer while it comes in. */
internal data class Writing(
    val requestId: String, val wire: String, val toolSteps: List<ToolCallRecord>, val toolSummary: String? = null,
)

class RelayOutboxTransport(
    private val relay: KinRelayClient,
    private val store: OutboxStore? = null,
    private val reconcile: suspend () -> Unit = {},
) : OutboxTransport {
    internal val streaming = kotlinx.coroutines.flow.MutableStateFlow<Writing?>(null)

    override suspend fun command(item: OutboxItemEntity): JsonObject {
        val id = item.clientRequestId
        val body = item.requestBody()
        val request = if (item.kind == HELD && item.endpoint == "people") {
            val remove = body.str("removeId") ?: throw RelayException.Conflict("{}")
            PeopleRequests.removalBody(payload(relay.getJson("people")), remove)
        } else body
        val raw = relay.postJson(item.endpoint, request.toString(), id)
        if (runCatching { Json.parseToJsonElement(raw) }.getOrNull() !is JsonObject)
            throw RelayException.HttpError(400, "无法确认消息")
        val result = payload(raw)
        if (result["ok"].toString() == "false" || result["success"].toString() == "false" ||
            result["error"] is kotlinx.serialization.json.JsonPrimitive && result["error"] != kotlinx.serialization.json.JsonNull)
            throw RelayException.HttpError(400, raw)
        if (item.endpoint in setOf("chat/message-memory", "memories/action")) relay.sensitiveRefResolver.clear()
        return result
    }

    override suspend fun send(item: OutboxItemEntity): Long? {
        val id = item.clientRequestId
        if (item.attemptCount > 0 || item.status == "SENDING") {
            reconcile()
            if (store != null && store.get(id) == null) return null
        }
        val previous = store?.matching("assistant", null, id)?.firstOrNull { it.status == "STREAMING_PARTIAL" && it.lastFrameSeq != null }
        val payload = buildJsonObject {
            item.requestBody().forEach { (key, value) -> put(key, value) }
            previous?.lastFrameSeq?.let { put("afterSeq", it) }
        }
        return try {
            relay.streamNdjson(item.endpoint, payload.toString(), id).receiveChatReply(id, store, streaming, previous)
        } catch (e: RelayException.HttpError) {
            // The previous Host rejects afterSeq before starting a turn. Its replay starts at frame zero.
            val legacyValidation = "请检查消息和附件" in e.body && "retryable" !in e.body
            if (previous == null || e.code != 400 || ("afterSeq" !in e.body && !legacyValidation)) throw e
            relay.streamNdjson(item.endpoint, item.requestBody().toString(), id).receiveChatReply(id, store, streaming)
        }
    }
}

internal suspend fun Flow<String>.receiveChatReply(
    requestId: String, store: OutboxStore?, streaming: MutableStateFlow<Writing?>, previous: ChatMessageEntity? = null,
): Long? {
    val stream = ReplyStream(previous?.text.orEmpty(), previous?.lastFrameSeq, decodeTools(previous?.tools))
    fun turn(text: String) = ReconcileTurn(stream.assistantSeq, requestId, "assistant", text,
        tools = stream.toolSteps.map { it.name }, toolSteps = stream.toolSteps, toolSummary = stream.toolSummary,
        lastFrameSeq = stream.lastFrameSeq.takeIf { stream.canResume })
    try {
        firstOrNull { line ->
            streaming.value = Writing(requestId, stream.accept(line), stream.toolSteps, stream.toolSummary)
            stream.completed
        }
        val wire = stream.finish()
        if (wire.isNotBlank() || stream.toolSteps.isNotEmpty() || stream.toolSummary != null) store?.confirm(turn(wire))
        return stream.userSeq
    } catch (e: Exception) {
        val partial = streaming.value?.wire
        if (!partial.isNullOrBlank() || stream.toolSteps.isNotEmpty()) withContext(NonCancellable) {
            store?.confirm(turn(partial.orEmpty()), partial = true)
        }
        throw e
    } finally {
        streaming.value = null
    }
}

private const val HELD = "HELD"
/** Only durable commands may be queued. Shutter and resolved reference text stay in memory. */
class OutboxProcessor(private val store: OutboxStore, private val transport: OutboxTransport) {
    // All foreground and WorkManager passes in this process share the lock. A SENDING
    // row seen inside it is a previous interrupted call, never another live sender.
    private companion object { val sending = Mutex() }

    suspend fun keep(id: String, endpoint: String, payloadJson: String, until: Long) {
        val body = Json.parseToJsonElement(payloadJson).jsonObject
        require(!body.isShutter() && !endpoint.substringBefore('?').trimEnd('/').endsWith("chat/ephemeral"))
        store.save(OutboxItemEntity(id, HELD, endpoint, payloadJson, body["expectedGeneration"]?.toString()?.toIntOrNull(),
            body["expectedSeatRev"]?.toString()?.toIntOrNull(), 0, null, "QUEUED", System.currentTimeMillis(), until,
            undoUntilMs = until, expectedRevision = body["expectedRevision"]?.toString()?.toLongOrNull()))
    }

    // Cancellation must not wait behind a long-running chat.
    suspend fun take(id: String) = store.cancelHeld(id, System.currentTimeMillis())

    suspend fun deliver(id: String, anew: (suspend () -> String)?): JsonObject? = sending.withLock {
        val item = store.get(id) ?: return@withLock null
        if (item.status == "QUEUED" && item.nextRetryAtMs <= System.currentTimeMillis())
            return@withLock dispatch(item, 1, report = true, anew = anew)
        val left = store.get(id) ?: return@withLock null
        if (left.status == "CONFLICT") throw RelayException.Conflict("{}")
        throw IOException(left.lastError)
    }

    suspend fun flushKept(): Boolean {
        flushPending()
        return store.pending(Long.MAX_VALUE).isEmpty()
    }

    suspend fun enqueueAndSend(
        kind: String,
        endpoint: String,
        payloadJson: String,
        expectedGeneration: Int? = null,
        expectedSeatRev: Int? = null,
        existingRequestId: String? = null,
    ): String {
        require(!endpoint.substringBefore('?').trimEnd('/').endsWith("chat/ephemeral"))
        val payload = Json.parseToJsonElement(payloadJson).jsonObject
        require(!payload.isShutter())
        val id = existingRequestId ?: UUID.randomUUID().toString()
        val item = OutboxItemEntity(
            id, kind, endpoint, payloadJson, expectedGeneration, expectedSeatRev,
            attemptCount = 0, lastError = null, status = "QUEUED",
            createdAtMs = System.currentTimeMillis(), nextRetryAtMs = 0,
        )
        store.save(item)
        flushPending()
        return id
    }

    suspend fun flushPending(maxAttemptsPerPass: Int = 2) = sending.withLock {
        for (item in store.pending(System.currentTimeMillis()).sortedBy { it.createdAtMs }) {
            dispatch(item, maxAttemptsPerPass)
        }
    }

    suspend fun retryItem(clientRequestId: String) = sending.withLock {
        val original = store.get(clientRequestId) ?: return@withLock
        if (original.status !in setOf("FAILED", "QUEUED") || original.undoUntilMs != null && original.undoUntilMs > System.currentTimeMillis()) return@withLock
        val item = original.copy(status = "QUEUED", lastError = null, nextRetryAtMs = 0)
        store.save(item)
        dispatch(item, 2)
    }

    private suspend fun dispatch(original: OutboxItemEntity, maxAttempts: Int, report: Boolean = false, anew: (suspend () -> String)? = null): JsonObject? {
        var item = original
        repeat(maxAttempts) {
            if (!store.claim(item, System.currentTimeMillis())) return null
            var answer: JsonObject? = null
            val seq = try {
                if (item.kind == "CHAT_SEND") transport.send(item)
                else {
                    if (anew != null) {
                        item = item.copy(payloadJson = anew())
                        store.save(item.copy(status = "SENDING"))
                    }
                    answer = transport.command(item)
                    null
                }
            } catch (e: IOException) {
                if (store.get(item.clientRequestId) == null) return null
                val attempts = item.attemptCount + 1
                val code = (e as? RelayException.HttpError)?.code
                val conflict = e is RelayException.Conflict || code == 409
                val permanent = e is RelayException.Forbidden || e is ReplyRejected || conflict ||
                    (code != null && code in 400..499 && code !in setOf(408, 429))
                val deferred = !permanent && (item.kind == HELD || code in setOf(429, 503, 504) ||
                    e is RelayException.MacOffline || e !is RelayException && it + 1 == maxAttempts)
                val wait = (e as? RelayException.HttpError)?.retryAfterMs ?: (1000L shl attempts.coerceAtMost(9))
                item = item.copy(
                    status = when {
                        conflict -> "CONFLICT"
                        permanent || !deferred && it + 1 == maxAttempts && maxAttempts > 1 -> "FAILED"
                        else -> "QUEUED"
                    },
                    nextRetryAtMs = if (deferred) System.currentTimeMillis() + wait else 0,
                    attemptCount = attempts,
                    lastError = Words.sayError(e, Words.Doing.SEND),
                )
                store.save(item)
                if (report) throw e
                if (permanent || deferred) return null
                return@repeat
            }
            store.complete(item, seq)
            return answer
        }
        return null
    }
}

internal suspend fun reconcileChatTurns(
    store: ChatMergeStore, turns: List<ReconcileTurn>, protectDrafts: Boolean, partial: Boolean = false,
): Int {
    var count = 0
    var asked: String? = null
    var session: String? = null
    for (turn in turns) {
        if (session != turn.sessionId) {
            session = turn.sessionId
            asked = null
        }
        val answer = turn.role == "assistant" && turn.kind in setOf(null, "assistant")
        if (turn.role == "user") asked = turn.clientRequestId
        else if (answer && asked == null && turn.sessionSeq != null) asked = store.precedingUser(turn.sessionId, turn.sessionSeq)
        // The host names her answer after its place, the phone after the question it was given to: before both are one, it stands there twice.
        fun compatible(row: ChatMessageEntity): Boolean {
            if (row.sessionId != turn.sessionId && !(row.sessionId == null && row.clientRequestId != null &&
                    (row.clientRequestId == turn.clientRequestId || row.clientRequestId == asked))) return false
            if (row.messageId != null && turn.messageId != null) return row.messageId == turn.messageId
            return row.sessionSeq == null || turn.sessionSeq == null || row.sessionSeq == turn.sessionSeq
        }
        // The hot tail may already have the addressed row while a live stream has
        // written a second, unnumbered one. Merge both on the full history pass.
        val direct = store.matching(turn.role, turn.sessionSeq, turn.clientRequestId).filter(::compatible)
        val streamed = if (answer && asked != null && asked != turn.clientRequestId)
            store.matching(turn.role, null, asked).filter { it.sessionSeq == null && compatible(it) }
        else emptyList()
        val matches = streamed + direct
        // Hot tails carry withdrawn rows without retractedSeqs. A live copy may still have only the send ID.
        if (turn.retracted) {
            for (row in matches) {
                store.delete(row)
                row.clientRequestId?.let { store.deleteChatOutbox(it) }
            }
            continue
        }
        if (protectDrafts && turn.role == "user" && matches.any { it.status in setOf("PENDING", "FAILED") }) continue
        if (partial && matches.any { it.status == "CONFIRMED" }) continue
        val local = matches.firstOrNull { it.status != "CONFIRMED" } ?: matches.firstOrNull()
        matches.filter { it != local }.forEach { store.delete(it) }
        val confirmed = turn.confirmed(local)
        store.upsert(if (partial) confirmed.copy(status = "STREAMING_PARTIAL") else confirmed)
        if (!protectDrafts && !partial && answer) {
            // A user echo alone does not prove that her reply finished.
            asked?.let { store.deleteChatOutbox(it) }
            turn.clientRequestId?.let { store.deleteChatOutbox(it) }
        }
        count++
    }
    return count
}

private fun ReconcileTurn.confirmed(local: ChatMessageEntity?): ChatMessageEntity {
    val now = System.currentTimeMillis()
    val withdrawn = text.trim() == "（内容已撤回）"
    return ChatMessageEntity(
        localId = local?.localId ?: "${sessionId.orEmpty()}:$role:${messageId ?: sessionSeq ?: clientRequestId}",
        sessionSeq = sessionSeq ?: local?.sessionSeq,
        clientRequestId = clientRequestId ?: local?.clientRequestId,
        role = role, text = text, status = "CONFIRMED",
        createdAtMs = createdAtMs ?: local?.createdAtMs ?: now, updatedAtMs = now,
        messageId = messageId ?: local?.messageId, sessionId = sessionId ?: local?.sessionId,
        kind = kind ?: local?.kind,
        blocksJson = if (withdrawn) null else blocksJson ?: local?.blocksJson,
        attachmentsJson = if (withdrawn) null else attachmentsJson ?: local?.attachmentsJson,
        lastFrameSeq = lastFrameSeq,
        tools = if (withdrawn) null else if (hasToolSnapshot) {
            // An explicit empty list clears earlier live details after redaction.
            ToolHistory(toolSteps, toolSummary).encode()
        } else {
            val prior = decodeTools(local?.tools)
            val steps = toolSteps.ifEmpty { tools.map(::ToolCallRecord) }.ifEmpty { prior.tools }
            ToolHistory(steps, toolSummary ?: prior.toolSummary).encode()
        },
    )
}
