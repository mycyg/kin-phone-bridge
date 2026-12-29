package dev.kinbridge.network

import androidx.room.withTransaction
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.data.local.CachedSnapshotEntity
import dev.kinbridge.data.local.KinLocalDatabase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.time.Instant

class TwoTierSyncManager(
    private val prefs: AppPrefs,
    private val relayClient: KinRelayClient,
    private val database: KinLocalDatabase,
    private val onHotScreenUpdated: (suspend () -> Unit)? = null,
) {
    private val syncing = Mutex()
    private val sections = mapOf(
        "presence" to "presence", "ambient" to "ambient", "calendar7d" to "calendar_7d",
        "pagesPreview" to "pages_preview", "studioActive" to "studio_active",
        "studioRoomTails" to "studio_room_tails",
    )

    suspend fun syncHotScreen(force: Boolean = false): Result<Boolean> = networkResult {
        syncing.withLock {
            val result = relayClient.fetchHotScreen(
                sinceRev = if (force) null else prefs.lastHotScreenRev,
                ifNoneMatch = if (force) null else prefs.lastHotScreenEtag,
            )
            if (result !is HotScreenFetchResult.Updated) return@withLock false
            val bundle = Json.parseToJsonElement(result.rawJson).jsonObject
            val now = System.currentTimeMillis()
            val turns = parseTurns(bundle["dialogueTail"] ?: bundle["dialogue_tail"])
            database.withTransaction {
                for ((domain, alias) in sections) {
                    val section = bundle[domain] ?: bundle[alias] ?: continue
                    database.snapshotDao().upsert(
                        CachedSnapshotEntity(domain, section.toString(), now, result.etag, result.rev, result.source),
                    )
                }
                merge(turns, protectDrafts = true)
            }
            prefs.lastHotScreenRev = result.rev
            prefs.lastHotScreenEtag = result.etag
            onHotScreenUpdated?.invoke()
            true
        }
    }

    suspend fun loadOlderChatHistory(beforeSeq: Long, limit: Int = 40): Result<Int> =
        history(mapOf("beforeSeq" to beforeSeq.toString(), "limit" to limit.toString()))

    suspend fun reconcileChatSince(sinceSeq: Long?): Result<Int> =
        history(if (sinceSeq == null) emptyMap() else mapOf("sinceSeq" to sinceSeq.toString()))

    private suspend fun history(query: Map<String, String>): Result<Int> = networkResult {
        val data = relayClient.getJson("app/chat/history", query)
        val turns = parseTurns(Json.parseToJsonElement(data))
        database.withTransaction { merge(turns, protectDrafts = false) }
    }

    private suspend fun merge(turns: List<ReconcileTurn>, protectDrafts: Boolean): Int {
        val chat = database.chatMessageDao()
        var count = 0
        for (turn in turns) {
            val matches = chat.matching(turn.role, turn.sessionSeq, turn.clientRequestId)
            if (protectDrafts && turn.role == "user" && matches.any { it.status in setOf("PENDING", "FAILED") }) continue
            val local = matches.firstOrNull { it.status != "CONFIRMED" } ?: matches.firstOrNull()
            matches.filter { it != local }.forEach { chat.delete(it) }
            val confirmed = turn.confirmed(local)
            chat.upsert(confirmed)
            if (!protectDrafts && turn.role == "user") {
                confirmed.clientRequestId?.let { id ->
                    val queue = database.outboxDao()
                    queue.get(id)?.takeIf { it.kind == "CHAT_SEND" }?.let { queue.delete(it) }
                }
            }
            count++
        }
        return count
    }

    suspend fun loadOlderStudioRoom(taskId: String, beforeSeq: Long, limit: Int = 30): Result<String> = networkResult {
        relayClient.getJson(
            "work/room",
            mapOf("id" to taskId, "beforeSeq" to beforeSeq.toString(), "limit" to limit.toString()),
        )
    }
}

private fun JsonObject.field(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.isShutter(): Boolean =
    field("ephemeral") == "true" || field("shutter") == "true" || field("mode") in setOf("ephemeral", "shutter")

internal fun parseTurns(value: JsonElement?): List<ReconcileTurn> {
    val rows = when (value) {
        is JsonArray -> value
        is JsonObject -> if (value.isShutter()) null else (value["turns"] ?: value["messages"] ?: value["items"]) as? JsonArray
        else -> null
    } ?: return emptyList()
    return rows.mapNotNull { row ->
        val item = row as? JsonObject ?: return@mapNotNull null
        if (item.isShutter()) return@mapNotNull null
        val seq = (item.field("sessionSeq") ?: item.field("session_seq"))?.toLongOrNull()
        val id = item.field("clientRequestId") ?: item.field("client_request_id") ?: item.field("sendKey")
        if (seq == null && id.isNullOrBlank()) return@mapNotNull null
        val at = item.field("createdAtMs") ?: item.field("at") ?: item.field("createdAt")
        ReconcileTurn(
            seq, id,
            item.field("role") ?: return@mapNotNull null,
            item.field("text") ?: return@mapNotNull null,
            at?.toLongOrNull() ?: at?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
        )
    }
}
