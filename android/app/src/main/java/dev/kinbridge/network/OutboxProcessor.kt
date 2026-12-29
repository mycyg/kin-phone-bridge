package dev.kinbridge.network

import androidx.room.withTransaction
import dev.kinbridge.data.local.ChatMessageEntity
import dev.kinbridge.data.local.KinLocalDatabase
import dev.kinbridge.data.local.OutboxItemEntity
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
)

interface OutboxStore {
    suspend fun get(id: String): OutboxItemEntity?
    suspend fun pending(now: Long): List<OutboxItemEntity>
    suspend fun save(item: OutboxItemEntity)
    suspend fun complete(item: OutboxItemEntity, sessionSeq: Long?)
    suspend fun message(localId: String): ChatMessageEntity?
    suspend fun confirm(message: ChatMessageEntity)
}

fun interface OutboxTransport {
    suspend fun send(item: OutboxItemEntity): Long?
}

class RoomOutboxStore(private val db: KinLocalDatabase) : OutboxStore {
    private val queue = db.outboxDao()
    private val chat = db.chatMessageDao()

    override suspend fun get(id: String) = queue.get(id)
    override suspend fun pending(now: Long) = queue.pending(now)

    override suspend fun save(item: OutboxItemEntity) = db.withTransaction {
        queue.upsert(item)
        if (item.kind == "CHAT_SEND") {
            val status = if (item.status in setOf("FAILED", "CONFLICT")) "FAILED" else "PENDING"
            chat.markUser(item.clientRequestId, status, null, System.currentTimeMillis())
        }
    }

    override suspend fun complete(item: OutboxItemEntity, sessionSeq: Long?) = db.withTransaction {
        queue.delete(item)
        if (item.kind == "CHAT_SEND") {
            chat.markUser(item.clientRequestId, "CONFIRMED", sessionSeq, System.currentTimeMillis())
        }
    }

    override suspend fun message(localId: String) = chat.get(localId)

    override suspend fun confirm(message: ChatMessageEntity) = db.withTransaction {
        val existing = chat.matching(message.role, message.sessionSeq, message.clientRequestId)
        if (message.status == "STREAMING_PARTIAL" && existing.any { it.status == "CONFIRMED" }) return@withTransaction
        existing.filter { it.localId != message.localId }.forEach { chat.delete(it) }
        chat.upsert(message)
        if (message.role == "user") {
            message.clientRequestId?.let { id ->
                queue.get(id)?.takeIf { it.kind == "CHAT_SEND" }?.let { queue.delete(it) }
            }
        }
    }
}

internal fun OutboxItemEntity.requestBody(): JsonObject = buildJsonObject {
    val path = endpoint.removePrefix("/api/v1/app/kin/").trimStart('/')
    Json.parseToJsonElement(payloadJson).jsonObject.forEach { (key, value) ->
        if (key != "clientRequestId") put(key, value)
    }
    expectedGeneration?.let { put("expectedGeneration", it) }
    expectedSeatRev?.let { put("expectedSeatRev", it) }
    // Studio uses strict requestId schemas. The relay header carries the same ID on every route.
    when (path) {
        "work/tell", "work/reply", "work/seat" -> put("requestId", clientRequestId)
        "app/chat/send" -> put("clientRequestId", clientRequestId)
    }
}

class RelayOutboxTransport(
    private val relay: KinRelayClient,
    private val store: OutboxStore? = null,
) : OutboxTransport {
    internal val streaming = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, String>?>(null)

    override suspend fun send(item: OutboxItemEntity): Long? {
        val payload = item.requestBody().toString()
        if (item.kind != "CHAT_SEND") {
            relay.postJson(item.endpoint, payload, item.clientRequestId)
            return null
        }
        val stream = ReplyStream()
        try {
            relay.streamNdjson(item.endpoint, payload, item.clientRequestId).collect { line ->
                streaming.value = item.clientRequestId to stream.accept(line)
            }
            val wire = stream.finish()
            if (wire.isNotBlank()) {
                store?.confirm(ReconcileTurn(stream.assistantSeq, item.clientRequestId, "assistant", wire).confirmed(null))
            }
            return stream.userSeq
        } catch (e: IOException) {
            // Preserve only the ordinary wire stream. Reconciliation replaces it by request ID or sequence.
            val partial = streaming.value?.second
            if (!partial.isNullOrBlank()) {
                val turn = ReconcileTurn(stream.assistantSeq, item.clientRequestId, "assistant", partial)
                store?.confirm(turn.confirmed(null).copy(status = "STREAMING_PARTIAL"))
            }
            throw e
        } finally {
            streaming.value = null
        }
    }
}

/** Only durable commands may be queued. Shutter and resolved reference text stay in memory. */
class OutboxProcessor(private val store: OutboxStore, private val transport: OutboxTransport) {
    private val sending = Mutex()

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
        if (original.status == "CONFLICT" && original.endpoint == "work/tell") return@withLock
        val item = original.copy(status = "QUEUED", attemptCount = 0, lastError = null, nextRetryAtMs = 0)
        store.save(item)
        dispatch(item, 2)
    }

    private suspend fun dispatch(original: OutboxItemEntity, maxAttempts: Int) {
        var item = original
        repeat(maxAttempts) {
            store.save(item.copy(status = "SENDING"))
            val seq = try {
                transport.send(item)
            } catch (e: RelayException.Conflict) {
                store.save(item.copy(status = "CONFLICT", lastError = "桌面端刚更新了房间状态，请确认后重发"))
                return
            } catch (e: IOException) {
                val attempts = item.attemptCount + 1
                val permanent = e is RelayException.Forbidden ||
                    (e is RelayException.HttpError && e.code in 400..499 && e.code !in setOf(408, 429))
                val failed = permanent || attempts >= 2
                item = item.copy(
                    status = if (failed) "FAILED" else "QUEUED",
                    attemptCount = attempts,
                    lastError = if (e is RelayException.MacOffline) "Mac 离线，已保留草稿" else "没送到，再试一次",
                )
                store.save(item)
                if (failed) return
                return@repeat
            }
            store.complete(item, seq)
            return
        }
    }

    suspend fun reconcilePartialStream(localId: String, serverTurns: List<ReconcileTurn>): Boolean {
        val local = store.message(localId) ?: return false
        if (local.status != "STREAMING_PARTIAL" && local.status != "PENDING") return false
        val turn = serverTurns.firstOrNull {
            it.role == local.role && (
                (local.sessionSeq != null && local.sessionSeq == it.sessionSeq) ||
                    (local.clientRequestId != null && local.clientRequestId == it.clientRequestId)
                )
        } ?: return false
        store.confirm(turn.confirmed(local))
        return true
    }
}

internal fun ReconcileTurn.confirmed(local: ChatMessageEntity?): ChatMessageEntity {
    val now = System.currentTimeMillis()
    return ChatMessageEntity(
        localId = local?.localId ?: "$role:${sessionSeq ?: clientRequestId}",
        sessionSeq = sessionSeq ?: local?.sessionSeq,
        clientRequestId = clientRequestId ?: local?.clientRequestId,
        role = role, text = text, status = "CONFIRMED",
        createdAtMs = createdAtMs ?: local?.createdAtMs ?: now, updatedAtMs = now,
    )
}
