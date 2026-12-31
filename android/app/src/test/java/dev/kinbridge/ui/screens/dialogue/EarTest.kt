package dev.kinbridge.ui.screens.dialogue

import dev.kinbridge.data.local.VoicePendingEntity
import dev.kinbridge.ui.ChatTurnUi
import dev.kinbridge.ui.DialogueState
import dev.kinbridge.ui.FilePreviewUi
import dev.kinbridge.ui.KinUiState
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Talking instead of writing, on a phone without a microphone. */
@OptIn(ExperimentalCoroutinesApi::class)
class EarTest {
    private class Phone(private val scope: CoroutineScope, var mayListen: Boolean = true) : Voice {
        override val state = MutableStateFlow(KinUiState())
        val talk get() = state.value.dialogue
        val sent = mutableListOf<String>()
        val spoken = mutableListOf<String>()

        /** What is said into it next; null when nobody can write it down. */
        var said: String? = "明天要带伞吗"
        var lasts = 5_000L
        private var count = 0
        private fun change(change: DialogueState.() -> DialogueState) = state.update { it.copy(dialogue = it.dialogue.change()) }

        var works = true
        fun askForMicrophone() {
            if (works && mayListen && talk.voiceActive) recordVoice(true)
        }
        override fun setVoiceActive(active: Boolean) = change { copy(voiceActive = active) }
        override fun recordVoice(start: Boolean) = change {
            if (start) copy(voiceRecording = true)
            else if (!voiceRecording) this
            else copy(voiceRecording = false, voicePendingList = (voicePendingList + VoicePendingEntity("r${count++}", "/r", lasts, "PENDING", 1)).toImmutableList())
        }
        override fun hear(id: String): Job = scope.launch {
            said?.let { words -> change { copy(voiceTranscript = words, voicePendingList = voicePendingList.filter { it.id != id }.toImmutableList()) } }
        }
        override fun clearTranscript() = change { copy(voiceTranscript = null) }
        override fun deleteVoicePending(id: String) = change { copy(voicePendingList = voicePendingList.filter { it.id != id }.toImmutableList()) }
        override fun sendMessage(text: String) {
            sent += text
            change { copy(sending = true, messages = (messages + ChatTurnUi("q", "user", text, "CONFIRMED")).toImmutableList()) }
        }
        fun writes(text: String) = change { copy(streamingText = text) }
        fun answers(text: String) = change { copy(sending = false, streamingText = "", messages = (messages + ChatTurnUi("a${sent.size}", "assistant", text, "CONFIRMED")).toImmutableList()) }
        override fun abortChat() = change { copy(sending = false) }
        val requested = mutableListOf<String>()
        var delayed: String? = null
        var cancelled = false
        var failed: String? = null
        override suspend fun synthesize(text: String): FilePreviewUi? {
            if (text == failed) return null
            requested += text
            if (text == delayed) try { kotlinx.coroutines.awaitCancellation() } finally { cancelled = true }
            return FilePreviewUi("speech", "audio/mpeg", text)
        }
        override fun play(audio: FilePreviewUi) {
            spoken += audio.content
            change { copy(speech = audio) }
        }
        override fun clearSpeech() = change { copy(speech = null) }
    }

    private fun with(mayListen: Boolean = true, test: suspend TestScope.(Phone, Ear, MutableList<String>) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val phone = Phone(backgroundScope, mayListen)
        val heard = mutableListOf<String>()
        val ear = Ear(phone, backgroundScope) { phone.mayListen }
        ear.askForMicrophone = phone::askForMicrophone
        ear.onHeard = { heard += it }
        ear.onTrouble = { heard += it }
        test(phone, ear, heard)
    }

    @Test fun whatIsSaidIntoTheFieldStandsInIt() = with { phone, ear, heard ->
        ear.listen()
        assertTrue(phone.talk.voiceRecording)
        assertEquals(Hearing.LISTENS, ear.hearing)
        var sends = false
        ear.finish { sends = true }
        assertEquals(listOf("明天要带伞吗"), heard)
        assertTrue("it goes at once when that was asked for", sends)
        assertNull(ear.hearing)
        assertFalse(phone.talk.voiceActive)
        assertTrue("nothing stays behind", phone.talk.voicePendingList.isEmpty() && phone.talk.voiceTranscript == null)
    }

    @Test fun whatIsNotWantedIsGone() = with { phone, ear, heard ->
        ear.listen()
        ear.drop()
        assertFalse(phone.talk.voiceRecording)
        assertTrue(phone.talk.voicePendingList.isEmpty())
        assertTrue(heard.isEmpty())
        assertFalse(ear.isBusy)
    }

    @Test fun whatCannotBeWrittenDownWaits() = with { phone, ear, heard ->
        phone.said = null
        ear.listen()
        ear.finish()
        val one = phone.talk.voicePendingList.single()
        assertTrue("nothing is said about it: it stands above the field", heard.isEmpty())
        phone.said = "记得浇花"
        ear.again(one.id)
        assertEquals(listOf("记得浇花"), heard)
        assertTrue(phone.talk.voicePendingList.isEmpty())
    }

    @Test fun sheAnswersAndListensAgain() = with { phone, ear, _ ->
        ear.begin()
        assertEquals(Aloud.LISTENS, ear.phase)
        ear.tap()
        assertEquals(Aloud.THINKS, ear.phase)
        assertEquals(listOf("明天要带伞吗"), phone.sent)
        phone.writes("**带上")
        assertEquals("nothing half said shows", "" to "明天要带伞吗", ear.hers to ear.yours)
        phone.writes("**带上吧**，下")
        assertEquals("带上吧，", ear.hers)
        phone.answers("**带上吧**，下午有雨。")
        assertEquals("带上吧，下午有雨。", ear.hers)
        assertEquals(Aloud.SPEAKS, ear.phase)
        assertEquals(listOf("带上吧，下午有雨。"), phone.spoken)
        phone.clearSpeech()
        assertEquals(Aloud.LISTENS, ear.phase)
        assertTrue(phone.talk.voiceRecording)
        ear.end()
        assertNull(ear.phase)
        assertFalse(phone.talk.voiceActive || phone.talk.voiceRecording)
    }

    @Test fun firstSentencePlaysBeforeCompletionAndBargeInDropsTheRest() = with { phone, ear, _ ->
        ear.begin()
        ear.tap()
        phone.writes("下雨了。记得")
        assertTrue(phone.talk.sending)
        assertEquals(listOf("下雨了。"), phone.spoken)
        phone.writes("下雨了。记得带伞。慢点走。")
        phone.clearSpeech()
        assertEquals(listOf("下雨了。", "记得带伞。"), phone.spoken)
        ear.tap()
        assertNull(phone.talk.speech)
        assertFalse(phone.talk.sending)
        assertEquals(Aloud.LISTENS, ear.phase)
        assertEquals(2, phone.spoken.size)
    }

    @Test fun interruptCancelsOnlyOneSentenceAhead() = with { phone, ear, _ ->
        phone.delayed = "第二句。"
        ear.begin()
        ear.tap()
        phone.writes("第一句。第二句。第三句。")
        assertEquals(listOf("第一句。", "第二句。"), phone.requested)
        assertEquals(listOf("第一句。"), phone.spoken)
        ear.tap()
        assertTrue(phone.cancelled)
        assertNull(phone.talk.speech)
        assertEquals(1, phone.spoken.size)
    }

    @Test fun endingVoiceCancelsPrefetch() = with { phone, ear, _ ->
        phone.delayed = "带把伞。"
        ear.begin()
        ear.tap()
        phone.answers("下雨了。带把伞。")
        assertEquals(2, phone.requested.size)
        ear.end()
        assertTrue(phone.cancelled)
        assertNull(phone.talk.speech)
        assertNull(ear.phase)
    }

    @Test fun lastPhraseMayArriveAfterTheSendJobEnds() = with { phone, ear, _ ->
        ear.begin()
        ear.tap()
        phone.writes("下雨了。带")
        phone.clearSpeech()
        phone.state.update { it.copy(dialogue = it.dialogue.copy(sending = false)) }
        advanceTimeBy(100)
        phone.answers("下雨了。带伞")
        assertEquals(listOf("下雨了。", "带伞"), phone.spoken)
        phone.clearSpeech()
        assertEquals(Aloud.LISTENS, ear.phase)
    }

    @Test fun oneMaySpeakUpOverHer() = with { phone, ear, _ ->
        ear.begin()
        ear.tap()
        phone.answers("带上吧。")
        ear.tap()
        assertNull("she stops", phone.talk.speech)
        assertEquals(Aloud.LISTENS, ear.phase)
        ear.tap()
        ear.tap()
        assertFalse("and while she thinks as well", phone.talk.sending)
    }

    @Test fun aBreathOfSilenceIsNotKept() = with { phone, ear, _ ->
        phone.lasts = 900
        ear.begin()
        ear.end()
        assertTrue(phone.talk.voicePendingList.isEmpty())
        phone.lasts = 9_000
        ear.begin()
        ear.end()
        assertEquals("what was said and not sent waits", 1, phone.talk.voicePendingList.size)
    }

    @Test fun aMicrophoneThatStaysShutIsSaid() = with { phone, ear, heard ->
        phone.works = false
        ear.listen()
        advanceTimeBy(5_000)
        assertEquals(listOf("麦克风没打开，再试一次"), heard)
        assertFalse(ear.isBusy || phone.talk.voiceActive)
    }

    @Test fun sheDoesNotListenWithoutAYes() = with(mayListen = false) { phone, ear, _ ->
        ear.begin()
        assertEquals(Aloud.ASKS, ear.phase)
        advanceTimeBy(20_000)
        assertEquals("somebody is still reading the question", Aloud.ASKS, ear.phase)
        ear.askedInVain()
        assertNull(ear.phase)
        assertFalse(phone.talk.voiceActive || phone.talk.voiceRecording)
        assertEquals(persistentListOf<VoicePendingEntity>(), phone.talk.voicePendingList)
    }

    @Test fun oneFailedSynthesisDoesNotDiscardFollowingSentences() = with { phone, ear, _ ->
        phone.failed = "第二句。"
        ear.begin()
        ear.tap()
        phone.answers("第一句。第二句。第三句。")
        phone.clearSpeech()
        assertEquals(listOf("第一句。", "第三句。"), phone.spoken)
        ear.end()
    }
}
