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
        assertEquals("小光", stream.accept("""data: {"text":"小光"}"""))
        assertEquals("小光", stream.accept("event: delta"))
        assertEquals("小光你好", stream.accept("""data:{"text":"你好"}"""))
        stream.accept("event: done")
        assertEquals("小光你好", stream.accept("""data: {"text":"小光你好"}"""))
        assertEquals("小光你好", stream.accept("data: [DONE]"))
        assertEquals("小光你好", stream.finish())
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
    }

    @Test fun ndjsonPreservesSequenceNumbersAndReplacesDeltasWithFinalText() {
        val stream = ReplyStream()
        assertEquals("", stream.accept("""{"role":"user","text":"提问","sessionSeq":3}"""))
        assertEquals("片段", stream.accept("""{"type":"delta","delta":"片段"}"""))
        stream.accept("""{"type":"done","role":"assistant","text":"完整回复","session_seq":4}""")
        assertEquals("完整回复", stream.finish())
        assertEquals(3L, stream.userSeq)
        assertEquals(4L, stream.assistantSeq)
    }
}
