package dev.kinbridge.ui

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

    @Test fun onlyBubbleTextSurvives() = checkChunks(envelope)
    @Test fun fencedJson() = checkChunks("  ```json\n$envelope\n```")
    @Test fun silent() = assertEquals("", unwrapWhisperReply("""{"action":"silent","bubbles":[]}""", true))
    @Test fun truncatedNoteStaysPrivate() = assertEquals("", unwrapWhisperReply(envelope.take(24), true))

    @Test fun ordinaryJsonSurvives() {
        val city = """{"city":"Tokyo","temp":12}"""
        for (snippet in listOf(city, "```json\n$city\n```", """{"action":"search"}""")) {
            assertEquals(snippet, unwrapWhisperReply(snippet, true))
        }
    }
}
