package dev.kinbridge.network

import androidx.room.withTransaction
import dev.kinbridge.data.local.ChatSyncState
import java.io.IOException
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
            if (result == HotScreenFetchResult.NotModified) prefs.lastSnapshotMs = System.currentTimeMillis()
            if (result !is HotScreenFetchResult.Updated) return@withLock false
            val bundle = Json.parseToJsonElement(result.rawJson).jsonObject
            val now = System.currentTimeMillis()
            val session = bundle.field("sessionId")
            val turns = parseTurns(bundle["dialogueTail"] ?: bundle["dialogue_tail"], session)
            database.withTransaction {
                for ((domain, alias) in sections) {
                    val section = bundle[domain] ?: bundle[alias] ?: continue
                    database.snapshotDao().upsert(
                        CachedSnapshotEntity(domain, section.toString(), now, result.etag, result.rev, result.source),
                    )
                }
                merge(turns, protectDrafts = true)
                // An offline snapshot may be our first view of a different session.
                // Select it without counting the tail as a continuous history page.
                val chat = database.chatMessageDao()
                if (session != null && session != chat.activeSession()) {
                    chat.advance(ChatSyncState(session, chat.cursor(session) ?: 0L))
                }
            }
            prefs.lastSnapshotMs = now
            prefs.lastHotScreenRev = result.rev
            prefs.lastHotScreenEtag = result.etag
            onHotScreenUpdated?.invoke()
            true
        }
    }

    suspend fun loadOlderChatHistory(beforeSeq: Long, limit: Int = 40): Result<Int> =
        history(mapOf("beforeSeq" to beforeSeq.toString(), "limit" to limit.toString()))

    // The hot-screen tail can have gaps. Only a committed history page advances this cursor.
    suspend fun reconcileChatSince(): Result<Int> = networkResult {
        syncing.withLock {
            val dao = database.chatMessageDao()
            var session = dao.activeSession()
            var since = session?.let { dao.cursor(it) } ?: 0L
            var count = 0
            while (true) {
                val raw = relayClient.getJson("app/chat/history", mapOf("sinceSeq" to since.toString(), "limit" to "200"))
                val page = Json.parseToJsonElement(raw)
                val meta = page as? JsonObject
                val turns = parseTurns(page)
                val current = meta?.field("sessionId") ?: turns.firstOrNull()?.sessionId ?: session
                if (current != session) {
                    session = current
                    val cursor = current?.let { dao.cursor(it) } ?: 0L
                    if (cursor != since) {
                        since = cursor
                        continue
                    }
                }
                val next = meta?.field("newestSeq")?.toLongOrNull() ?: turns.mapNotNull { it.sessionSeq }.maxOrNull() ?: since
                val more = meta?.field("hasMore") == "true"
                if (more && next <= since) throw IOException("聊天记录没有翻到下一页")
                count += database.withTransaction {
                    val written = merge(turns, protectDrafts = false)
                    if (current != null) dao.advance(ChatSyncState(current, maxOf(next, since)))
                    written
                }
                if (!more) break
                since = next
            }
            count
        }
    }

    private suspend fun history(query: Map<String, String>): Result<Int> = networkResult {
        val data = relayClient.getJson("app/chat/history", query)
        val turns = parseTurns(Json.parseToJsonElement(data))
        database.withTransaction { merge(turns, protectDrafts = false) }
    }

    private suspend fun merge(turns: List<ReconcileTurn>, protectDrafts: Boolean): Int =
        reconcileChatTurns(RoomOutboxStore(database), turns, protectDrafts)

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

internal fun parseTurns(value: JsonElement?, fallbackSession: String? = null): List<ReconcileTurn> {
    val session = (value as? JsonObject)?.field("sessionId") ?: fallbackSession
    val rows = when (value) {
        is JsonArray -> value
        is JsonObject -> if (value.isShutter()) null else (value["turns"] ?: value["messages"] ?: value["items"]) as? JsonArray
        else -> null
    } ?: return emptyList()
    return rows.mapNotNull { row ->
        val item = row as? JsonObject ?: return@mapNotNull null
        if (item.isShutter()) return@mapNotNull null
        val seq = (item.field("sessionSeq") ?: item.field("session_seq"))?.toLongOrNull()
        val id = item.field("clientRequestId")?.takeIf { it.isNotBlank() }
            ?: item.field("client_request_id")?.takeIf { it.isNotBlank() }
            ?: item.field("sendKey")?.let { if (it.startsWith("r") && it.length > 1) it.drop(1) else it }
        if (seq == null && id.isNullOrBlank()) return@mapNotNull null
        val at = item.field("createdAtMs") ?: item.field("at") ?: item.field("createdAt")
        ReconcileTurn(
            seq, id,
            item.field("role") ?: return@mapNotNull null,
            item.field("text") ?: (item["blocks"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.field("text") }?.joinToString("\n")
                ?: "".takeIf { item["attachments"] is JsonArray } ?: return@mapNotNull null,
            at?.toLongOrNull() ?: at?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
            item.field("messageId")?.takeIf { it.isNotBlank() }, item.field("sessionId") ?: session,
            tools = (item["tools"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.field("name") },
            kind = if (listOf("withdrawn", "interrupted", "erased").any { item.field(it) == "true" } ||
                item.field("status") in setOf("interrupted", "withdrawn", "erased")) "unavailable" else item.field("kind"), blocksJson = (item["blocks"] as? JsonArray)?.toString(),
            attachmentsJson = (item["attachments"] as? JsonArray)?.toString(),
        )
    }
}
