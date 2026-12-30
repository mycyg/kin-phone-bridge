package dev.kinbridge.ui.screens.dialogue

import dev.kinbridge.network.*
import dev.kinbridge.ui.*
import dev.kinbridge.ui.actions.NewTask
import dev.kinbridge.ui.actions.StudioRequests
import dev.kinbridge.ui.actions.TalkRequests
import java.io.IOException
import java.time.ZoneOffset
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class BridgeFlowsTest {
    @Test fun redeemOnlySendsTheCode() {
        val req = pairRequest("https://example.org/", "one-use")
        assertNull(req.header("Authorization"))
        assertEquals("/api/v1/app/pair", req.url.encodedPath)
        assertEquals("POST", req.method)
        val buffer = Buffer()
        req.body!!.writeTo(buffer)
        assertEquals("""{"code":"one-use"}""", buffer.readUtf8())
        assertThrows(IllegalArgumentException::class.java) { pairRequest("http://example.org", "one-use") }
    }

    @Test fun acceptedResumesByGetAndReturnsActualResult() = runTest {
        val states = ArrayDeque(listOf("queued", "running", "completed"))
        val accepted = """{"accepted":true,"operationId":"op-3","state":"queued"}"""
        assertNull(acceptedOperation(200, accepted))
        assertThrows(IOException::class.java) { acceptedOperation(202, "{}") }
        assertThrows(IOException::class.java) { acceptedOperation(202, """{"accepted":false,"operationId":"valid"}""") }
        val result = awaitOperation(requireNotNull(acceptedOperation(202, accepted))) { route ->
            assertEquals("operations/op-3", route)
            buildJsonObject {
                put("state", states.removeFirst())
                putJsonObject("result") { put("remainingDirty", 4) }
            }
        }
        assertTrue(states.isEmpty())
        assertTrue(result.parseImpressionRefresh().hasMore)
        assertFalse(result.parseImpressionRefresh().done)
        for (state in listOf("failed", "cancelled")) {
            val failure = runCatching { awaitOperation("op-4") { payload("""{"state":"$state"}""") } }.exceptionOrNull()
            assertEquals(400, (failure as RelayException.HttpError).code)
        }
        val mismatch = runCatching {
            awaitOperation("op-4") { payload("""{"operationId":"other","state":"completed"}""") }
        }
        assertTrue(mismatch.exceptionOrNull() is IOException)
        val partial = awaitOperation("op-5") { payload("""{"state":"partial","result":{"ok":true}}""") }
        assertTrue(partial.parseImpressionRefresh().hasMore)
    }

    @Test fun reconnectResumesOnlyTheMatchingOperation() {
        val pending = mapOf("impressions/refresh|a|p" to "one", "impressions/refresh|b|" to "bulk", "health/check|c|" to "check")
        assertEquals("one", pending.pendingFor("impressions/refresh", "p", null)?.value)
        assertEquals("bulk", pending.pendingFor("impressions/refresh", "", null)?.value)
        assertEquals("check", pending.pendingFor("health/check", "", null)?.value)
        assertNull(pending.pendingFor("health/check", "", "other"))
        assertThrows(IOException::class.java) { acceptedOperation(202, """{"accepted":true,"operationId":"bad/path"}""") }
    }

    @Test fun interruptedPollingResumesWithGetWithoutSubmittingAgain() = runTest {
        val storage = inMemoryPreferences()
        val requests = mutableListOf<okhttp3.Request>()
        fun client() = relayFixture(storage) { req ->
            requests += req
            when (requests.size) {
                1 -> 202 to """{"accepted":true,"operationId":"op-3"}"""
                2 -> 503 to "{}"
                3 -> 200 to """{"state":"running"}"""
                else -> 200 to """{"state":"completed","result":{"count":7}}"""
            }
        }
        val route = "impressions/refresh"
        val body = """{"personId":"p"}"""
        val first = client()
        val interrupted = runCatching { first.postJson(route, body) }.exceptionOrNull()
        assertEquals(503, (interrupted as RelayException.HttpError).code)
        val id = requireNotNull(requests.first().header("X-Client-Request-Id"))
        val sent = Buffer().also { requests.first().body!!.writeTo(it) }.readUtf8()
        assertEquals(id, payload(sent).str("requestId"))
        assertEquals(mapOf("$route|$id|p" to "op-3"), first.pendingOperations())
        val restarted = client()
        assertEquals(payload("""{"count":7}"""), payload(restarted.postJson(route, body)))
        assertTrue(restarted.pendingOperations().isEmpty())
        assertEquals(listOf("POST $route") + List(3) { "GET operations/op-3" },
            requests.map { it.method + " " + it.url.encodedPath.removePrefix("/api/v1/app/kin/") })
    }

    @Test fun activeOperationCannotBePolledTwice() = runTest {
        val key = "health/check|req|"
        val storage = inMemoryPreferences()
        dev.kinbridge.data.AppPrefs(storage).operation(key, "op")
        var calls = 0
        val relay = relayFixture(storage) {
            if (++calls == 1) 200 to """{"state":"running"}"""
            else 200 to """{"state":"completed","result":{"ok":true}}"""
        }
        val active = async(start = CoroutineStart.UNDISPATCHED) { relay.resumeOperation(key, "op") }
        assertTrue(relay.pendingOperations().isEmpty())
        val duplicate = runCatching { relay.postJson("health/check", "{}", "req") }
        assertTrue(duplicate.exceptionOrNull() is IOException)
        assertEquals(payload("""{"ok":true}"""), active.await())
        assertEquals(2, calls)
    }

    @Test fun receiptsTravelWithoutLocalPaths() {
        val file = Receipt("r", "image", "相片.jpg", "s")
        val temp = java.io.File.createTempFile("upload", ".jpg")
        try {
            val source = ByteArray(150000) { it.toByte() }
            temp.writeBytes(source)
            val buffer = Buffer()
            val progress = mutableListOf<Int>()
            UploadBody(temp, "image/jpeg", progress::add).writeTo(buffer)
            assertArrayEquals(source, buffer.readByteArray())
            assertTrue(progress.first() < 100)
            assertEquals(100, progress.last())
        } finally { temp.delete() }
        assertEquals("s", attachmentQuery(file.name, "image/jpeg", file.session)["sessionId"])
        val body = TalkRequests.say("", null, listOf(file)).body!!
        assertEquals("""[{"type":"image","receiptId":"r"}]""", body["attachments"].toString())
        val work = StudioRequests.launch(NewTask("看图", seedReceipts = listOf(file.id)), "request").body!!
        assertEquals("""["r"]""", work["seedReceipts"].toString())
        assertFalse("seedFiles" in work)
        val chat = DialogueState(messages = persistentListOf(ChatTurnUi("a", "user", "", "CONFIRMED",
            attachmentsJson = """[{"type":"file","file":{"name":"报告.pdf"}}]""")))
        assertTrue((rowsOf(chat, true, ZoneOffset.UTC).single() as TalkRow.Mine).words.contains("报告.pdf"))
    }

    @Test fun reviewUsesActualBlockOrKinSaid() {
        val turn = ChatTurnUi("a", "assistant", "好", "CONFIRMED", 42, message = Ref("m"), session = Ref("s"),
            kind = "assistant", blocksJson = """[{"type":"tool"},{"type":"text","text":"好"}]""")
        val choice = turn.selections("s").single()
        assertEquals(1, choice.int("blockIndex"))
        val projected = turn.copy(blocksJson = """[{"blockIndex":7,"type":"text","text":"好"}]""")
        assertEquals(7, projected.selections("s").single().int("blockIndex"))
        val hidden = turn.copy(blocksJson = """[{"blockIndex":3,"type":"text","text":"不可见","public":false}]""")
        assertTrue(hidden.selections("s").isEmpty())
        assertTrue(turn.copy(kind = "kin-said", text = "（内容已撤回）").selections("s").isEmpty())
        assertEquals(42, choice.int("seq"))
        assertEquals("m", choice.str("messageId"))
        assertTrue(turn.selections("other").isEmpty())
        assertTrue(turn.copy(status = "STREAMING_PARTIAL").selections("s").isEmpty())
        assertTrue(turn.copy(kind = "withdrawn").selections("s").isEmpty())
        assertFalse("blockIndex" in turn.copy(kind = "kin-said").selections("s").single())
        assertEquals(choice, TalkRequests.opinion("start", choice, "req", "expert").body!!["selection"])
    }

    @Test fun whisperMoodIsExplicit() {
        for (on in listOf(false, true)) assertEquals(JsonPrimitive(on), TalkRequests.whisper("聊聊", emptyList(), on).body!!["includeMood"])
    }

    @Test fun activeBubbleKeepsItsKeyAndDoesNotReplaceHistory() {
        val saved = TalkRow.Hers("old", null, "昨天")
        val live = TalkRow.Hers("new", null, "", isLive = true)
        val reply = Writing("one", "今天", emptyList())
        assertSame(saved, saved.withReply(reply))
        assertEquals("今天", live.withReply(reply).words)
        assertEquals(live.key, live.withReply(reply).key)
        assertEquals("", live.words)
    }

    @Test fun retryStreamsUnderTheOriginalQuestionEvenWhenOfflineStatusLags() {
        val first = ChatTurnUi("q1", "user", "早", "PENDING", requestId = "old")
        val second = first.copy(id = "q2", requestId = "new")
        val live = listOf(first, second).withLiveReply("old")
        val rows = rowsOf(DialogueState(messages = persistentListOf(*live.toTypedArray()), sending = true), false, ZoneOffset.UTC)
        assertEquals(listOf("q1", "q1/0", "q2"), rows.map { it.key })
        val bubble = rows[1] as TalkRow.Hers
        assertSame(bubble, bubble.withReply(Writing("new", "另一条", emptyList())))
        assertEquals("早啊", bubble.withReply(Writing("old", "早啊", emptyList())).words)
        val done = listOf(first, ChatTurnUi("a", "assistant", "早啊", "CONFIRMED", requestId = "old"))
        assertSame(done, done.withLiveReply("old"))
    }

    @Test fun completedSentencesExcludeCodeAndPrivateThoughts() {
        val q = Sentences()
        assertEquals(listOf("早。"), q.take("早。<think>内部。</think>还"))
        assertEquals(listOf("还有雨！"), q.take("早。<think>内部。</think>还有雨！`代码。`"))
        assertEquals(emptyList<String>(), q.take("早。还有雨！", true))
    }
}
