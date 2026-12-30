package dev.kinbridge.ui.screens.studio

import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.AnswerEnd
import dev.kinbridge.ui.Approval
import dev.kinbridge.ui.BlindBatch
import dev.kinbridge.ui.Busy
import dev.kinbridge.ui.Claim
import dev.kinbridge.ui.Crew
import dev.kinbridge.ui.CrewMember
import dev.kinbridge.ui.Decision
import dev.kinbridge.ui.DecisionAnswer
import dev.kinbridge.ui.Helper
import dev.kinbridge.ui.Place
import dev.kinbridge.ui.Question
import dev.kinbridge.ui.Quote
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.Room
import dev.kinbridge.ui.RoomEvent
import dev.kinbridge.ui.RoomEventKind
import dev.kinbridge.ui.RoomItem
import dev.kinbridge.ui.Stance
import dev.kinbridge.ui.TaskState
import dev.kinbridge.ui.Tier
import dev.kinbridge.ui.Verbatim
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.WorkFile
import dev.kinbridge.ui.WorkTask
import dev.kinbridge.ui.kinHelper
import java.time.ZoneId
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val zone = ZoneId.of("Asia/Shanghai")
private const val noon = 1_767_067_200_000L
private const val minute = 60_000L
private val claude = Helper(Ref("claude"), "Claude", "C")
private val codex = Helper(Ref("codex"), "Codex", "X")
private val gemini = Helper(Ref("gemini"), "Gemini", "G")
private val patch = WorkFile(Ref("/w/poller.patch"), "poller.patch", Words.fileKind("poller.patch"))
private val report = WorkFile(Ref("/w/report.md"), "report.md", Words.fileKind("report.md"))

private fun said(seq: Long, by: Helper?, text: String?, kind: RoomEventKind = RoomEventKind.SPEECH, at: Long = noon + seq * minute, change: (RoomEvent) -> RoomEvent = { it }) =
    change(RoomEvent(seq = seq, at = at, kind = kind, by = by, byYou = by == null, to = null, text = text, batch = null, seats = null, end = null, run = null, files = persistentListOf(), decision = null, weave = null))
private fun room(vararg events: RoomEvent) = Room(task = Ref("t"), generation = 1, events = events.toList().toImmutableList())
private fun task(state: TaskState = TaskState.RUNNING, change: (WorkTask) -> WorkTask = { it }) = change(WorkTask(ref = Ref("t"), title = "温室", state = state))
private fun keys(parts: List<Part>) = parts.map { it.key }

class StoryTest {
    @Test fun `what a helper is still doing is told once, by the last line`() {
        val task = task { it.copy(busy = persistentListOf(Busy(codex, "Codex 正在验证这个补丁", noon, null, Ref("r2")))) }
        val parts = tell(room(
            said(1, codex, "读了一遍日志", RoomEventKind.STATUS) { it.copy(run = Ref("r1")) },
            said(2, codex, "正在验证这个补丁", RoomEventKind.STATUS) { it.copy(run = Ref("r2")) },
        ), task, emptyList(), noon + 9 * minute, zone)
        assertEquals(listOf("did-1", "working-codex-r2"), keys(parts))
    }

    @Test fun `steps in a row are one part, and a speech ends them`() {
        val parts = tell(room(said(1, codex, "一", RoomEventKind.STATUS), said(2, codex, "二", RoomEventKind.STATUS), said(3, codex, "好了"), said(4, codex, "三", RoomEventKind.STATUS)), task(), emptyList(), noon + 9 * minute, zone)
        assertEquals(listOf(2, null, 1), parts.map { (it as? Part.Did)?.steps?.size })
    }

    @Test fun `another day is named where it begins`() {
        val parts = tell(room(said(1, codex, "昨天说的", at = noon - 24 * 60 * minute), said(2, codex, "今天说的")), task(), emptyList(), noon + 9 * minute, zone)
        assertEquals(listOf("昨天", null, "今天", null), parts.map { (it as? Part.Day)?.says })
    }

    @Test fun `no two parts have the same key, whatever the clocks say`() {
        val twice = task { it.copy(busy = persistentListOf(Busy(codex, "Codex 在写", noon, null, Ref("r1")), Busy(codex, "Codex 在查", noon, null, Ref("r2")), Busy(codex, "Codex 又在查", noon, null, Ref("r2")))) }
        val parts = tell(room(said(1, codex, "昨天", at = noon - 24 * 60 * minute), said(2, codex, "今天"), said(3, codex, "又是昨天", at = noon - 24 * 60 * minute), said(4, codex, "今天")), twice, emptyList(), noon + 9 * minute, zone)
        assertEquals(parts.size, keys(parts).toSet().size)
        assertEquals(2, parts.filterIsInstance<Part.Working>().size)
    }

    @Test fun `a word just said stands there until the room tells of it`() {
        val echo = Echo.Said(1, noon, "先别动\n那台机器", null)
        assertEquals(listOf("echo-1", "working-kin"), keys(tell(room(), task(), listOf(echo), noon, zone)))
        // Then it is the same line: it keeps its place.
        val told = tell(room(said(7, null, "先别动 那台机器")), task(), listOf(echo), noon + minute, zone).first()
        assertEquals("echo-1", told.key)
        assertEquals(7L, (told as Part.Said).event.seq)
        // The same words of an hour ago are not this one.
        assertEquals(listOf("said-7", "echo-1", "working-kin"), keys(tell(room(said(7, null, "先别动那台机器", at = noon - 60 * minute)), task(), listOf(echo), noon + minute, zone)))
    }

    @Test fun `an answer keeps its words when the room tells of it`() {
        val echo = Echo.Decided(1, noon, true, "你点头了，可以重启采集服务", Ref("a"))
        val event = said(3, null, null, RoomEventKind.DECISION) { it.copy(decision = Decision(byKin = false, answer = DecisionAnswer.YES, what = null)) }
        val parts = tell(room(event), task(), listOf(echo), noon + 5 * minute, zone)
        assertEquals(listOf("你点头了，可以重启采集服务"), parts.map { (it as Part.Decision).says })
    }

    @Test fun `every echo stands for one event`() {
        val echoes = listOf(Echo.Decided(1, noon, true, "你点头了，可以重启", Ref("a")), Echo.Decided(2, noon + 1_000, true, "你点头了，可以联网", Ref("b")))
        val event = said(3, null, null, RoomEventKind.DECISION) { it.copy(decision = Decision(byKin = false, answer = DecisionAnswer.YES, what = null)) }
        val parts = tell(room(event), task(), echoes, noon + 5 * minute, zone).map { it as Part.Decision }
        assertEquals(listOf("你点头了，可以重启" to 1L, "你点头了，可以联网" to 2L), parts.map { it.says to it.echo })
        assertEquals(listOf("echo-1", "echo-2"), keys(parts))
    }

    @Test fun `files stand where they were last spoken of, and what nobody brought stands under the end`() {
        val task = task(TaskState.DONE) { it.copy(files = persistentListOf(patch, report), result = "都好了") }
        val events = room(said(1, codex, "写好了") { it.copy(files = persistentListOf(patch)) }, said(2, claude, "看过了") { it.copy(files = persistentListOf(patch)) })
        val parts = tell(events, task, emptyList(), noon + 9 * minute, zone)
        assertEquals(listOf(emptyList<WorkFile>(), listOf(patch)), parts.filterIsInstance<Part.Said>().map { it.files })
        assertEquals(listOf(report), parts.filterIsInstance<Part.Outcome>().single().files)
    }

    @Test fun `a result that somebody has told is not told again`() {
        val task = task(TaskState.DONE) { it.copy(result = "都好了") }
        assertEquals(listOf("said-1"), keys(tell(room(said(1, kinHelper, "都好了")), task, emptyList(), noon + 9 * minute, zone)))
    }

    @Test fun `a finished task says what came of it`() {
        assertEquals("已整理四天行程", saysOf(task(TaskState.DONE) { it.copy(gist = "已整理四天行程") }))
        assertEquals("没做成，网断了", saysOf(task(TaskState.FAILED) { it.copy(gist = "网断了") }))
        assertEquals("停下了", saysOf(task(TaskState.STOPPED) { it.copy(gist = "做了一半") }))
        // Whoever still waits for you comes before what is done.
        val asked = task(TaskState.DONE) { it.copy(gist = "已整理", questions = persistentListOf(Question(Ref("q"), Ref("t"), kinHelper, "发出去吗？", null))) }
        assertEquals("Kin 想问你一件事", saysOf(asked))
    }

    @Test fun `who waits for a nod is not said to be at work`() {
        val approval = Approval(Ref("a"), Ref("t"), codex, "Codex 想重启采集服务", null, null, false)
        val task = task { it.copy(busy = persistentListOf(Busy(codex, "Codex 在等你", noon, null)), approvals = persistentListOf(approval)) }
        assertEquals(emptyList<String>(), keys(tell(room(), task, emptyList(), noon, zone)))
    }

    @Test fun `nobody nods at what cannot be read`() {
        val known = Approval(Ref("a"), Ref("t"), codex, "Codex 想重启采集服务", null, null, false)
        assertNull(known.unseen(LinkState.ONLINE))
        assertNull(known.unseen(LinkState.MAC_OFFLINE))
        // Only the kind of tool is left of it while the computer sleeps.
        val nameless = known.copy(by = null, text = Words.askSays(null, null, "ssh_exec"), isTold = false)
        assertEquals(Unseen.FAR, nameless.unseen(LinkState.MAC_OFFLINE))
        assertEquals(Unseen.HERE, nameless.unseen(LinkState.ONLINE))
        assertNull(nameless.copy(command = Verbatim("systemctl restart poller")).unseen(LinkState.ONLINE))
        assertNull(nameless.copy(consequence = "期间读数会停一下").unseen(LinkState.ONLINE))
        // A private task never tells.
        val hushed = task { it.copy(approvals = persistentListOf(known.copy(command = Verbatim("cat report.pdf")))) }.hushed()
        assertEquals(Unseen.HERE, hushed.approvals.single().unseen(LinkState.ONLINE))
    }

    @Test fun `private words are left out`() {
        val parts = tell(room(said(1, codex, "〔私密内容〕"), said(2, codex, null)), task(), emptyList(), noon, zone)
        assertEquals(emptyList<Part>(), parts)
    }

    @Test fun `a room that turned out to be private gives nothing away`() {
        val approval = Approval(Ref("a"), Ref("t"), codex, "Codex 想读体检报告", "会打开一个文件", Verbatim("cat report.pdf"), true)
        val task = task { it.copy(files = persistentListOf(report), result = "体检报告", progress = "正在读体检报告", approvals = persistentListOf(approval), busy = persistentListOf(Busy(codex, "Codex 正在读体检报告", noon, null))) }.hushed()
        assertFalse("体检" in task.toString() || "report" in task.toString())
        assertEquals("一件私密的事", task.title)
        assertNull(task.approvals.single().command)
    }

    @Test fun `answers still being written are one part for all`() {
        val task = task { it.copy(batches = persistentListOf(BlindBatch(Ref("b"), 3, 1, true)), blind = BlindBatch(Ref("b"), 3, 1, true), busy = persistentListOf(Busy(claude, "Claude 在写", noon, null), Busy(gemini, "Gemini 在写", noon, null))) }
        val part = tell(room(), task, emptyList(), noon, zone).single() as Part.Writing
        assertEquals("Claude 和 Gemini 还在写，写完一起揭开", writingSays(part))
        assertEquals("都在写，写完一起揭开", writingSays(part.copy(written = 0)))
    }

    @Test fun `the head of a round says how far it has come`() {
        fun round(count: Int, seats: Int, sealed: Boolean) = RoomItem.Answers(Ref("b"), seats, sealed, listOf(claude, codex, gemini).take(count).mapIndexed { i, by -> said(i.toLong(), by, null) { it.copy(end = AnswerEnd.IN) } }.toImmutableList(), null)
        assertEquals("三个人都写完了，谁也没看过谁的", roundSays(round(3, 3, true)))
        assertEquals("还有一个人在写，写完一起揭开", roundSays(round(2, 3, true)))
        assertEquals("同一个问题，各答各的", roundSays(round(3, 3, false)))
        assertEquals("Claude 写完了", roundSays(round(1, 1, true)))
    }

    @Test fun `an answered card is told in one line`() {
        assertEquals("你点头了，可以重启采集服务", answeredSays(true, "Codex 想重启采集服务"))
        assertEquals("你说了不行，先不重启采集服务", answeredSays(false, "Codex 想重启采集服务"))
        assertEquals("你点头了，这件事里都可以", answeredSays(true, "Codex 想重启采集服务", forTask = true))
        assertEquals("你点头了", answeredSays(true, "npm install 要联网"))
    }

    @Test fun `a question brings its own answers`() {
        assertEquals(listOf("甲", "乙"), choicesIn("你想要甲还是乙？"))
        assertEquals(listOf("好", "先不用"), choicesIn("需要我把上限条款草拟进回复邮件吗？"))
        assertEquals(listOf("可以", "先别"), choicesIn("我现在重启可以吗？"))
        assertEquals(emptyList<String>(), choicesIn("想几点出发？"))
        assertEquals(emptyList<String>(), choicesIn(null))
    }

    @Test fun `what the app wrote under one's own words is not read back`() {
        assertEquals("把阳台的灯换成定时的", Words.withoutWish("把阳台的灯换成定时的\n\n${Words.apart}"))
        assertEquals("先各答各的", Words.withoutWish("先各答各的"))
    }

    @Test fun `a count worth reading large`() {
        assertEquals(Count("已整理", "1,210", "3,310", "张"), countIn("已整理 1,210 张照片，共 3,310 张"))
        assertEquals(Count("", "3", "8", ""), countIn("3，共 8"))
        assertNull(countIn("正在读日志"))
        assertNull(countIn(null))
    }

    @Test fun `a knot says who says so`() {
        val seats = listOf(claude, codex, gemini)
        fun claim(stance: Stance, text: String, vararg by: Helper) = Claim(Ref("c"), stance, text, by.toList().toImmutableList(), persistentListOf())
        val all = knotOf(claim(Stance.AGREE, "读不到就马上再试，太急了。", claude, codex, gemini), seats)
        assertEquals("读不到就马上再试，太急了", all.says)
        assertEquals("三个人都这么说", all.note)
        assertEquals(listOf(0, 1, 2), all.by)
        assertTrue(knotOf(claim(Stance.DIFFER, "最多试几次（Claude 三次 / Codex 五次）", claude, codex), seats).note!!.endsWith("：Claude 三次、Codex 五次"))
        assertEquals("只有 Gemini 提到", knotOf(claim(Stance.ALONE, "夜里电压会掉（独见）", gemini), seats).note)
    }

    @Test fun `what is left open is said without the asking`() {
        assertEquals("最多试几次，补丁里先写了三次", openSays(listOf("需要确认：最多试几次（补丁里先写了三次）")))
        assertNull(openSays(emptyList()))
    }

    @Test fun `a point lights up the words it stands for, and dims whoever did not say it`() {
        val mine = said(4, claude, "停五次")
        val quoted = Claim(Ref("c"), Stance.AGREE, "停一下", persistentListOf(claude, codex), persistentListOf(Quote(claude, "停五次", 4), Quote(codex, "停三次", null)))
        assertEquals(listOf("停五次"), quotesIn(mine, quoted))
        assertEquals(listOf("停三次"), quotesIn(said(5, codex, "停三次"), quoted))
        assertEquals(emptyList<String>(), quotesIn(said(6, gemini, "换电池"), quoted))
        // Where nothing was quoted, those who said it stay as they are.
        val bare = quoted.copy(quotes = persistentListOf())
        assertNull(quotesIn(mine, bare))
        assertEquals(emptyList<String>(), quotesIn(said(6, gemini, "换电池"), bare))
    }

    @Test fun `until somebody speaks, whoever was asked is at it`() {
        assertEquals(listOf("said-1", "working-kin"), keys(tell(room(said(1, null, "书房怎么这么冷")), task(), emptyList(), noon + 2 * minute, zone)))
        assertEquals(listOf("said-1", "said-2"), keys(tell(room(said(1, null, "书房怎么这么冷"), said(2, kinHelper, "好")), task(), emptyList(), noon + 3 * minute, zone)))
        // A room that has not been read yet says nothing.
        assertEquals(emptyList<String>(), keys(tell(null, task(), emptyList(), noon, zone)))
    }

    @Test fun `the same voice goes on without its name`() {
        fun goesOn(vararg events: RoomEvent) = tell(room(*events), task(), emptyList(), noon + 60 * minute, zone).map { (it as Part.Said).goesOn }
        assertEquals(listOf(false, true, false), goesOn(said(1, codex, "看到了"), said(2, codex, "是电池"), said(3, claude, "我也查到这个")))
        // Not after a long while, and not when it turns to somebody else.
        assertEquals(listOf(false, false), goesOn(said(1, codex, "看到了"), said(20, codex, "补丁写好了")))
        assertEquals(listOf(false, false), goesOn(said(1, codex, "看到了"), said(2, codex, "你怎么看") { it.copy(to = claude) }))
    }

    @Test fun `an answer names the words it answers, unless they stand right above`() {
        val parts = tell(room(
            said(1, claude, "是电池"), said(2, codex, "日志里没有电压") { it.copy(source = 1) }, said(3, gemini, "低温会让它掉电") { it.copy(source = 1, agrees = persistentListOf(codex)) },
        ), task(), emptyList(), noon + 9 * minute, zone).map { it as Part.Said }
        assertEquals(listOf(null, null, Heard("Claude", claude, "是电池", "said-1")), parts.map { it.to })
        assertEquals(listOf(codex), parts.last().event.agrees)
    }

    @Test fun `whoever is lit is asked, in the order in which they stand`() {
        val crew = Crew(persistentListOf(CrewMember(claude, true, Tier.ASK_KIN), CrewMember(codex, true, Tier.ASK_YOU), CrewMember(gemini, false, null)), together = true, apart = true, version = 3)
        val plan = Plan().apply { lit = setOf(gemini.ref, codex.ref, claude.ref) }
        // Whoever is away cannot be asked, and without working together there is nobody to light.
        assertEquals(listOf(claude.ref, codex.ref), plan.taskOf("看看", crew).helpers)
        assertNull(plan.taskOf("看看", crew.copy(together = false)).helpers)
    }

    @Test fun `a new task carries the wish and a name of its own`() {
        val crew = Crew(persistentListOf(CrewMember(claude, true, Tier.ASK_KIN), CrewMember(codex, true, Tier.ASK_YOU), CrewMember(gemini, false, null)), together = true, apart = true, version = 3)
        val plan = Plan()
        val new = plan.taskOf("看看书房为什么总是冷\n尤其是晚上", crew)
        assertEquals("看看书房为什么总是冷", new.name)
        assertEquals("看看书房为什么总是冷\n尤其是晚上", new.task)
        assertNull(new.helpers)
        plan.isApart = true
        assertTrue(plan.taskOf("看看", crew).independent)
        assertEquals("看看书房为什么总是冷", plan.taskOf("看看书房为什么总是冷", crew).task)
        plan.lit = setOf(codex.ref)
        plan.hasCopies = true
        assertEquals("看看书房为什么总是冷", plan.taskOf("看看书房为什么总是冷", crew).task)
        assertEquals(listOf(codex.ref), plan.taskOf("看看", crew).helpers)
        assertFalse(plan.taskOf("看看", crew).apart)
        plan.place = Place(Ref("/home/notes"), "笔记")
        assertTrue(plan.taskOf("看看", crew).apart)
    }
}
