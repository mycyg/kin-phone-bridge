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
import dev.kinbridge.ui.ChatTurnUi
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What goes on while one talks instead of writing. */
internal enum class Aloud(val says: String) { ASKS("在听"), LISTENS("在听"), CATCHES("听到了"), THINKS("在想"), SPEAKS("在说") }

/** What it takes to talk aloud: the microphone, somebody who writes down, somebody who answers, and her voice. */
internal interface Voice {
    val state: StateFlow<KinUiState>
    val requestId: String? get() = null
    val words: Flow<String> get() = state.map { it.dialogue.streamingText }
    suspend fun listenForInterruption(onSpeech: () -> Unit) {}
    fun setVoiceActive(active: Boolean)
    fun recordVoice(start: Boolean)
    fun hear(id: String): Job
    fun clearTranscript()
    fun deleteVoicePending(id: String)
    fun sendMessage(text: String)
    fun abortChat()
    suspend fun synthesize(text: String): FilePreviewUi?
    fun play(audio: FilePreviewUi)
    fun clearSpeech()
}

internal fun voiceOf(vm: KinViewModel) = object : Voice {
    override val state = vm.state
    override val requestId get() = vm.chatId
    override val words = vm.liveReply.map { reply ->
        if (reply == null || reply.requestId != requestId) "" else dev.kinbridge.ui.displayText(reply.wire, emptyMap())
    }
    override suspend fun listenForInterruption(onSpeech: () -> Unit) =
        dev.kinbridge.service.listenForSpeech(onSpeech)
    override fun setVoiceActive(active: Boolean) = vm.setVoiceActive(active)
    override fun recordVoice(start: Boolean) = vm.recordVoice(start)
    override fun hear(id: String): Job = vm.hear(id)
    override fun clearTranscript() = vm.clearTranscript()
    override fun deleteVoicePending(id: String) = Unit.also { vm.deleteVoicePending(id) }
    override fun sendMessage(text: String) = vm.sendMessage(text)
    override fun abortChat() = vm.abortChat()
    override suspend fun synthesize(text: String) = vm.synthesize(text)
    override fun play(audio: FilePreviewUi) = vm.playSpeech(audio)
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

    private suspend fun answer(words: String): Boolean = coroutineScope {
        val before = talk.messages.lastOrNull { it.role == "assistant" && it.status == "CONFIRMED" }?.id
        tapped = CompletableDeferred()
        val interrupt = tapped
        val queue = Channel<String>(Channel.UNLIMITED)
        val sentences = Sentences()
        val player = launch {
            fun next() = async {
                for (line in queue) {
                    phase = Aloud.SPEAKS
                    vm.synthesize(line)?.let { return@async it }
                }
                null
            }
            var pending = next()
            while (true) {
                val audio = pending.await() ?: break
                vm.play(audio)
                pending = next()
                if (!until(600_000) { it.speech == null }) {
                    pending.cancel()
                    break
                }
            }
        }
        val reader = launch {
            vm.words.collect { wire ->
                if (wire.isNotBlank()) {
                    hers = phrasesOf(spoken(wire))
                    sentences.take(wire).forEach { queue.trySend(it) }
                }
            }
        }
        val stop = launch {
            interrupt.await()
            reader.cancel()
            queue.cancel()
            player.cancel()
            vm.clearSpeech()
            if (talk.sending) vm.abortChat()
        }
        vm.sendMessage(words)
        val requestId = vm.requestId
        fun confirmed(state: DialogueState): ChatTurnUi? {
            val answer = state.messages.lastOrNull { it.role == "assistant" && it.status == "CONFIRMED" } ?: return null
            if (answer.id == before) return null
            if (requestId == null || answer.requestId == requestId) return answer
            // History may replace the streamed ID with the host's message ID.
            return answer.takeIf { state.messages.takeWhile { it.id != answer.id }.lastOrNull { it.role == "user" }?.requestId == requestId }
        }
        val mic = launch {
            try {
                vm.listenForInterruption { interrupt.complete(Unit) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: RuntimeException) {
                android.util.Log.w("VoiceSession", "暂时只能轻点打断", e)
            }
        }
        try {
            until(1_000) { it.sending }
            val finished = async {
                until(180_000) { !it.sending }
                // Room publishes the confirmed message independently from the send job.
                until(2_500) { confirmed(it) != null }
            }
            kotlinx.coroutines.selects.select<Unit> {
                stop.onJoin { finished.cancel() }
                finished.onAwait { }
            }
            reader.cancelAndJoin()
            val final = confirmed(talk)
            if (!interrupt.isCompleted && final != null) {
                hers = spoken(final.text)
                sentences.take(final.text, final = true).forEach { queue.trySend(it) }
            }
            queue.close()
            player.join()
            interrupt.isCompleted || final != null || sentences.started
        } finally {
            stop.cancel()
            mic.cancel()
            reader.cancel()
            player.cancel()
            queue.cancel()
            vm.clearSpeech()
        }
    }

    /** You have finished, or speak up over her. */
    fun tap() {
        tapped.complete(Unit)
    }

    /** What was said until now, and not sent, waits above the field; a breath of silence does not. */
    fun end() {
        val before = work
        phase = null
        before?.cancel()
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
        vm.clearSpeech()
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

/** The stream is cumulative. Only advance through complete public sentences. */
internal class Sentences {
    private var read = ""
    val started get() = read.isNotEmpty()
    fun take(raw: String, final: Boolean = false): List<String> {
        val text = spoken(raw.replace(privateParts, " "))
        if (!text.startsWith(read)) return emptyList()
        val rest = text.drop(read.length)
        val lines = mutableListOf<String>()
        var start = 0
        fun finish(end: Int) {
            rest.substring(start, end).trim().takeIf { it.isNotEmpty() }?.let(lines::add)
            start = end
        }
        for (i in rest.indices) {
            if (rest[i] in "。！？!?\n" || rest[i] == '.' && rest.getOrNull(i + 1)?.isWhitespace() == true) finish(i + 1)
        }
        if (final) finish(rest.length)
        read += rest.take(start)
        return lines
    }

    private val privateParts = Regex("(?is)<think>.*?(?:</think>|$)|```.*?(?:```|$)|`[^`]*(?:`|$)|https?://[^\\s。！？]+")
}
