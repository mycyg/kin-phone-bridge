package dev.kinbridge.ui.screens.studio

import androidx.compose.runtime.Immutable
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.AnswerEnd
import dev.kinbridge.ui.Approval
import dev.kinbridge.ui.Busy
import dev.kinbridge.ui.Claim
import dev.kinbridge.ui.DecisionAnswer
import dev.kinbridge.ui.Helper
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Room
import dev.kinbridge.ui.RoomEvent
import dev.kinbridge.ui.RoomEventKind
import dev.kinbridge.ui.RoomItem
import dev.kinbridge.ui.Stance
import dev.kinbridge.ui.TaskState
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.WorkFile
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.feed
import dev.kinbridge.ui.kinHelper
import dev.kinbridge.ui.word
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

/** Said or decided here a moment ago; it stands in the room until the room itself tells of it. */
@Immutable
internal sealed interface Echo {
    val id: Long
    val at: Long

    @Immutable data class Said(override val id: Long, override val at: Long, val text: String, val to: Helper?) : Echo
    @Immutable data class Decided(override val id: Long, override val at: Long, val ok: Boolean, val says: String, val asked: Ref) : Echo
}

/** One piece of a room, from top to bottom. */
@Immutable
internal sealed interface Part {
    val key: String

    @Immutable data class Day(val says: String, val from: Long) : Part { override val key get() = "day-$from" }
    /** What was said here first keeps its place and its [echo] once the room tells of it. */
    @Immutable data class Said(
        val event: RoomEvent, val files: List<WorkFile>, val echo: Long? = null,
        /** The same voice a moment later: its face and name need not stand there again. */
        val goesOn: Boolean = false,
        /** The words it answers, where they do not stand right above it. */
        val to: Heard? = null,
    ) : Part { override val key get() = echo?.let(::echoKey) ?: "said-${event.seq}" }
    /** What somebody did on the way. */
    @Immutable data class Did(val steps: List<RoomEvent>) : Part { override val key get() = "did-${steps.first().seq}" }
    @Immutable data class Decision(val ok: Boolean?, val says: String, override val key: String, val echo: Long? = null) : Part
    /** The same question, answered apart. */
    @Immutable data class Apart(val round: RoomItem.Answers) : Part { override val key get() = round.key.raw }
    /** They are still writing, each alone: [names] do, and [ready] are done where that can be told. */
    @Immutable data class Writing(val seats: Int, val written: Int, val names: List<Helper>, val ready: List<Helper> = emptyList()) : Part { override val key get() = "writing" }
    /** What came of it. */
    @Immutable data class Outcome(val text: String?, val files: List<WorkFile>) : Part { override val key get() = "outcome" }
    @Immutable data class Counted(val count: Count, val share: Float?) : Part { override val key get() = "counted" }
    @Immutable data class Working(val busy: Busy) : Part { override val key get() = "working-${busy.helper.ref.raw}" + busy.run?.let { "-${it.raw}" }.orEmpty() }
    /** Just said, still on its way. */
    @Immutable data class Sent(val echo: Echo.Said) : Part { override val key get() = echoKey(echo.id) }
}

/** Somebody's earlier words, for the line that answers them. */
@Immutable
internal data class Heard(val by: String, val helper: Helper?, val text: String, val part: String)

private fun echoKey(id: Long) = "echo-$id"

/** After a longer pause somebody begins anew. */
private const val Pause = 8 * 60_000L

/** Whether [next] is only the next sentence of what [before] said. */
private fun goesOn(before: Part?, next: RoomEvent): Boolean {
    val last = (before as? Part.Said)?.event ?: return false
    return last.byYou == next.byYou && last.by == next.by && last.to == next.to && (next.at ?: return false) - (last.at ?: return false) < Pause
}

private fun plain(text: String?) = text.orEmpty().filterNot(Char::isWhitespace)

private fun Echo.isIn(event: RoomEvent): Boolean = (event.at ?: 0) > at - 60_000 && when (this) {
    is Echo.Said -> event.byYou && event.kind == RoomEventKind.SPEECH && plain(event.text) == plain(text)
    is Echo.Decided -> event.decision?.let { !it.byKin && (it.answer == DecisionAnswer.YES) == ok } == true
}

/** The echoes that the room tells of by now, by the number of the event. Each stands for one. */
private fun told(events: List<RoomEvent>, echoes: List<Echo>): Map<Long, Echo> {
    if (echoes.isEmpty()) return emptyMap()
    val left = echoes.toMutableList()
    return buildMap { for (event in events) left.firstOrNull { it.isIn(event) }?.let { left -= it; put(event.seq, it) } }
}

private const val Hidden = "〔私密内容〕"

/** 已整理四天行程 says more than 做完了, and 没做成，网断了 more than 没做成. */
internal fun saysOf(task: WorkTask): String = when {
    task.gist == null || task.needsYou || task.objection != null -> task.line
    task.state == TaskState.DONE -> task.gist
    task.state == TaskState.FAILED -> "${task.line}，${task.gist}"
    else -> task.line
}

/** What is seen in the room, from top to bottom. */
internal fun tell(room: Room?, task: WorkTask, echoes: List<Echo>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Part> {
    val events = room?.events.orEmpty()
    // The last line says what these are doing; the same need not stand above it as well.
    val atWork = task.busy.mapNotNull { it.run }.toSet()
    val carried = filesBySpeech(task, events)
    val told = told(events, echoes)
    val parts = mutableListOf<Part>()
    var day = dayOf(now, zone)
    fun step(event: RoomEvent?) {
        val next = event?.at?.let { dayOf(it, zone) } ?: return
        if (next != day) parts += Part.Day(Words.sayDay(next, dayOf(now, zone)), event.seq)
        day = next
    }
    for (item in room?.feed().orEmpty()) when (item) {
        is RoomItem.Answers -> {
            step(item.answers.firstOrNull())
            parts += Part.Apart(item)
        }
        is RoomItem.Line -> {
            val event = item.event
            val decision = event.decision
            if (event.text == null && decision == null || event.text == Hidden) continue
            if (event.kind == RoomEventKind.STATUS && event.run in atWork) continue
            step(event)
            when {
                decision != null -> parts += Part.Decision(
                    if (decision.answer == DecisionAnswer.ASKED_YOU) null else decision.answer == DecisionAnswer.YES,
                    (told[event.seq] as? Echo.Decided)?.says ?: decidedSays(event), told[event.seq]?.let { echoKey(it.id) } ?: "decided-${event.seq}", told[event.seq]?.id,
                )
                event.kind == RoomEventKind.STATUS -> {
                    val last = parts.lastOrNull()
                    if (last is Part.Did) parts[parts.lastIndex] = Part.Did(last.steps + event) else parts += Part.Did(listOf(event))
                }
                else -> {
                    val before = parts.lastOrNull()
                    // An answer to what stands right above needs no quotation.
                    val heard = event.source?.let { seq -> events.find { it.seq == seq } }?.takeIf { it.text != null && it.batch == null && (before as? Part.Said)?.event?.seq != it.seq }
                    parts += Part.Said(
                        event, carried[event.seq].orEmpty(), told[event.seq]?.id, heard == null && goesOn(before, event),
                        heard?.let { Heard(if (it.byYou) "你" else it.by?.name.orEmpty(), it.by.takeUnless { _ -> it.byYou }, it.text.orEmpty(), "said-${it.seq}") },
                    )
                }
            }
        }
    }
    val blind = task.blind
    if (blind != null && task.running) {
        val names = task.busy.map { it.helper }
        val ready = task.seats.filterNot { seat -> seat.leads || names.any { it.ref == seat.helper.ref } }.map { it.helper }
        parts += Part.Writing(blind.seats, blind.written, names, ready.takeIf { it.size == blind.written }.orEmpty())
    }
    if (!task.running && !task.confidential) {
        val isKnown = events.any { it.text != null && it.text == task.result }
        val rest = task.files.filter { file -> carried.values.none { file in it } }
        if (task.result != null && !isKnown || rest.isNotEmpty()) parts += Part.Outcome(task.result.takeUnless { isKnown }, rest)
        if (task.state != TaskState.DONE || task.objection != null) parts += Part.Decision(if (task.state == TaskState.STOPPED) null else false, saysOf(task), "ending")
    }
    for (echo in echoes) if (echo !in told.values) parts += when (echo) {
        is Echo.Said -> Part.Sent(echo)
        is Echo.Decided -> Part.Decision(echo.ok, echo.says, echoKey(echo.id), echo.id)
    }
    if (task.running && blind == null) {
        val waits = task.approvals.mapNotNull { it.by?.ref }.toSet()
        val busy = task.busy.filterNot { it.helper.ref in waits }
        val count = if (busy.isEmpty()) countIn(task.progress) else null
        if (count != null) parts += Part.Counted(count, task.measure)
        busy.forEach { parts += Part.Working(it) }
        if (task.rethinking && busy.isEmpty()) parts += Part.Working(Busy(kinHelper, task.line, null, null))
        // Nobody but you has said anything yet: whoever was asked alone is at it, otherwise Kin.
        else if ((room != null || echoes.isNotEmpty()) && busy.isEmpty() && count == null && !task.needsYou && events.all { it.byYou && it.decision == null }) {
            val who = task.seats.filterNot { it.leads }.singleOrNull()?.helper ?: kinHelper
            parts += Part.Working(Busy(who, "${who.name} 正在看这件事", null, null))
        }
    }
    // A list with the same key twice would take the whole screen down.
    return parts.distinctBy { it.key }
}

private fun dayOf(at: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

/** The files each speech brought: shown where they were last spoken of, and only there. */
internal fun filesBySpeech(task: WorkTask, events: List<RoomEvent>): Map<Long, List<WorkFile>> {
    val carrier = LinkedHashMap<WorkFile, Long>()
    for (event in events) if (event.batch == null && event.kind == RoomEventKind.SPEECH) for (file in event.files) {
        val known = task.files.find { it.ref == file.ref || it.name == file.name } ?: file
        carrier[known] = event.seq
    }
    return carrier.entries.groupBy({ it.value }) { it.key }
}

private fun decidedSays(event: RoomEvent): String {
    val decision = event.decision ?: return ""
    val verdict = Words.verdictSays(decision)
    val matter = decision.what?.takeIf { decision.byKin && it.length in 2..32 && it.first() in '\u3400'..'\u9fff' }?.removeSuffix("。")
    return if (matter == null) verdict else "$verdict，$matter"
}

private val wants = Regex("^\\S*?\\s*想")
/** 你点头了，可以重启采集服务: the answered card, folded into one line of the record. */
internal fun answeredSays(ok: Boolean, asked: String, forTask: Boolean = false): String {
    if (ok && forTask) return "你点头了，这件事里都可以"
    val matter = asked.replace(wants, "").trim().takeIf { asked.contains('想') && it.length in 2..30 && it.first() in '\u3400'..'\u9fff' }
    return (if (ok) "你点头了" else "你说了不行") + matter?.let { "，${if (ok) "可以" else "先不"}$it" }.orEmpty()
}

/** 已整理 1,210 张，共 3,310 张, in its pieces. */
@Immutable
internal data class Count(val did: String, val done: String, val all: String, val unit: String)

private val counted = Regex("([\\u3400-\\u9fff]{0,6})\\s*(\\d[\\d,]*)\\s*([\\u3400-\\u9fff]?)[\\u3400-\\u9fff]{0,5}，共\\s*(\\d[\\d,]*)\\s*[\\u3400-\\u9fff]{0,2}$")
/** "已整理 1,210 张照片，共 3,310 张" has a number in it that is worth reading large. */
internal fun countIn(progress: String?): Count? = counted.find(progress.orEmpty())?.destructured?.let { (did, done, unit, all) -> Count(did, done, all, unit) }

/** Why nobody can say yes to a request just like that: the card cannot tell what it is about. */
internal enum class Unseen(val says: String) {
    /** It is not told here, as with a private task. */
    HERE("这里看不到它要做什么"),
    /** Nothing has been read yet, and no answer would arrive either. */
    FAR("连上家里的电脑再点头"),
}

/** Null where one can read what a yes would set off. */
internal fun Approval.unseen(link: LinkState): Unseen? = when {
    isTold || command != null || consequence != null -> null
    link == LinkState.ONLINE -> Unseen.HERE
    else -> Unseen.FAR
}

/** The same task with everything left out that must not be read over a shoulder: also when only its room turned out to be private. */
internal fun WorkTask.hushed(): WorkTask = if (confidential) this else copy(
    title = Words.confidential, confidential = true, measure = null, progress = null, result = null, gist = null, files = persistentListOf(),
    approvals = approvals.map { it.copy(text = Words.askSays(it.by, null, null), consequence = null, command = null, mayAllowForTask = false, isTold = false) }.toImmutableList(),
    questions = questions.map { it.copy(text = null) }.toImmutableList(), busy = busy.map { it.copy(says = Words.beside(it.helper.name, "正在做")) }.toImmutableList(),
)

/** Keys for the answers a question itself offers: 甲还是乙, or a plain yes and no. One that offers none is answered in one's own words. */
internal fun choicesIn(question: String?): List<String> {
    val said = question?.trim().orEmpty()
    either.find(said)?.destructured?.let { (one, other) ->
        val first = one.replace(lead, "").trim()
        if (first.isNotEmpty() && other.isNotBlank()) return listOf(first, other.trim())
    }
    return when {
        may.containsMatchIn(said) -> listOf("可以", "先别")
        shall.containsMatchIn(said) -> listOf("好", "先不用")
        else -> emptyList()
    }
}
private val either = Regex("([^，。；：:？?！!]{1,16})[，,]?\\s*还是\\s*([^，。；：:？?！!]{1,16})[？?]?$")
private val lead = Regex("^(?:那么?|所以|请问)?(?:你|您|我们|咱们)?(?:更|比较|是)?(?:想要|想|要|选|用|喜欢|希望)?")
private val may = Regex("(?:可以|行|能)(?:吗|么)[？?]?$|可不可以|行不行")
private val shall = Regex("(?:吗|么)[？?]?$|要不要|需不需要|好不好")

/** What a knot of the threads says: the point, and who says it. */
@Immutable
internal data class Knot(val key: String, val says: String, val note: String?, val by: List<Int>)

private val aside = Regex("^(.+?)\\s*[（(]([^（()）]*)[）)]\\s*$")
private val stanceAgain = Regex("^(?:独见|共识|分歧|一致)\\s*[，,、；;]?\\s*")

internal fun knotOf(claim: Claim, seats: List<Helper>): Knot {
    val whole = aside.find(claim.text)?.destructured
    val main = whole?.component1() ?: claim.text
    val beside = Words.human(whole?.component2().orEmpty().replace(stanceAgain, ""))?.replace(Regex("\\s*/\\s*"), "、")
    val names = Words.inARow(claim.by.map { it.name })
    val who = when (claim.stance) {
        Stance.AGREE -> Words.beside(if (claim.by.size == seats.size && seats.size > 2) Words.howMany(seats.size, "个人") else names, claim.stance.word)
        Stance.DIFFER -> Words.beside(names, claim.stance.word)
        else -> Words.stanceSays(claim)
    }
    val isList = beside != null && '、' in beside && '，' !in beside
    return Knot(claim.ref.raw, main.removeSuffix("。"), if (who == null || beside == null) who ?: beside else who + (if (isList) "：" else "，") + beside,
        claim.by.map { one -> seats.indexOfFirst { it.ref == one.ref } }.filter { it >= 0 })
}

private val toConfirm = Regex("^(?:请|需要?|仍需|还?要|有?待)?(?:进一步|最后)?确认(?:一下)?[：:]?\\s*")
/** 最终重试次数采用 3 次还是 5 次，当前补丁按 3 次实现: what they have left open. */
internal fun openSays(texts: List<String>): String? = texts.mapNotNull { text ->
    val whole = aside.find(text)?.destructured
    listOfNotNull((whole?.component1() ?: text).replace(toConfirm, "").removeSuffix("。").ifBlank { null }, whole?.component2()?.ifBlank { null }).joinToString("，").ifEmpty { null }
}.joinToString("；").ifEmpty { null }

/** The number is read large with a line of its own, so the head need not carry the same one. */
internal fun isCounted(task: WorkTask): Boolean = task.running && task.blind == null && task.busy.isEmpty() && countIn(task.progress) != null

/** What the head of a round of separate answers says. */
internal fun roundSays(round: RoomItem.Answers): String {
    val count = round.answers.size
    val names = round.answers.mapNotNull { it.by?.name }
    return when {
        !round.sealed -> if (count > 1) "同一个问题，各答各的" else Words.beside(names.firstOrNull(), "一个人答的")
        !round.complete -> "还有${Words.howMany(round.seats - count, "个人")}在写，写完一起揭开"
        count > 1 -> "${Words.howMany(count, "个人")}都写完了，谁也没看过谁的"
        else -> Words.beside(names.firstOrNull(), "写完了")
    }
}

/** 都在写, Claude 和 Codex 还在写: before anything can be opened. */
internal fun writingSays(part: Part.Writing): String {
    val left = part.seats - part.written
    return when {
        left <= 0 -> "都写完了"
        left == part.seats -> "都在写，写完一起揭开"
        part.names.size == left -> Words.beside(Words.inARow(part.names.map { it.name }), "还在写，写完一起揭开")
        else -> "还有${Words.howMany(left, "个人")}在写，写完一起揭开"
    }
}

/** Why an answer has no words. */
internal fun RoomEvent.missing(): String? = end?.takeIf { it != AnswerEnd.IN }?.word
