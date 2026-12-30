package dev.kinbridge.ui.screens.dialogue

import dev.kinbridge.network.*
import dev.kinbridge.ui.*
import dev.kinbridge.ui.actions.NewTask
import dev.kinbridge.ui.actions.StudioRequests
import dev.kinbridge.ui.actions.TalkRequests
import java.time.ZoneOffset
import kotlinx.collections.immutable.persistentListOf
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
        assertTrue(runCatching { pairRequest("http://example.org", "one-use") }.isFailure)
    }

    @Test fun acceptedResumesByGetAndReturnsActualResult() = runTest {
        val states = ArrayDeque(listOf("queued", "running", "completed"))
        val accepted = """{"accepted":true,"operationId":"op-3","state":"queued"}"""
        assertNull(acceptedOperation(200, accepted))
        assertTrue(runCatching { acceptedOperation(202, "{}") }.isFailure)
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
        assertTrue(runCatching { awaitOperation("op-4") { payload("""{"state":"failed"}""") } }.isFailure)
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

    @Test fun completedSentencesExcludeCodeAndPrivateThoughts() {
        val q = Sentences()
        assertEquals(listOf("早。"), q.take("早。<think>内部。</think>还"))
        assertEquals(listOf("还有雨！"), q.take("早。<think>内部。</think>还有雨！`代码。`"))
        assertEquals(emptyList<String>(), q.take("早。还有雨！", true))
    }
}
