package dev.kinbridge.network

import dev.kinbridge.data.local.ChatMessageEntity
import dev.kinbridge.data.local.OutboxItemEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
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
        val writes = mutableListOf<Pair<String, Boolean>>()

        override suspend fun claim(item: OutboxItemEntity, now: Long): Boolean {
            val row = get(item.clientRequestId) ?: return false
            if (row !in pending(now)) return false
            save(row.copy(status = "SENDING"))
            return true
        }
        override suspend fun cancelHeld(id: String, now: Long): Boolean {
            val row = get(id) ?: return false
            if (row.status != "QUEUED" || (row.undoUntilMs ?: 0) <= now) return false
            queue.remove(id)
            return true
        }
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

        fun message(localId: String) = messages[localId]
        override suspend fun matching(role: String, seq: Long?, requestId: String?) = messages.values.filter {
            it.role == role && (seq != null && it.sessionSeq == seq || requestId != null && it.clientRequestId == requestId)
        }
        override suspend fun upsert(message: ChatMessageEntity) { messages[message.localId] = message }
        override suspend fun delete(message: ChatMessageEntity) { messages.remove(message.localId) }
        override suspend fun deleteChatOutbox(requestId: String) {
            if (queue[requestId]?.kind == "CHAT_SEND") queue.remove(requestId)
        }
        override suspend fun confirm(turn: ReconcileTurn, partial: Boolean) {
            writes += turn.text to partial
            reconcileChatTurns(this, listOf(turn), protectDrafts = false, partial = partial)
        }
    }

    private val store = MemoryStore()
    private val draft = """{"text":"示例草稿"}"""

    @Test fun hostToolFramesConvergeWithHistoryAndAnEmptySnapshotClearsDetails() = runTest {
        val step = """{"name":"grep","id":"a","status":"done","arguments":"{\"pattern\":\"demo\"}","detail":"match","durationMs":37,"count":1,"summary":"找到了 1 处匹配"}"""
        flowOf("""{"type":"tool","seq":1,"name":"grep","id":"a","status":"running"}""",
            """{"type":"tool","seq":2,${step.drop(1)}""",
            """{"type":"error","seq":1}""",
            """{"type":"tool","seq":3,"name":"grep","id":"a","status":"running"}""",
            """{"type":"delta","seq":4,"text":"示例"}""",
            """{"type":"done","seq":5,"toolSummary":"找到了 1 处匹配"}""")
            .receiveChatReply("r", store, MutableStateFlow(null))
        fun saved() = decodeTools(store.messages.values.single().tools)
        val live = saved()
        assertEquals("done", live.tools.single().status)
        assertEquals(37L, live.tools.single().durationMs)
        assertEquals("demo", live.tools.single().arguments!!["pattern"]!!.jsonPrimitive.content)
        fun page(fields: String) = parseTurns(Json.parseToJsonElement("""[{"sessionSeq":8,"clientRequestId":"r","role":"assistant","text":"示例",$fields}]"""))
        reconcileChatTurns(store, page(""""tools":[$step],"toolSummary":"找到了 1 处匹配""""), false)
        assertEquals(live, saved())
        reconcileChatTurns(store, page(""""tools":[]"""), false)
        assertNull(store.messages.values.single().tools)
    }

    @Test fun aToolCanFinishAfterResumeAndDisappearsOnWithdrawal() = runTest {
        val writing = MutableStateFlow<Writing?>(null)
        try {
            flowOf("""{"type":"tool","seq":1,"id":"a","name":"web_search","status":"running","arguments":{"query":"云"}}""")
                .receiveChatReply("r", store, writing)
            throw AssertionError("missing terminal frame")
        } catch (_: IOException) {
            assertEquals("STREAMING_PARTIAL", store.messages.values.single().status)
        }
        val partial = store.messages.values.single()
        flowOf("""{"type":"tool","seq":2,"id":"a","status":"done","detail":"完成"}""",
            """{"type":"done","seq":3,"text":"示例","toolSummary":"已查资料"}""")
            .receiveChatReply("r", store, writing, partial)
        val history = decodeTools(store.messages.values.single().tools)
        assertEquals("已查资料", history.toolSummary)
        assertEquals("done", history.tools.single().status)
        assertEquals("web_search", history.tools.single().name)
        assertTrue(history.tools.single().arguments!!.containsKey("query"))
        store.confirm(ReconcileTurn(12, "r", "assistant", "（内容已撤回）"))
        assertNull(store.messages.values.single().tools)
    }

    @Test fun withdrawnMessageDoesNotKeepTheOriginalBlocksOrFiles() = runTest {
        val turn = ReconcileTurn(12, "r", "assistant", "旧内容", kind = "assistant",
            blocksJson = """[{"type":"text","text":"旧内容","blockIndex":1}]""", attachmentsJson = """[{"name":"旧文件"}]""")
        store.confirm(turn)
        store.confirm(turn.copy(text = "（内容已撤回）", blocksJson = null, attachmentsJson = null))
        val saved = store.messages.values.single()
        assertNull(saved.blocksJson)
        assertNull(saved.attachmentsJson)
    }

    @Test fun interruptedReplyIsStoredOnceAndOnlyDoneCompletesTheOutbox() = runTest {
        val streaming = MutableStateFlow<Writing?>(null)
        val ack = """{"type":"ack","seq":0,"text":""}"""
        val delta = """{"type":"delta","seq":1,"text":"半句@kin-ref:ab"}"""
        val attempts = listOf(
            flowOf(ack, delta),
            flowOf(ack),
            flowOf(ack, """{"type":"delta","seq":1,"text":"完整回复"}""", """{"type":"done","seq":2}"""),
        ).iterator()
        val processor = OutboxProcessor(store) { item ->
            attempts.next().receiveChatReply(item.clientRequestId, store, streaming)
        }
        val id = processor.enqueueAndSend("CHAT_SEND", "app/chat/send", draft)
        assertEquals("QUEUED", store.get(id)?.status)
        assertEquals(listOf("半句" to true), store.writes)
        assertEquals("STREAMING_PARTIAL", store.messages.values.single().status)
        assertNull(streaming.value)
        processor.retryItem(id)
        assertNull(store.get(id))
        assertEquals(listOf("半句" to true, "完整回复" to false), store.writes)
        assertEquals("CONFIRMED", store.messages.values.single().status)
        assertEquals("完整回复", store.messages.values.single().text)
    }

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
        assertEquals("QUEUED", failed.status)
        assertEquals("连接失败，请稍后重试", failed.lastError)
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
        assertEquals("家里电脑无响应，请稍后重试", store.get(id)?.lastError)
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
        processor.retryItem(id)
        assertEquals(1, attempts)
        assertEquals("CONFLICT", store.get(id)?.status)
        assertEquals("内容刚有更新，请刷新后重试", item.lastError)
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
        store.queue.replaceAll { _, row -> row.copy(nextRetryAtMs = 0) }
        processor.flushPending()
        assertEquals(listOf("id-10", "id-20", "id-10", "id-20"), order)
        assertTrue(store.queue.isEmpty())
    }

    @Test fun epochRevisionsSurviveBothWireFormats() {
        val rev = 4_000_000_000_001L
        assertEquals(rev, Json.decodeFromString<AppStatusDto>("""{"snapshot_rev":$rev}""").snapshotRev)
        assertEquals(rev, Json.parseToJsonElement("""{"rev":$rev}""").jsonObject.hotScreenRev())
    }

    @Test fun rpcHistoryConfirmsTheOptimisticBubbleInPlace() = runTest {
        val id = "00000000-0000-4000-8000-000000000001"
        store.messages["user:$id"] = ChatMessageEntity("user:$id", null, id, "user", "test", "PENDING", 1, 1)
        val turns = parseTurns(Json.parseToJsonElement("""[
            {"role":"user","text":"test","sessionSeq":42,"clientRequestId":" ","sendKey":"r$id"},
            {"role":"assistant","text":"ok","sendKey":"e43"},
            {"role":"user","text":"other","client_request_id":"explicit-id","sendKey":"rignored"}
        ]"""))
        assertEquals(listOf(id, "e43", "explicit-id"), turns.map { it.clientRequestId })
        reconcileChatTurns(store, turns.take(1), protectDrafts = true)
        reconcileChatTurns(store, turns.take(1), protectDrafts = false)
        val bubble = store.messages.values.single()
        assertEquals("user:$id", bubble.localId)
        assertEquals(42L, bubble.sessionSeq)
        assertEquals("CONFIRMED", bubble.status)
    }

    @Test
    fun relayStatusAndAlertNamesMatchWirePayloads() {
        val json = Json { ignoreUnknownKeys = true }
        val status = json.decodeFromString<AppStatusDto>(
            """{"vps_ok":true,"mac_online":true,"mac_last_seen_sec":2.5,"snapshot_rev":11,"latest_alert_id":"a"}""",
        )
        assertEquals(AppStatusDto(true, true, 2.5, 11, "a"), status)
        val offline = json.decodeFromString<AppStatusDto>(
            """{"vps_ok":false,"mac_online":false,"mac_last_seen_sec":4.5,"snapshot_rev":12,"latest_alert_id":"b"}""")
        assertFalse(offline.vpsOk)
        assertFalse(offline.macOnline)
        assertEquals(4.5, offline.macLastSeenSec)
        assertEquals(12L, offline.snapshotRev)
        assertEquals("b", offline.latestAlertId)
        val alerts = json.decodeFromString<AlertsResponseDto>(
            """{"alerts":[{"alert_id":"a","kind":"approval","title_hint":"示例","target_id":"task-1",
                "tainted":true,"created_at":"2026-01-01T00:00:00Z","received_at":1.5}],"latest_alert_id":"a"}""",
        )
        assertEquals(status.latestAlertId, alerts.alerts.single().alertId)
        assertEquals("a", alerts.latestAlertId)
        val alert = alerts.alerts.single()
        assertEquals("approval", alert.kind)
        assertEquals("示例", alert.titleHint)
        assertEquals("2026-01-01T00:00:00Z", alert.createdAt)
        assertEquals(1.5, alert.receivedAt)
        assertTrue(alerts.alerts.single().tainted)
        assertEquals("task-1", alerts.alerts.single().targetId)
    }

    @Test
    fun partialAndPendingReconcileInPlaceByIdOrSequenceWithoutMixingRoles() = runTest {
        val queued = OutboxItemEntity("send-1", "CHAT_SEND", "app/chat/send", draft, null, null, 0, null, "QUEUED", 1, 0)
        store.save(queued)
        store.save(queued.copy(clientRequestId = "send-2", status = "FAILED"))
        store.messages["a"] = ChatMessageEntity("a", null, "send-1", "assistant", "示", "STREAMING_PARTIAL", 1, 2)
        store.messages["b"] = ChatMessageEntity("b", 10, null, "user", "提问", "PENDING", 1, 1)
        store.messages["duplicate"] = store.messages.getValue("a").copy(localId = "duplicate", sessionSeq = 11,
            clientRequestId = null, status = "CONFIRMED")
        store.messages["c"] = ChatMessageEntity("c", null, "send-2", "user", "草稿", "FAILED", 1, 1)
        val turns = listOf(
            ReconcileTurn(10, "send-1", "user", "提问"),
            ReconcileTurn(11, "send-1", "assistant", "示例回答"),
        )
        val failedTurn = ReconcileTurn(12, "send-2", "user", "补发")
        assertEquals(1, reconcileChatTurns(store, turns + failedTurn, protectDrafts = true))
        assertEquals(setOf("a", "b", "c"), store.messages.keys)
        assertEquals("PENDING", store.message("b")?.status)
        assertEquals("FAILED", store.message("c")?.status)
        assertEquals("草稿", store.message("c")?.text)
        assertEquals("示例回答", store.message("a")?.text)
        assertEquals("CONFIRMED", store.message("a")?.status)
        assertEquals(setOf("send-1", "send-2"), store.queue.keys)
        assertEquals(2, reconcileChatTurns(store, turns, protectDrafts = false))
        assertNull(store.get("send-1"))
        assertEquals(2, store.messages.values.count { it.clientRequestId == "send-1" })
        assertEquals("assistant", store.message("a")?.role)
        assertEquals("user", store.message("b")?.role)
        assertEquals(10L, store.message("b")?.sessionSeq)
        assertEquals("提问", store.message("b")?.text)
        assertEquals(0, reconcileChatTurns(store, listOf(turns.last().copy(text = "迟到片段")), false, partial = true))
        assertEquals(1, reconcileChatTurns(store, listOf(failedTurn), protectDrafts = false))
        assertEquals("补发", store.message("c")?.text)
        assertEquals(setOf("send-2"), store.queue.keys)
        reconcileChatTurns(store, listOf(ReconcileTurn(13, "send-2", "assistant", "好的")), false)
        assertTrue(store.queue.isEmpty())
        assertEquals(4, store.messages.size)
        assertEquals("示例回答", store.message("a")?.text)
        assertEquals(11L, store.message("a")?.sessionSeq)
        assertEquals("send-1", store.message("b")?.clientRequestId)
        assertTrue(store.messages.values.all { it.status == "CONFIRMED" })
    }

    @Test
    fun shutterNeverEntersTheQueueOrHistory() = runTest {
        var transportCalls = 0
        val processor = OutboxProcessor(store) { transportCalls++; null }
        suspend fun reject(endpoint: String, body: String) {
            val result = runCatching { processor.enqueueAndSend("CHAT_SEND", endpoint, body) }
            assertEquals(IllegalArgumentException::class.java, result.exceptionOrNull()?.javaClass)
            assertEquals(0, transportCalls)
            assertTrue(store.saved.isEmpty())
            assertTrue(store.queue.isEmpty())
        }
        reject("chat/ephemeral", draft)
        for (flag in listOf(""""ephemeral":true""", """"shutter":true""", """"mode":"ephemeral"""", """"mode":"shutter"""")) {
            reject("app/chat/send", """{"text":"a",$flag}""")
            val row = """"sessionSeq":1,"role":"user","text":"a""""
            assertTrue(parseTurns(Json.parseToJsonElement("""{$flag,"turns":[{$row}]}""")).isEmpty())
            assertTrue(parseTurns(Json.parseToJsonElement("""{"turns":[{$row,$flag}]}""")).isEmpty())
        }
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
        var lookups = 0
        val resolver = SensitiveRefResolver {
            if (++lookups > 1) return@SensitiveRefResolver mapOf(ref to "新值")
            started.complete(Unit)
            release.await()
            mapOf(ref to "示例")
        }
        val pending = async { resolver.resolveAll(listOf(ref)) }
        started.await()
        resolver.clear()
        release.complete(Unit)
        assertTrue(pending.await().isEmpty())
        assertEquals("新值", resolver.resolveAll(listOf(ref))[ref])
        assertEquals(2, lookups)
    }

    @Test fun httpFailuresRespectTheRetryBudget() = runTest {
        for ((code, expected) in listOf(400 to 1, 401 to 1, 403 to 1, 408 to 2, 429 to 1, 500 to 2, 503 to 1, 504 to 1)) {
            var attempts = 0
            val processor = OutboxProcessor(store) {
                attempts++
                if (code == 403) throw RelayException.Forbidden("denied")
                throw RelayException.HttpError(code, "failed")
            }
            val id = processor.enqueueAndSend("CHAT_SEND", "app/chat/send", draft)
            assertEquals(expected, attempts)
            assertEquals(expected, store.get(id)?.attemptCount)
            assertEquals(if (code in setOf(429, 503, 504)) "QUEUED" else "FAILED", store.get(id)?.status)
        }
    }
    @Test fun whatWasDoneBeforeTheAppWentAwayIsSentAndNeverAskedAbout() = runTest {
        var trouble: IOException? = IOException()
        val sent = mutableListOf<String>()
        val processor = OutboxProcessor(store) { item -> sent += item.endpoint; trouble?.let { throw it }; null }
        fun due(id: String) { store.queue[id] = store.queue.getValue(id).copy(nextRetryAtMs = 0, undoUntilMs = 0) }
        processor.keep("one", "calendar", """{"removeDaily":"d"}""", Long.MAX_VALUE)
        processor.flushPending()
        assertEquals("whoever kept it sends it first", emptyList<String>(), sent)
        due("one")
        assertFalse(processor.flushKept())
        assertEquals("tried once and kept", listOf("QUEUED" to 1), store.queue.values.map { it.status to it.attemptCount })
        trouble = null
        due("one")
        assertTrue(processor.flushKept())
        assertEquals(listOf("calendar", "calendar"), sent)
        assertFalse("it has left from here", processor.take("one"))

        processor.keep("two", "calendar", "{}", Long.MAX_VALUE)
        assertTrue(processor.take("two"))
        assertTrue(store.queue.isEmpty())
        for (no in listOf(RelayException.Conflict("{}"), RelayException.Forbidden("no"), RelayException.HttpError(404, "{}"))) {
            trouble = no
            processor.keep("three", "calendar", "{}", Long.MAX_VALUE)
            due("three")
            processor.flushPending()
            assertEquals(if (no is RelayException.Conflict) "CONFLICT" else "FAILED", store.get("three")?.status)
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { kotlinx.coroutines.runBlocking { processor.keep("four", "chat/ephemeral", """{"ephemeral":true}""", 0) } }
    }

    @Test fun backgroundSendsOnlyDueRows() = runTest {
        val sent = mutableListOf<String>()
        val processor = OutboxProcessor(store) { item -> sent += item.kind; null }
        store.save(OutboxItemEntity("draft", "CHAT_SEND", "app/chat/send", draft, null, null, 0, null, "QUEUED", 1, Long.MAX_VALUE))
        processor.keep("one", "calendar", "{}", Long.MAX_VALUE)
        store.queue["one"] = store.queue.getValue("one").copy(nextRetryAtMs = 0, undoUntilMs = 0)
        assertFalse(processor.flushKept())
        assertEquals(listOf("HELD"), sent)
        assertEquals(setOf("draft"), store.queue.keys)
    }

    @Test fun herAnswerStandsOnceAndKeepsItsAddress() = runTest {
        val id = "00000000-0000-4000-8000-000000000001"
        store.messages["user:$id"] = ChatMessageEntity("user:$id", null, id, "user", "在吗", "PENDING", 1, 1)
        // The way the stream leaves it: under the name of the question, without a place.
        reconcileChatTurns(store, listOf(ReconcileTurn(null, id, "assistant", "在", tools = listOf("kin_recall", "web_search"))), protectDrafts = false)
        val turns = parseTurns(Json.parseToJsonElement("""{"sessionId":"app","turns":[
            {"role":"user","text":"在吗","sessionSeq":42,"messageId":"m42","sendKey":"r$id"},
            {"role":"assistant","text":"在。","sessionSeq":43,"messageId":"m43","sendKey":"e43"}]}"""))
        repeat(2) { reconcileChatTurns(store, turns, protectDrafts = false) }
        assertEquals(listOf("user" to "m42", "assistant" to "m43"), store.messages.values.map { it.role to it.messageId })
        val answer = store.messages.values.last()
        assertEquals(listOf("在。", "app", "kin_recall\nweb_search", 43L), listOf(answer.text, answer.sessionId, answer.tools, answer.sessionSeq))
    }


    @Test fun concurrentWakeAndForegroundClaimOnlyOneRow() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val processor = OutboxProcessor(store) {
            calls++
            entered.complete(Unit)
            release.await()
            null
        }
        processor.keep("once", "calendar", "{}", 0)
        val front = async { processor.deliver("once", null) }
        entered.await()
        val worker = async { OutboxProcessor(store) { calls++; null }.flushKept() }
        kotlinx.coroutines.yield()
        assertFalse(worker.isCompleted)
        assertFalse(processor.take("once"))
        release.complete(Unit)
        front.await()
        assertTrue(worker.await())
        assertEquals(1, calls)
    }

    @Test fun relaunchReconcilesAnInterruptedSendBeforePostingAgain() = runTest {
        val entered = CompletableDeferred<String>()
        val original = OutboxProcessor(store) { item ->
            entered.complete(item.clientRequestId)
            kotlinx.coroutines.awaitCancellation()
        }
        val send = async { original.enqueueAndSend("CHAT_SEND", "app/chat/send", draft) }
        val id = entered.await()
        send.cancelAndJoin()
        assertEquals("SENDING", store.get(id)?.status)
        val posts = mutableListOf<String>()
        val relay = relayFixture { req -> posts += req.method; 200 to """{"type":"done"}""" }
        val resumed = RelayOutboxTransport(relay, store) {
            reconcileChatTurns(store, listOf(
                ReconcileTurn(1, id, "user", "示例草稿", sessionId = "a"),
                ReconcileTurn(2, "e2", "assistant", "已收到", sessionId = "a"),
            ), protectDrafts = false)
        }
        repeat(2) { OutboxProcessor(store, resumed).flushPending() }
        assertEquals(listOf("示例草稿", "已收到"), store.messages.values.map { it.text })
        assertTrue(posts.isEmpty())
        assertNull(store.get(id))
    }

    @Test fun heldCommandSurvivesRelaunchWithTheSameRequestId() = runTest {
        val first = OutboxProcessor(store) { error("not due") }
        first.keep("same-id", "calendar", """{"removeDaily":"d"}""", Long.MAX_VALUE)
        first.flushPending()
        first.retryItem("same-id")
        val row = requireNotNull(store.get("same-id"))
        assertEquals(Long.MAX_VALUE, row.undoUntilMs)
        store.save(row.copy(nextRetryAtMs = 0, undoUntilMs = 0, status = "SENDING"))
        val headers = mutableListOf<String?>()
        val relay = relayFixture { req -> headers += req.header("X-Client-Request-Id"); 200 to """{"ok":true}""" }
        repeat(2) { assertTrue(OutboxProcessor(store, RelayOutboxTransport(relay, store)).flushKept()) }
        assertEquals(listOf("same-id"), headers)
        assertTrue(store.queue.isEmpty())
    }

    @Test fun historyRefetchesWithEachSessionsCursorAndCommitsEveryPage() = runTest {
        val cursors = mutableMapOf("a" to 99L, "b" to 3L)
        val requests = mutableListOf<String>()
        val relay = relayFixture { req ->
            requests += req.url.encodedPath + "?" + req.url.queryParameter("sinceSeq")
            val seq = when (requests.size) { 1 -> 100; 2 -> 4; 3 -> 5; else -> throw IOException("extra page") }
            200 to """{"sessionId":"b","hasMore":${seq == 4},"newestSeq":$seq,
                "turns":[{"sessionSeq":$seq,"role":"user","text":"第$seq 条"}]}"""
        }
        val written = syncHistory("a", cursors::get, relay) { turns, state, _ ->
            requireNotNull(state)
            cursors[state.sessionId] = state.newestSeq
            reconcileChatTurns(store, turns, protectDrafts = false)
        }
        assertEquals(listOf(99, 3, 4).map { "/api/v1/app/kin/app/chat/history?$it" }, requests)
        assertEquals(2, written)
        assertEquals(listOf("b" to 4L, "b" to 5L), store.messages.values.map { it.sessionId to it.sessionSeq })
        assertEquals(mapOf("a" to 99L, "b" to 5L), cursors)
    }

    @Test fun initialPageUsesTailAndCarriesRetractionsEvenWithOlderHistory() = runTest {
        var requests = 0
        val relay = relayFixture { req ->
            assertEquals(1, ++requests)
            assertEquals("1", req.url.queryParameter("latest"))
            assertEquals("40", req.url.queryParameter("limit"))
            assertNull(req.url.queryParameter("sinceSeq"))
            200 to """{"sessionId":"a","newestSeq":500,"hasMore":true,"retractedSeqs":[420,"430"]}"""
        }
        assertEquals(1, syncHistory(null, { null }, relay) { _, state, removed ->
            assertEquals(500L, state?.newestSeq)
            assertEquals(setOf(420L, 430L), removed)
            1
        })
    }

    @Test fun abortKeepsTheOriginalSendId() {
        val item = OutboxItemEntity("abort-1", "COMMAND", "app/chat/abort", """{"clientRequestId":"send-1"}""",
            null, null, 0, null, "QUEUED", 1, 0)
        assertEquals("send-1", item.requestBody()["clientRequestId"]?.jsonPrimitive?.content)
    }

    @Test fun stalledHistoryDoesNotCommitOrLoop() = runTest {
        var reads = 0
        val relay = relayFixture {
            if (++reads > 1) throw IOException("loop")
            200 to """{"sessionId":"a","hasMore":true,"newestSeq":7,"turns":[]}"""
        }
        val result = runCatching { syncHistory("a", { 7L }, relay) { _, _, _ -> error("stalled page committed") } }
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals(1, reads)
    }

    @Test fun separateSessionsAndAssistantMessagesKeepTheirOwnRows() = runTest {
        for (session in listOf("a", "b")) {
            val turns = listOf(
                ReconcileTurn(1, "same", "user", "问", messageId = "u", sessionId = session),
                ReconcileTurn(2, "same", "assistant", "一", messageId = "m1", sessionId = session),
                ReconcileTurn(3, "same", "assistant", "二", messageId = "m2", sessionId = session),
            )
            repeat(2) { reconcileChatTurns(store, turns, protectDrafts = false) }
        }
        assertEquals(6, store.messages.size)
        assertEquals(setOf("a", "b"), store.messages.values.map { it.sessionId }.toSet())
    }

    @Test fun resumeSendsFrameCursorAndRetriesOldHostWithoutIt() = runTest {
        store.upsert(ChatMessageEntity("a", null, "request", "assistant", "前", "STREAMING_PARTIAL", 1, 1, lastFrameSeq = 7))
        val bodies = mutableListOf<String>()
        val relay = relayFixture { req ->
            bodies += okio.Buffer().apply { requireNotNull(req.body).writeTo(this) }.readUtf8()
            if (bodies.size == 1) 400 to "unknown afterSeq" else 200 to """{"type":"done","text":"完整"}"""
        }
        RelayOutboxTransport(relay, store).send(OutboxItemEntity("request", "CHAT_SEND", "app/chat/send",
            """{"text":"你好"}""", null, null, 0, null, "QUEUED", 1, 0))
        val sent = bodies.map { Json.parseToJsonElement(it).jsonObject }
        assertEquals(Json.parseToJsonElement("7"), sent.first()["afterSeq"])
        assertEquals(sent.first() - "afterSeq", sent[1])
        assertEquals("request", sent[1]["clientRequestId"]?.jsonPrimitive?.content)
    }

    @Test fun resumeIgnoresReplayedFramesAndRetainsEarlierText() = runTest {
        val saved = ChatMessageEntity("a", null, "request", "assistant", "前", "STREAMING_PARTIAL", 1, 1, lastFrameSeq = 1)
        store.upsert(saved)
        flowOf("""{"type":"delta","seq":1,"text":"前"}""", """{"type":"delta","seq":2,"text":"后"}""",
            """{"type":"done","seq":3,"text":""}""").receiveChatReply("request", store, MutableStateFlow(null), saved)
        assertEquals("前后", store.messages.values.single().text)
        assertEquals(3L, store.messages.values.single().lastFrameSeq)
    }

    @Test fun hotTailAndStreamConvergeWhenHistoryArrives() = runTest {
        val user = ReconcileTurn(42, "request", "user", "在吗", sessionId = "app")
        val reply = ReconcileTurn(43, "e43", "assistant", "在", messageId = "m43", sessionId = "app", kind = "assistant")
        reconcileChatTurns(store, listOf(reply), protectDrafts = true)
        store.confirm(ReconcileTurn(null, "request", "assistant", "在", tools = listOf("search")))
        reconcileChatTurns(store, listOf(user, reply), protectDrafts = false)
        val answer = store.messages.values.single { it.role == "assistant" }
        assertEquals("m43", answer.messageId)
        assertEquals("search", answer.tools)
    }

    @Test fun withdrawnHostReplyAlsoRemovesItsUnnumberedStreamCopy() = runTest {
        store.confirm(ReconcileTurn(null, "request", "assistant", "旧内容", attachmentsJson = "[1]"), partial = true)
        val turns = parseTurns(Json.parseToJsonElement("""{"sessionId":"app","turns":[
            {"sessionSeq":42,"sendKey":"rrequest","kind":"user","role":"user","text":"在吗"},
            {"sessionSeq":43,"sendKey":"e43","kind":"assistant","role":"assistant","withdrawn":true,
             "hidden":true,"text":"（内容已撤回）","attachments":[],"blocks":[]}
        ]}"""))
        reconcileChatTurns(store, turns, protectDrafts = true)
        assertEquals(listOf("在吗"), store.messages.values.map { it.text })
    }

    @Test fun invalidAttachmentDoesNotReplayTheSendWithoutItsCursor() = runTest {
        store.upsert(ChatMessageEntity("a", null, "request", "assistant", "前", "STREAMING_PARTIAL", 1, 1, lastFrameSeq = 7))
        var calls = 0
        val relay = relayFixture { calls++; 400 to """{"code":"bad_request","error":"请检查消息和附件","retryable":false}""" }
        val failure = runCatching { RelayOutboxTransport(relay, store).send(OutboxItemEntity("request", "CHAT_SEND",
            "app/chat/send", draft, null, null, 0, null, "QUEUED", 1, 0)) }.exceptionOrNull()
        assertTrue(failure is RelayException.HttpError)
        assertEquals(1, calls)
    }

    @Test fun proactiveMessagesCannotConsumeThePendingAnswer() = runTest {
        store.confirm(ReconcileTurn(null, "request", "assistant", "半句"), partial = true)
        reconcileChatTurns(store, listOf(
            ReconcileTurn(42, "request", "user", "在吗", sessionId = "app"),
            ReconcileTurn(43, "e43", "assistant", "提醒", sessionId = "app", kind = "kin-said")
        ), protectDrafts = false)
        assertEquals("半句", store.messages.values.single { it.status == "STREAMING_PARTIAL" }.text)
    }

    @Test fun abortedTurnsAreNotAutomaticallySentAgain() = runTest {
        var calls = 0
        val processor = OutboxProcessor(store) { item ->
            calls++
            flowOf("""{"type":"error","code":"turn_interrupted","text":"本轮对话已中断"}""")
                .receiveChatReply(item.clientRequestId, store, MutableStateFlow(null))
        }
        val id = processor.enqueueAndSend("CHAT_SEND", "app/chat/send", draft)
        assertEquals(1, calls)
        assertEquals("FAILED", store.get(id)?.status)
    }
}
