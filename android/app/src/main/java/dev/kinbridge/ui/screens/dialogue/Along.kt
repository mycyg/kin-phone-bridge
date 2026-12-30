package dev.kinbridge.ui.screens.dialogue

import androidx.compose.runtime.Immutable
import dev.kinbridge.ui.ChatTurnUi
import dev.kinbridge.ui.ElsewhereTurn
import dev.kinbridge.ui.glass.GlassIcons

/** Where something comes from that one talks about. */
internal enum class Origin(val says: String) { PAGE("日历册里的"), TASK("工作室里的"), ANSWER("回这句"), ELSEWHERE("别处说过的"), THOUGHT("想聊的") }

internal val Origin.icon
    get() = when (this) {
        Origin.PAGE -> GlassIcons.Almanac
        Origin.TASK -> GlassIcons.Studio
        Origin.ANSWER -> GlassIcons.Reply
        Origin.ELSEWHERE -> GlassIcons.Chats
        Origin.THOUGHT -> GlassIcons.Presence
    }

/**
 * Something that goes along with the next words: a page, a task, a sentence from another place, something she said.
 *
 * @property line what she reads of it, as the first line of the message; null when the request names it by itself.
 * @property alone what is said when nothing is added.
 */
@Immutable
internal data class Along(val origin: Origin, val label: String, val line: String?, val alone: String, val answers: ChatTurnUi? = null)

/** A message as it is shown: the small plate above the words, and the words. */
@Immutable
internal data class Carried(val origin: Origin, val label: String, val words: String)

private const val Long = 90
private val blank = Regex("""\s+""")
private const val Pauses = "，。；：！？!?;"

/** Shortened where one would draw breath; only a sentence without a pause is broken off. */
internal fun clip(text: String, most: Int = Long): String {
    val flat = text.replace(blank, " ").trim()
    if (flat.length <= most) return flat
    val start = flat.take(most)
    val pause = start.indexOfLast { it in Pauses }
    return if (pause > most * 0.35f) start.take(pause) else start.dropLast(1).trimEnd() + "…"
}

/** As far as whole phrases go: what is only half said would move with every letter. */
internal fun phrasesOf(text: String): String = text.take(text.indexOfLast { it in Pauses } + 1)

/** The last of what is being said. While it goes on a whole phrase falls out at a time, so the rest keeps still. */
internal fun lastOf(text: String, most: Int): String {
    if (text.length <= most) return text
    val pause = (text.length - most until text.length - most / 3).firstOrNull { text[it] in Pauses } ?: return "…" + text.takeLast(most - 1)
    return text.substring(pause + 1).trimStart()
}

private fun quoted(origin: Origin, before: String, words: String, alone: String): Along =
    clip(words).let { Along(origin, it, "$before「$it」", alone) }

internal fun aPage(title: String): Along = quoted(Origin.PAGE, "日历册里的", title, "说说这个")

internal fun aTask(title: String): Along = quoted(Origin.TASK, "工作室里的", title, "这件事怎么样了")

internal fun anAnswer(turn: ChatTurnUi, words: String): Along = Along(Origin.ANSWER, clip(words), null, "再多说一点", turn)

internal fun aSentence(turn: ElsewhereTurn): Along {
    val place = turn.app?.let { if (it == "微信" || it == "飞书") "${it}上" else it } ?: "别处"
    return quoted(Origin.ELSEWHERE, place + if (turn.byKin) "你说的" else "有人说的", turn.text, "说说这个")
}

/** What another page brings up, in a sentence that is a message by itself. */
internal fun aThought(sentence: String): Along = sentence.replace(blank, " ").trim().let {
    Along(Origin.THOUGHT, clip(inQuotes.find(it)?.groupValues?.get(1) ?: it), it, it)
}

/** What is sent. The web writes the same first line, so either shows what the other has sent. */
internal fun together(along: Along?, words: String): String {
    val said = words.trim().ifEmpty { along?.alone.orEmpty() }
    return if (along?.line == null || said == along.line) said else "> ${along.line}\n\n$said"
}

private val withALine = Regex("""^> ([^\n]+)\n\s*\n([\s\S]+)$""")
private val inQuotes = Regex("「(.+)」", RegexOption.DOT_MATCHES_ALL)
private val places = Regex("^(?:微信|飞书|群里|别处)")

/** Takes a message apart again. Null when nothing came along with it. */
internal fun apart(text: String): Carried? {
    val (line, words) = withALine.find(text)?.destructured ?: return null
    val origin = when {
        line.startsWith(Origin.PAGE.says) -> Origin.PAGE
        line.startsWith(Origin.TASK.says) -> Origin.TASK
        line.startsWith("你说的") -> Origin.ANSWER
        places.containsMatchIn(line) -> Origin.ELSEWHERE
        else -> Origin.THOUGHT
    }
    return Carried(origin, inQuotes.find(line)?.groupValues?.get(1) ?: line, words.trim())
}
