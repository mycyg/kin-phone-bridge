package dev.kinbridge.ui.screens.dialogue

import androidx.compose.runtime.Immutable
import dev.kinbridge.ui.str
import dev.kinbridge.ui.ToolStepUi
import dev.kinbridge.ui.ToolStepStatus
import dev.kinbridge.ui.overallStatus
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.serialization.json.*
import dev.kinbridge.ui.ChatTurnUi
import dev.kinbridge.ui.DialogueState
import dev.kinbridge.ui.ShutterTurnUi
import dev.kinbridge.ui.Words
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Whether what you said has come through. */
internal enum class Way { THERE, ON_ITS_WAY, LOST }

/** What stands in the conversation, one thing below the other. A [key] stays the same while an answer comes in and once it is kept. */
@Immutable
internal sealed interface TalkRow {
    val key: String

    data class Day(val date: LocalDate) : TalkRow {
        override val key get() = "day:$date"
    }

    /** What she reached for before she answered. */
    data class Did(
        override val key: String, val says: String, val steps: ImmutableList<ToolStepUi> = persistentListOf(),
        val status: ToolStepStatus = steps.overallStatus(),
    ) : TalkRow

    /** The one line that is left of what was whispered. */
    data class Cleared(override val key: String, val minutes: Int) : TalkRow

    /** One thing said. [turn] is missing for what is only whispered, and while she has not begun yet. */
    sealed interface Said : TalkRow {
        val turn: ChatTurnUi?
        val words: String
        val isWhisper: Boolean
    }

    data class Mine(
        override val key: String, override val turn: ChatTurnUi?, override val words: String, val carried: Carried? = null, val way: Way = Way.THERE,
        override val isWhisper: Boolean = false,
    ) : Said

    /** [isLive] while she is at it: without words she is still thinking. [isBroken] when the line went dead in the middle. */
    data class Hers(
        override val key: String, override val turn: ChatTurnUi?, override val words: String, val isLive: Boolean = false, val isBroken: Boolean = false,
        override val isWhisper: Boolean = false,
    ) : Said
}

/** Whispers that were let go of: when, and how long they had lasted. [after] is the row they stood under. */
@Immutable
internal data class LetGo(val at: Long, val minutes: Int, val after: String?)

/** From the oldest to the newest. [isReached] is false while nothing can get through to her. */
internal fun rowsOf(talk: DialogueState, isReached: Boolean, zone: ZoneId, said: (String) -> String = ::plain): List<TalkRow> = buildList {
    var day: LocalDate? = null
    // An answer is called after the question it belongs to: its own name changes when the host has written it down.
    var question = "before"
    var answers = 0
    val isAnswered = talk.messages.lastOrNull()?.role != "user"
    for (turn in talk.messages) {
        val date = turn.createdAtMs?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        if (date != null && (day == null || date > day)) {
            day = date
            add(TalkRow.Day(date))
        }
        if (turn.role == "user") {
            question = turn.id
            answers = 0
            add(mine(turn, isWaiting = !talk.sending && !isAnswered))
        } else {
            val key = "$question/${answers++}"
            turn.did?.let { add(TalkRow.Did("$key/did", it, turn.toolSteps)) }
            add(TalkRow.Hers(key, turn, said(turn.text), turn.status == "STREAMING", turn.status == "STREAMING_PARTIAL"))
        }
    }
    if (talk.sending && !isAnswered && isReached && talk.messages.none { it.status == "STREAMING" }) {
        val key = "$question/$answers"
        talk.doing?.let { add(TalkRow.Did("$key/did", it, status = ToolStepStatus.RUNNING)) }
        add(TalkRow.Hers(key, null, "", isLive = true))
    }
}

internal fun TalkRow.Hers.withReply(reply: dev.kinbridge.network.Writing?) =
    if (reply == null || !isLive || isWhisper || turn?.requestId?.let { it != reply.requestId } == true) this
    else copy(words = plain(dev.kinbridge.ui.displayText(reply.wire, emptyMap())))

internal fun attachmentLabel(image: Boolean, name: String? = null) =
    listOfNotNull(if (image) "图片" else "文件", name?.substringAfterLast('/')).joinToString(" · ")

internal fun bubbleWords(files: List<String>, words: String) =
    if (files.isEmpty()) words else (files + words).joinToString("\n").trim()

private fun mine(turn: ChatTurnUi, isWaiting: Boolean): TalkRow.Mine {
    val files = turn.attachmentsJson?.let { raw ->
        (Json.parseToJsonElement(raw) as? JsonArray)?.mapNotNull {
            val entry = it as? JsonObject ?: return@mapNotNull null
            val image = entry.str("type") == "image" || "image" in entry || entry.str("mediaType", "mime")?.startsWith("image/") == true
            val meta = (entry[if (image) "image" else "file"] as? JsonObject) ?: entry
            val name = meta.str("name", "filename", "fileName")
            attachmentLabel(image, name)
        }
    }.orEmpty()
    val carried = apart(turn.text)
    val way = if (turn.status == "FAILED") Way.LOST else if (turn.status == "PENDING" && isWaiting) Way.ON_ITS_WAY else Way.THERE
    return TalkRow.Mine(turn.id, turn, bubbleWords(files, carried?.words ?: turn.text), carried, way)
}

/** What she says without the traces of a program in it. */
internal fun plain(text: String): String = Words.prose(text) ?: text

/** The same for all of them, each looked through only once. Put away, the phone keeps nothing of it. */
internal class Sayings {
    private val known = HashMap<String, String>()

    fun of(text: String): String {
        if (known.size > 400) forget()
        return known.getOrPut(text) { plain(text) }
    }

    fun forget() = known.clear()
}

/** What is said in the mist stands below everything else, and is nowhere written down. */
internal fun whispersOf(turns: List<ShutterTurnUi>, coming: String, isAnswering: Boolean): List<TalkRow> = buildList {
    turns.forEachIndexed { i, turn ->
        val key = "whisper:$i"
        add(if (turn.role == "user") TalkRow.Mine(key, null, turn.text, isWhisper = true) else TalkRow.Hers(key, null, plain(turn.text), isWhisper = true))
    }
    if (isAnswering) add(TalkRow.Hers("whisper:${turns.size}", null, plain(coming), isLive = true, isWhisper = true))
}

/** Puts the traces of what was let go of back where it had been said. */
internal fun List<TalkRow>.withTraces(gone: List<LetGo>): List<TalkRow> {
    if (gone.isEmpty()) return this
    val rows = toMutableList()
    for (one in gone) {
        val at = rows.indexOfLast { it.key == one.after }
        rows.add(if (at < 0) rows.size else at + 1, TalkRow.Cleared("cleared:${one.at}", one.minutes))
    }
    return rows
}
