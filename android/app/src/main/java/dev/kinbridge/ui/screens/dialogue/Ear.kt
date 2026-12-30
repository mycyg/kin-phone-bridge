package dev.kinbridge.ui.screens.dialogue

import android.media.MediaDataSource
import android.media.MediaPlayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import dev.kinbridge.ui.DialogueState
import dev.kinbridge.ui.FilePreviewUi
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.KinViewModel
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What goes on while one talks instead of writing. */
internal enum class Aloud(val says: String) { ASKS("在听"), LISTENS("在听"), CATCHES("听到了"), THINKS("在想"), SPEAKS("在说") }

/** What it takes to talk aloud: the microphone, somebody who writes down, somebody who answers, and her voice. */
internal interface Voice {
    val state: StateFlow<KinUiState>
    fun setVoiceActive(active: Boolean)
    fun recordVoice(start: Boolean)
    fun hear(id: String): Job
    fun clearTranscript()
    fun deleteVoicePending(id: String)
    fun sendMessage(text: String)
    fun abortChat()
    fun speak(text: String): Job
    fun clearSpeech()
}

internal fun voiceOf(vm: KinViewModel) = object : Voice {
    override val state = vm.state
    override fun setVoiceActive(active: Boolean) = vm.setVoiceActive(active)
    override fun recordVoice(start: Boolean) = vm.recordVoice(start)
    override fun hear(id: String): Job = vm.hear(id)
    override fun clearTranscript() = vm.clearTranscript()
    override fun deleteVoicePending(id: String) = Unit.also { vm.deleteVoicePending(id) }
    override fun sendMessage(text: String) = vm.sendMessage(text)
    override fun abortChat() = vm.abortChat()
    override fun speak(text: String): Job = vm.speak(text)
    override fun clearSpeech() = vm.clearSpeech()
}

private const val NotHeard = "没听清，再说一次"

/** Shorter than this, in ms, nobody has said anything. */
private const val Breath = 2_500L

/**
 * Listens for the field, or for a talk aloud. The recording lies on the phone until it has been written down, so nothing that was said gets lost
 * when the way to the computer is closed.
 */
@Stable
internal class Ear(private val vm: Voice, private val scope: CoroutineScope, private val mayListen: () -> Boolean) {
    /** Into the field. */
    var hearing by mutableStateOf<Hearing?>(null)
        private set

    /** Aloud; null while one writes. */
    var phase by mutableStateOf<Aloud?>(null)
        private set
    var yours by mutableStateOf("")
        private set
    var hers by mutableStateOf("")
        private set

    var askForMicrophone: () -> Unit = {}
    var onHeard: (String) -> Unit = {}
    var onTrouble: (String) -> Unit = {}
    private var work: Job? = null
    private var tapped = CompletableDeferred<Unit>()
    private val talk: DialogueState get() = vm.state.value.dialogue
    val isBusy: Boolean get() = hearing != null || phase != null

    private suspend fun until(ms: Long, isSo: (DialogueState) -> Boolean): Boolean = withTimeoutOrNull(ms) { vm.state.first { isSo(it.dialogue) } } != null

    /** Opens the microphone. The view model starts it once it may, and only while it knows that somebody wants to talk. */
    private suspend fun open(): Boolean {
        if (!talk.voiceActive) vm.setVoiceActive(true)
        askForMicrophone()
        // Somebody may have to be asked first, and may take a while to answer.
        until(if (mayListen()) 4_000 else 60_000) { it.voiceRecording || !it.voiceActive }
        if (!talk.voiceRecording && talk.voiceActive && mayListen()) onTrouble("麦克风没打开，再试一次")
        return talk.voiceRecording
    }

    /** Closes it and gives back the name of what was recorded; null when nothing was. */
    private suspend fun close(): String? {
        val before = talk.voicePendingList.map { it.id }.toSet()
        vm.recordVoice(false)
        until(4_000) { talk -> talk.voicePendingList.any { it.id !in before } }
        return talk.voicePendingList.firstOrNull { it.id !in before }?.id
    }

    private suspend fun writtenDown(recording: String): String? {
        vm.clearTranscript()
        vm.hear(recording).join()
        return talk.voiceTranscript?.trim()?.ifEmpty { null }.also { vm.clearTranscript() }
    }

    // Into the field

    fun listen() {
        if (isBusy) return
        hearing = Hearing.LISTENS
        work = scope.launch {
            if (!open()) leave()
        }
    }

    /** Puts down what was heard; [sends] when it is to go at once. */
    fun finish(then: () -> Unit = {}) {
        if (hearing != Hearing.LISTENS) return
        hearing = Hearing.WRITES
        val before = work
        work = scope.launch {
            before?.cancelAndJoin()
            val words = close()?.let { writtenDown(it) } ?: null.also { if (talk.voicePendingList.isEmpty()) onTrouble(NotHeard) }
            leave()
            if (words != null) {
                onHeard(words)
                then()
            }
        }
    }

    /** What was said is not wanted. */
    fun drop() {
        val before = work
        hearing = null
        work = scope.launch {
            before?.cancelAndJoin()
            if (talk.voiceRecording) close()?.let { vm.deleteVoicePending(it) }
            leave()
        }
    }

    /** A recording from before, once more. */
    fun again(recording: String) {
        if (isBusy) return
        hearing = Hearing.WRITES
        work = scope.launch {
            val words = writtenDown(recording)
            leave()
            words?.let(onHeard)
        }
    }

    private fun leave() {
        hearing = null
        phase = null
        if (talk.voiceActive) vm.setVoiceActive(false)
    }

    // Aloud

    /** One listens, the other speaks, until somebody ends it. */
    fun begin() {
        if (isBusy) return
        phase = Aloud.ASKS
        yours = ""
        hers = ""
        val before = work
        work = scope.launch {
            before?.cancelAndJoin()
            hearing = null
            while (true) {
                if (!open()) break
                phase = Aloud.LISTENS
                tapped = CompletableDeferred()
                tapped.await()
                phase = Aloud.CATCHES
                val words = close()?.let { writtenDown(it) }
                if (words == null) {
                    // What could not be written down waits above the field.
                    if (talk.voicePendingList.isNotEmpty()) break
                    onTrouble(NotHeard)
                    continue
                }
                yours = words
                hers = ""
                phase = Aloud.THINKS
                if (!answer(words)) break
            }
            leave()
        }
    }

    private suspend fun answer(words: String): Boolean {
        val before = talk.messages.lastOrNull { it.role != "user" }?.id
        vm.sendMessage(words)
        tapped = CompletableDeferred()
        val reader = scope.launch { vm.state.collect { if (it.dialogue.streamingText.isNotBlank()) hers = phrasesOf(spoken(it.dialogue.streamingText)) } }
        until(1_000) { it.sending }
        val stopper = scope.launch {
            tapped.await()
            vm.abortChat()
        }
        until(180_000) { !it.sending }
        reader.cancel()
        stopper.cancel()
        val said = talk.messages.lastOrNull { it.role != "user" }?.takeIf { it.id != before }?.let { spoken(it.text) }.orEmpty()
        if (said.isEmpty()) return false
        hers = said
        if (tapped.isCompleted) return true
        phase = Aloud.SPEAKS
        vm.speak(said).join()
        if (talk.speech == null) return true
        tapped = CompletableDeferred()
        val stop = scope.launch {
            tapped.await()
            vm.clearSpeech()
        }
        until(600_000) { it.speech == null }
        stop.cancel()
        return true
    }

    /** You have finished, or speak up over her. */
    fun tap() {
        tapped.complete(Unit)
    }

    /** What was said until now, and not sent, waits above the field; a breath of silence does not. */
    fun end() {
        val before = work
        phase = null
        vm.clearSpeech()
        work = scope.launch {
            before?.cancelAndJoin()
            if (talk.voiceRecording) close()?.let { id -> if (talk.voicePendingList.any { it.id == id && it.durationMs < Breath }) vm.deleteVoicePending(id) }
            leave()
        }
    }

    /** Whoever keeps the talk has ended it, because the phone was put away. */
    fun isOver() {
        if (!isBusy) return
        work?.cancel()
        hearing = null
        phase = null
    }

    /** Back from the question whether she may listen: the answer was no. */
    fun askedInVain() {
        if ((phase == Aloud.ASKS || hearing == Hearing.LISTENS) && !talk.voiceRecording && !mayListen()) {
            work?.cancel()
            leave()
        }
    }
}

/** Plays what she says aloud, from memory: it is never written to the phone. */
@Composable
internal fun Speech(audio: FilePreviewUi?, onOver: () -> Unit, onTrouble: () -> Unit) {
    val over by rememberUpdatedState(onOver)
    val trouble by rememberUpdatedState(onTrouble)
    DisposableEffect(audio) {
        val player = audio?.let { said ->
            MediaPlayer().apply {
                fun fail() {
                    trouble()
                    over()
                }
                runCatching {
                    require(said.base64)
                    setDataSource(Sound(Base64.getMimeDecoder().decode(said.content.substringAfter("base64,"))))
                    setOnPreparedListener { it.start() }
                    setOnCompletionListener { over() }
                    setOnErrorListener { _, _, _ -> fail(); true }
                    prepareAsync()
                }.onFailure { fail() }
            }
        }
        onDispose { player?.release() }
    }
}

private class Sound(private val bytes: ByteArray) : MediaDataSource() {
    override fun getSize() = bytes.size.toLong()
    override fun close() = Unit
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position < 0 || position >= bytes.size) return -1
        val count = minOf(size, bytes.size - position.toInt())
        bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
        return count
    }
}
