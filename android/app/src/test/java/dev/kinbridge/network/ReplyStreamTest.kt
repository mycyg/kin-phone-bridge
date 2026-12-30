package dev.kinbridge.network

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ReplyStreamTest {
    @Test fun sseUsesOneEventPerDataLineAndIgnoresHeartbeats() {
        val stream = ReplyStream()
        assertEquals("", stream.accept(": comment"))
        assertEquals("", stream.accept("event: meta"))
        assertEquals("", stream.accept(": keepalive"))
        assertEquals("", stream.accept("""data: {"text":"元数据"}"""))
        assertEquals("", stream.accept(""))
        assertEquals("示例", stream.accept("""data: {"text":"示例"}"""))
        assertEquals("示例", stream.accept("event: delta"))
        assertEquals("示例你好", stream.accept("""data:{"text":"你好"}"""))
        stream.accept("event: done")
        assertEquals("示例你好", stream.accept("""data: {"text":"示例你好"}"""))
        assertEquals("示例你好", stream.accept("data: [DONE]"))
        assertEquals("示例你好", stream.finish())
    }

    @Test fun splitReferencesAreBufferedAcrossSseEvents() {
        val stream = ReplyStream()
        val suffix = "b".repeat(32)
        for (part in listOf("开头@kin-re", "f:" + suffix.take(9))) {
            stream.accept("event: delta")
            assertEquals("开头", stream.accept("""data: {"text":"$part"}"""))
        }
        stream.accept("event: delta")
        stream.accept("""data: {"text":"${suffix.drop(9)}"}""")
        stream.accept("event: done")
        stream.accept("data: {}")
        assertEquals("开头@kin-ref:$suffix", stream.finish())
    }

    @Test fun sseAndNdjsonErrorsAreNotReplies() {
        val stream = ReplyStream()
        stream.accept("event: error")
        assertThrows(IOException::class.java) { stream.accept("""data: {"text":"失败"}""") }
        assertEquals("恢复", stream.accept("""data: {"text":"恢复"}"""))
        assertThrows(IOException::class.java) { stream.accept("""{"type":"error"}""") }
        assertThrows(IOException::class.java) { stream.accept("data: {") }
        for (frame in listOf("""{"ok":false,"error":"failed"}""", """{"event":"error","text":"bad"}""")) {
            assertThrows(IOException::class.java) { stream.accept(frame) }
            assertThrows(IOException::class.java) { stream.finish() }
        }
    }

    @Test fun ndjsonPreservesSequenceNumbersAndReplacesDeltasWithFinalText() {
        val stream = ReplyStream()
        assertEquals("", stream.accept("""{"role":"user","text":"提问","sessionSeq":3}"""))
        assertEquals("片段", stream.accept("""{"type":"delta","delta":"片段"}"""))
        stream.accept("""{"type":"done","role":"assistant","text":"完整回复","session_seq":4}""")
        assertEquals("完整回复", stream.finish())
        assertEquals(3L, stream.userSeq)
        assertEquals(4L, stream.assistantSeq)
        assertTrue(stream.completed)
    }

    @Test fun emptyDoneFramePreservesAccumulatedDeltaReply() {
        val stream = ReplyStream()
        assertEquals("", stream.accept("""{"type":"ack","seq":0,"turnId":"t1"}"""))
        assertEquals("第一段", stream.accept("""{"type":"delta","seq":1,"turnId":"t1","text":"第一段"}"""))
        assertEquals("第一段", stream.accept("""{"type":"tool","seq":2,"turnId":"t1","text":"phone_usage"}"""))
        assertEquals("第一段第二段", stream.accept("""{"type":"delta","seq":3,"turnId":"t1","text":"第二段"}"""))
        assertEquals("第一段第二段", stream.accept("""{"type":"done","seq":4,"turnId":"t1","text":""}"""))
        assertTrue(stream.completed)
        assertEquals(4L, stream.lastFrameSeq)
        assertEquals("第一段第二段", stream.finish())
    }

    @Test fun prematureEofWithoutTerminalFrameRemainsIncomplete() {
        val stream = ReplyStream()
        assertEquals("半句", stream.accept("""{"type":"delta","seq":1,"text":"半句"}"""))
        assertFalse(stream.completed)
        assertThrows(IOException::class.java) { stream.finish() }
    }

    @Test fun emptyAndAckOnlyEofFailButExplicitEmptyDoneSucceeds() {
        val stream = ReplyStream()
        assertThrows(IOException::class.java) { stream.finish() }
        stream.accept("""{"type":"ack","seq":0,"text":""}""")
        assertThrows(IOException::class.java) { stream.finish() }
        stream.accept("""{"type":"done","seq":1,"text":""}""")
        assertEquals("", stream.finish())
    }

    @Test fun interruptedWhisperCannotBecomeACompletedTurn() {
        val stream = ReplyStream()
        stream.accept("event: delta")
        assertEquals("半句", stream.accept("""data: {"text":"半句"}"""))
        assertThrows(IOException::class.java) { stream.finish() }
    }
    @Test fun toolsAreRememberedButNeverWrittenIntoTheReply() {
        val stream = ReplyStream()
        stream.accept("""{"type":"ack","seq":41,"turnId":"t"}""")
        stream.accept("""{"type":"delta","text":"等我想想。"}""")
        assertEquals("等我想想。", stream.accept("""{"type":"tool","text":"kin_recall"}"""))
        stream.accept("event: tool")
        stream.accept("""data: {"name":"web_search","arguments":{"query":"弹簧阻尼"}}""")
        assertEquals("等我想想。有了。", stream.accept("""{"type":"delta","text":"有了。"}"""))
        stream.accept("[DONE]")
        assertEquals("等我想想。有了。", stream.finish())
        assertEquals("她想了想以前的事，又查了查「弹簧阻尼」", dev.kinbridge.ui.Words.toolsSay(stream.tools))
    }

    @Test fun emptySseDoneAlsoPreservesTheReply() {
        val stream = ReplyStream()
        stream.accept("""data: {"text":"已收到"}""")
        stream.accept("event: done")
        stream.accept("data:")
        assertEquals("已收到", stream.finish())
    }
}
