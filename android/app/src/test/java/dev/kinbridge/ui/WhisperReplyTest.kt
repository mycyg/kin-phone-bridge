package dev.kinbridge.ui

import dev.kinbridge.network.ReplyStream
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class WhisperReplyTest {
    private val envelope = """{"private_note":"不公开","action":"reply","bubbles":[{"text":"第一句"},{"text":"第二句"}]}"""

    @Test fun proseStreamsImmediately() {
        val prose = " 今晚见。"
        for (end in 1..prose.length) assertEquals(prose.take(end), unwrapWhisperReply(prose.take(end), false))
        assertEquals(prose, unwrapWhisperReply(prose, true))
    }

    private fun checkChunks(reply: String) {
        for (end in 1..reply.length) {
            val chunk = reply.take(end)
            assertEquals(if (chunk.isBlank()) chunk else "", unwrapWhisperReply(chunk, false))
        }
        assertEquals("第一句\n\n第二句", unwrapWhisperReply(reply, true))
    }

    @Test fun envelopeAfterProseIsNeverStreamed() {
        val intro = "听我说。"
        for (body in listOf(envelope, "``` JSON\n$envelope\n```", "\uFEFF```json\n$envelope")) {
            val stream = ReplyStream()
            for (char in intro + body) {
                val wire = stream.accept("""{"delta":${JsonPrimitive(char.toString())}}""")
                assertEquals(intro.take(wire.length), unwrapWhisperReply(wire, false).trimEnd('\uFEFF'))
            }
            stream.accept("[DONE]")
            assertEquals("第一句\n\n第二句", unwrapWhisperReply(stream.finish(), true))
        }
    }

    @Test fun terminalReplacementAndTruncation() {
        val stream = ReplyStream()
        assertEquals("你好", unwrapWhisperReply(stream.accept("""{"delta":"你好"}"""), false))
        val replacement = """{"bubbles":[{"text":"第一句"}],"action":"send","private_note":"不公开"}"""
        val wire = stream.accept("""{"type":"done","reply":${JsonPrimitive(replacement)}}""")
        assertEquals("", unwrapWhisperReply(wire, false))
        assertEquals("第一句", unwrapWhisperReply(stream.finish(), true))
        assertEquals("", unwrapWhisperReply("你好\n```json\n" + replacement.dropLast(2), true))
        assertEquals("", unwrapWhisperReply(envelope.substringBefore(':'), true))
    }

    @Test fun truncatedFenceOrFirstKeyCannotBeCommitted() {
        val fenced = "```json\n$envelope"
        for (end in 1 until fenced.length) assertEquals("", unwrapWhisperReply(fenced.take(end), true))
        assertEquals("", unwrapWhisperReply("""{"city":"Tokyo"}{"private_note":"隐藏""", true))
        assertEquals("", unwrapWhisperReply("""{"wrapped":$envelope}""", true))
    }

    @Test fun silentDoesNotPublishStaleBubbles() {
        assertEquals("", unwrapWhisperReply(envelope.replace("reply", "silent"), true))
    }

    @Test fun onlyBubbleTextSurvives() = checkChunks(envelope)
    @Test fun fencedJson() = checkChunks("  ```json\n$envelope\n```")
    @Test fun silent() = assertEquals("", unwrapWhisperReply("""{"action":"silent","bubbles":[]}""", true))
    @Test fun truncatedNoteStaysPrivate() = assertEquals("", unwrapWhisperReply(envelope.take(24), true))

    @Test fun ordinaryJsonSurvives() {
        val city = """{"city":"Tokyo","temp":12}"""
        val snippets = listOf(
            city, "示例 $city。", "[$city]", "```json\n$city\n```", """{"name":"private_note"}""",
            """{"action":"search"}""", """{"bubbles":[1,2]}""", """{"action":"draw","bubbles":3}""",
        )
        for (snippet in snippets) {
            assertEquals(snippet, unwrapWhisperReply(snippet, true))
        }
    }
}
