package dev.kinbridge.network

import dev.kinbridge.data.local.ChatMessageEntity
import dev.kinbridge.data.local.OutboxItemEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.UUID

class OutboxProcessorTest {
    private class MemoryStore : OutboxStore {
        val queue = linkedMapOf<String, OutboxItemEntity>()
        val messages = mutableMapOf<String, ChatMessageEntity>()
        val saved = mutableListOf<OutboxItemEntity>()
        var confirmedSeq: Long? = null

        override suspend fun get(id: String) = queue[id]
        override suspend fun pending(now: Long) =
            queue.values.filter { it.status in setOf("QUEUED", "SENDING") && it.nextRetryAtMs <= now }

        override suspend fun save(item: OutboxItemEntity) {
            saved += item
            queue[item.clientRequestId] = item
        }

        override suspend fun complete(item: OutboxItemEntity, sessionSeq: Long?) {
            queue.remove(item.clientRequestId)
            confirmedSeq = sessionSeq
        }

        override suspend fun message(localId: String) = messages[localId]
        override suspend fun confirm(message: ChatMessageEntity) {
            messages[message.localId] = message
        }
    }

    private val store = MemoryStore()
    private val draft = """{"text":"示例草稿"}"""

    @Test
    fun durableBeforeDispatchAndManualRetryUsesTheSameId() = runTest {
        val ids = mutableListOf<String>()
        val processor = OutboxProcessor(store) { item ->
            assertEquals("QUEUED", store.saved.first().status)
            assertEquals(item.clientRequestId, store.saved.first().clientRequestId)
            assertEquals("SENDING", store.get(item.clientRequestId)?.status)
            ids += item.clientRequestId
            if (ids.size <= 2) throw IOException()
            42L
        }
        val id = processor.enqueueAndSend("CHAT_SEND", "app/chat/send", draft)
        assertEquals(id, UUID.fromString(id).toString())
        val failed = checkNotNull(store.get(id))
        assertEquals(2, failed.attemptCount)
        assertEquals("FAILED", failed.status)
        assertEquals("没送到，再试一次", failed.lastError)
        assertEquals(draft, failed.payloadJson)
        processor.flushPending()
        assertEquals(2, ids.size)
        processor.retryItem(id)
        assertEquals(listOf(id, id, id), ids)
        assertEquals(42L, store.confirmedSeq)
        assertNull(store.get(id))
    }

    @Test
    fun macOfflineRetainsDraftAndExistingRequestId() = runTest {
        val processor = OutboxProcessor(store) { throw RelayException.MacOffline(90.0) }
        val id = processor.enqueueAndSend("DIARY_REPLY", "diary/reply", draft, existingRequestId = "draft-1")
        assertEquals("draft-1", id)
        assertEquals("Mac 离线，已保留草稿", store.get(id)?.lastError)
        assertEquals(draft, store.get(id)?.payloadJson)
    }

    @Test
    fun conflictWaitsForUserRebaseWithoutBlindRetry() = runTest {
        var attempts = 0
        val processor = OutboxProcessor(store) {
            attempts++
            throw RelayException.Conflict("{}")
        }
        val id = processor.enqueueAndSend("WORK_TELL", "work/tell", draft, 3, 5)
        processor.flushPending()
        val item = checkNotNull(store.get(id))
        assertEquals(1, attempts)
        assertEquals("CONFLICT", item.status)
        assertEquals("桌面端刚更新了房间状态，请确认后重发", item.lastError)
        assertEquals(draft, item.payloadJson)
        assertEquals(3, item.expectedGeneration)
        assertEquals(5, item.expectedSeatRev)
        val body = item.requestBody()
        assertEquals(id, body.getValue("requestId").jsonPrimitive.content)
        assertFalse("clientRequestId" in body)
        assertEquals("3", body.getValue("expectedGeneration").jsonPrimitive.content)
        assertEquals("5", body.getValue("expectedSeatRev").jsonPrimitive.content)
    }

    @Test
    fun interruptedSendsResumeInOrderAndRespectThePassLimit() = runTest {
        for (time in listOf(20L, 10L)) {
            store.save(
                OutboxItemEntity(
                    "id-$time", "CHAT_SEND", "app/chat/send", draft, null, null,
                    0, null, if (time == 10L) "SENDING" else "QUEUED", time, 0,
                ),
            )
        }
        val order = mutableListOf<String>()
        val processor = OutboxProcessor(store) {
            order += it.requestBody().getValue("clientRequestId").jsonPrimitive.content
            if (it.attemptCount == 0) throw IOException()
            1L
        }
        processor.flushPending(maxAttemptsPerPass = 1)
        assertEquals(listOf("id-10", "id-20"), order)
        assertTrue(store.queue.values.all { it.status == "QUEUED" && it.attemptCount == 1 })
        processor.flushPending()
        assertEquals(listOf("id-10", "id-20", "id-10", "id-20"), order)
        assertTrue(store.queue.isEmpty())
    }

    @Test
    fun relayStatusAndAlertNamesMatchWirePayloads() {
        val json = Json { ignoreUnknownKeys = true }
        val status = json.decodeFromString<AppStatusDto>(
            """{"vps_ok":true,"mac_online":true,"mac_last_seen_sec":2.5,"snapshot_rev":11,"latest_alert_id":"a"}""",
        )
        assertEquals(AppStatusDto(true, true, 2.5, 11, "a"), status)
        val alerts = json.decodeFromString<AlertsResponseDto>(
            """{"alerts":[{"alert_id":"a","kind":"approval","title_hint":"示例","target_id":"task-1",
                "tainted":true,"received_at":1}],"latest_alert_id":"a"}""",
        )
        assertEquals(status.latestAlertId, alerts.alerts.single().alertId)
        assertTrue(alerts.alerts.single().tainted)
        assertEquals("task-1", alerts.alerts.single().targetId)
    }

    @Test
    fun partialAndPendingReconcileInPlaceByIdOrSequenceWithoutMixingRoles() = runTest {
        val processor = OutboxProcessor(store) { null }
        store.messages["a"] = ChatMessageEntity("a", null, "send-1", "assistant", "示", "STREAMING_PARTIAL", 1, 2)
        store.messages["b"] = ChatMessageEntity("b", 10, null, "user", "提问", "PENDING", 1, 1)
        val turns = listOf(
            ReconcileTurn(10, "send-1", "user", "提问"),
            ReconcileTurn(11, "send-1", "assistant", "示例回答"),
        )
        assertTrue(processor.reconcilePartialStream("a", turns))
        assertTrue(processor.reconcilePartialStream("b", turns))
        assertFalse(processor.reconcilePartialStream("a", turns))
        assertEquals(2, store.messages.size)
        assertEquals("示例回答", store.message("a")?.text)
        assertEquals(11L, store.message("a")?.sessionSeq)
        assertEquals("send-1", store.message("b")?.clientRequestId)
        assertTrue(store.messages.values.all { it.status == "CONFIRMED" })
    }

    @Test
    fun shutterNeverEntersTheQueueOrHistory() = runTest {
        val processor = OutboxProcessor(store) { error("不能发送") }
        val result = runCatching { processor.enqueueAndSend("CHAT_SEND", "chat/ephemeral", draft) }
        assertTrue(result.isFailure)
        assertTrue(store.queue.isEmpty())
        val history = Json.parseToJsonElement(
            """{"turns":[{"sessionSeq":1,"role":"user","text":"示例","ephemeral":true},
               {"sessionSeq":2,"role":"assistant","text":"示例回复"}]}""",
        )
        assertEquals(2L, parseTurns(history).single().sessionSeq)
    }

    @Test
    fun everyPossiblePrefixSplitStaysBufferedAndClearForcesANewLookup() = runTest {
        val ref = "@kin-ref:" + "aB12".repeat(8)
        for (split in 1 until ref.length) {
            val buffer = StreamingRefBuffer()
            assertEquals("开头", buffer.append("开头" + ref.take(split)))
            assertEquals(ref + "结尾", buffer.append(ref.drop(split) + "结尾"))
            assertEquals("", buffer.flush())
        }
        val buffer = StreamingRefBuffer()
        assertEquals("", buffer.append("@ki"))
        assertEquals("@ki", buffer.flush())
        var lookups = 0
        val resolver = SensitiveRefResolver { keys ->
            lookups++
            assertEquals(listOf(ref), keys)
            mapOf(ref to "示例内容")
        }
        repeat(2) { assertEquals("示例内容", resolver.resolveAll(listOf(ref, ref))[ref]) }
        assertEquals(1, lookups)
        resolver.clear()
        resolver.resolveAll(listOf(ref))
        assertEquals(2, lookups)
    }

    @Test
    fun lateResponseCannotRefillPurgedSensitiveValues() = runTest {
        val ref = "@kin-ref:" + "1".repeat(32)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val resolver = SensitiveRefResolver {
            started.complete(Unit)
            release.await()
            mapOf(ref to "示例")
        }
        val pending = async { resolver.resolveAll(listOf(ref)) }
        started.await()
        resolver.clear()
        release.complete(Unit)
        assertTrue(pending.await().isEmpty())
    }
}
