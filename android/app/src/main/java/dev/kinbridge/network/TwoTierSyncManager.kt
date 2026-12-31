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
            syncHistory(dao.activeSession(), dao::cursor, relayClient) { turns, state, retracted ->
                database.withTransaction {
                    val written = merge(turns, protectDrafts = false)
                    if (state != null) {
                        database.openHelper.writableDatabase.removeRetracted(state.sessionId, retracted)
                        dao.advance(state)
                    }
                    written
                }
            }
        }
    }

    private suspend fun history(query: Map<String, String>): Result<Int> = networkResult {
        val data = relayClient.getJson("app/chat/history", query)
        val page = Json.parseToJsonElement(data)
        val turns = parseTurns(page)
        database.withTransaction {
            val written = merge(turns, protectDrafts = false)
            val session = (page as? JsonObject)?.field("sessionId") ?: turns.firstOrNull()?.sessionId
                ?: database.chatMessageDao().activeSession()
            if (session != null) database.openHelper.writableDatabase.removeRetracted(session, page.retractions())
            written
        }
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

internal fun androidx.sqlite.db.SupportSQLiteDatabase.removeRetracted(session: String, seqs: Set<Long>) {
    for (seq in seqs) {
        execSQL("DELETE FROM chat_messages WHERE sessionId = ? AND sessionSeq = ?", arrayOf(session, seq))
    }
}

internal suspend fun syncHistory(
    active: String?,
    cursor: suspend (String) -> Long?,
    relay: KinRelayClient,
    commit: suspend (List<ReconcileTurn>, ChatSyncState?, Set<Long>) -> Int,
): Int {
    var session = active
    var since = session?.let { cursor(it) } ?: 0L
    var count = 0
    while (true) {
        val initial = since <= 0
        val query = if (initial) mapOf("latest" to "1", "limit" to "40")
            else mapOf("sinceSeq" to since.toString(), "limit" to "200")
        val raw = relay.getJson("app/chat/history", query)
        val page = Json.parseToJsonElement(raw)
        val meta = page as? JsonObject
        val turns = parseTurns(page)
        val current = meta?.field("sessionId") ?: turns.firstOrNull()?.sessionId ?: session
        if (current != session) {
            session = current
            val resumed = current?.let { cursor(it) } ?: 0L
            if (resumed != since) {
                since = resumed
                continue
            }
        }
        val next = meta?.field("newestSeq")?.toLongOrNull() ?: turns.mapNotNull { it.sessionSeq }.maxOrNull() ?: since
        val more = !initial && meta?.field("hasMore") == "true"
        if (more && next <= since) throw IOException("聊天记录没有翻到下一页")
        count += commit(turns, current?.let { ChatSyncState(it, maxOf(next, since)) }, page.retractions())
        if (!more) return count
        since = next
    }
}

private fun JsonElement.retractions(): Set<Long> =
    ((this as? JsonObject)?.get("retractedSeqs") as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.toLongOrNull() }.toSet()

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
        val retracted = item.field("withdrawn") == "true" || item.field("retracted") == "true" ||
            item.field("erased") == "true" || item.field("status") in setOf("withdrawn", "erased")
        val history = if (retracted) ToolHistory() else toolHistory(item)
        ReconcileTurn(
            seq, id,
            item.field("role") ?: return@mapNotNull null,
            item.field("text") ?: (item["blocks"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.field("text") }?.joinToString("\n")
                ?: "".takeIf { item["attachments"] is JsonArray } ?: return@mapNotNull null,
            at?.toLongOrNull() ?: at?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
            item.field("messageId")?.takeIf { it.isNotBlank() }, item.field("sessionId") ?: session,
            tools = history.tools.map { it.name }, toolSteps = history.tools, toolSummary = history.toolSummary,
            retracted = retracted, hasToolSnapshot = item["tools"] is JsonArray,
            kind = if (!retracted && (item.field("interrupted") == "true" || item.field("status") == "interrupted"))
                "unavailable" else item.field("kind"),
            blocksJson = (item["blocks"] as? JsonArray)?.toString(),
            attachmentsJson = (item["attachments"] as? JsonArray)?.toString(),
        )
    }
}
