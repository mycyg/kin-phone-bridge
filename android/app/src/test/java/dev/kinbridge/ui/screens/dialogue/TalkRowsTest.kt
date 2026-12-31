package dev.kinbridge.ui.screens.dialogue

import dev.kinbridge.ui.ChatTurnUi
import dev.kinbridge.ui.DialogueState
import dev.kinbridge.ui.ShutterTurnUi
import dev.kinbridge.ui.ToolStepStatus
import dev.kinbridge.ui.ToolStepUi
import dev.kinbridge.ui.Verbatim
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.collections.immutable.toImmutableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkRowsTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private fun at(day: Int, hour: Int) = LocalDateTime.of(2026, 12, day, hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun mine(id: String, text: String, day: Int = 30, status: String = "CONFIRMED") = ChatTurnUi(id, "user", text, status, createdAtMs = at(day, 9))
    private fun hers(id: String, text: String, day: Int = 30, status: String = "CONFIRMED", did: String? = null) = ChatTurnUi(id, "assistant", text, status, createdAtMs = at(day, 9), did = did)
    private fun rows(vararg turns: ChatTurnUi, sending: Boolean = false, doing: String? = null, isReached: Boolean = true) =
        rowsOf(DialogueState(messages = turns.toList().toImmutableList(), sending = sending, doing = doing), isReached, zone)

    @Test fun daysPartWhatWasSaid() {
        val rows = rows(mine("a", "早", 29), hers("b", "早呀", 29), mine("c", "在吗"))
        assertEquals(listOf(LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 30)), rows.filterIsInstance<TalkRow.Day>().map { it.date })
        assertTrue(rows.first() is TalkRow.Day)
        assertEquals("day:2026-12-30", rows[3].key)
    }

    @Test fun anAnswerKeepsItsPlaceWhenItIsWrittenDown() {
        val thinks = rows(mine("a", "在吗"), sending = true).last() as TalkRow.Hers
        val writes = rows(mine("a", "在吗"), hers("stream", "在", status = "STREAMING"), sending = true).last() as TalkRow.Hers
        val stands = rows(mine("a", "在吗"), hers("host-7", "在呢")).last() as TalkRow.Hers
        assertEquals(1, setOf(thinks.key, writes.key, stands.key).size)
        assertEquals(listOf(true, true, false), listOf(thinks.isLive, writes.isLive, stands.isLive))
        assertEquals("", thinks.words)
    }

    @Test fun whatSheReachedForStandsBeforeTheAnswer() {
        val rows = rows(mine("a", "温室呢"), sending = true, doing = "她在看温室的记录")
        assertEquals("她在看温室的记录", (rows[2] as TalkRow.Did).says)
        val after = rows(mine("a", "温室呢"), hers("b", "还好", did = "她看了看温室的记录"))
        assertEquals("the line does not come a second time", rows[2].key, after[2].key)
    }

    @Test fun whatDidNotArriveSaysSo() {
        assertEquals(Way.LOST, (rows(mine("a", "在吗", status = "FAILED")).last() as TalkRow.Mine).way)
        assertEquals(Way.ON_ITS_WAY, (rows(mine("a", "在吗", status = "PENDING")).last() as TalkRow.Mine).way)
        assertEquals("while she is about to answer nothing is said", Way.THERE, (rows(mine("a", "在吗", status = "PENDING"), sending = true)[1] as TalkRow.Mine).way)
        assertTrue("nobody thinks where nothing gets through", rows(mine("a", "在吗"), sending = true, isReached = false).last() is TalkRow.Mine)
        assertTrue((rows(mine("a", "在吗"), hers("b", "我", status = "STREAMING_PARTIAL")).last() as TalkRow.Hers).isBroken)
    }

    @Test fun whispersStandApartAndLeaveOneLine() {
        val whispers = whispersOf(listOf(ShutterTurnUi("user", "睡不着")), "", isAnswering = true)
        assertEquals(2, whispers.size)
        assertTrue((whispers.last() as TalkRow.Hers).isLive)
        assertTrue(whispers.all { (it as TalkRow.Said).isWhisper && it.turn == null })
        val rows = rows(mine("a", "晚安"), hers("b", "晚安"), mine("c", "早"))
        val traced = rows.withTraces(listOf(LetGo(5, 3, rows[2].key), LetGo(9, 0, "somewhere else")))
        assertEquals(TalkRow.Cleared("cleared:5", 3), traced[3])
        assertEquals(TalkRow.Cleared("cleared:9", 0), traced.last())
        assertFalse("nothing of what was said is left", traced.any { it is TalkRow.Said && it.isWhisper })
    }

    @Test fun whatComesAlongIsReadAgainAsItWasSent() {
        val page = aPage("雪地里的脚印")
        assertEquals("> 日历册里的「雪地里的脚印」\n\n说说这个", together(page, " "))
        assertEquals(Carried(Origin.PAGE, "雪地里的脚印", "想听后来"), apart(together(page, "想听后来")))
        assertEquals("a plain sentence stays one", null, apart("> 只是引了一句"))
        assertEquals("好", together(null, " 好 "))
        val answer = anAnswer(hers("b", "晚安"), "晚安")
        assertEquals("the request itself names what is answered", "再多说一点", together(answer, ""))
        assertEquals("b", answer.answers?.id)
        assertNull(answer.line)
    }

    @Test fun whatAnotherPageBringsUpIsAMessageByItself() {
        val mood = aThought("你今天心情怎么样，说给我听听。")
        assertEquals("你今天心情怎么样，说给我听听。", together(mood, ""))
        assertNull(apart(together(mood, "")))
        assertEquals("with words of one's own it goes along", Carried(Origin.THOUGHT, "你今天心情怎么样，说给我听听。", "慢慢说"), apart(together(mood, "慢慢说")))
        val thing = aThought("说说这件事：\n「不喝咖啡」")
        assertEquals("不喝咖啡", thing.label)
        assertEquals("说说这件事： 「不喝咖啡」", together(thing, " "))
    }

    @Test fun aLongSentenceIsCutWhereOneBreathes() {
        assertEquals("今天很冷", clip("今天很冷，明天也不会暖和起来", 9))
        assertEquals("一二三四五六…", clip("一二三四五六七八九", 7))
        assertEquals("短", clip(" 短 "))
    }

    @Test fun whileSheSpeaksWholePhrasesFallOut() {
        val said = "早上是晴的，下午会下雨，带把伞，路上慢点。"
        assertEquals("带把伞，路上慢点。", lastOf(said, 14))
        assertEquals("the rest keeps still while she goes on", "带把伞，路上慢点。好", lastOf(said + "好", 14))
        assertEquals("a phrase without a pause is broken off", "…四五六七", lastOf("一二三四五六七", 5))
        assertEquals("好。", lastOf("好。", 14))
    }

    @Test fun onlyWhatComesLaterIsNewAndCounted() {
        val seen = Seen()
        val first = rows(mine("a", "在吗"), hers("b", "在"))
        seen.look(first, isWatched = false)
        assertEquals("what was there from the beginning has been read", 0, seen.unseen)
        assertFalse(seen.isNew(first.last().key))
        val more = rows(mine("a", "在吗"), hers("b", "在"), hers("c", "对了"), hers("d", "还有"))
        repeat(2) { seen.look(more, isWatched = false) }
        assertEquals("the same two are not counted twice", 2, seen.unseen)
        assertTrue(seen.isNew(more.last().key))
        assertFalse("it makes room for itself once", seen.isNew(more.last().key))
        seen.saw()
        assertEquals(0, seen.unseen)
        val older = rows(mine("z", "昨天的话", 29)) + more
        seen.look(older, isWatched = false)
        assertFalse("what was read from before simply stands there", seen.isNew("z"))
        assertEquals(0, seen.unseen)
    }

    @Test fun afterARestNothingIsNew() {
        val seen = Seen()
        seen.look(emptyList(), isWatched = false)
        val first = rows(mine("a", "在吗"), sending = true)
        seen.look(first, isWatched = true)
        assertTrue("the first words of all make room for themselves too", seen.isNew("a"))
        val more = rows(mine("a", "在吗"), hers("b", "在"), mine("c", "早"), hers("d", "早呀"))
        seen.look(more, isWatched = true)
        assertTrue(seen.isNew("c"))
        seen.look(emptyList(), isWatched = false)
        seen.look(more + rows(mine("e", "晚安")).last(), isWatched = true)
        assertFalse("the phone was put away in between", seen.isNew("e"))
    }

    @Test fun singleStepMatchingHeaderSkipsDuplicateSummaryLine() {
        val withDetail = listOf(ToolStepUi("c1", "kin_recall", "想了想湖边的事", ToolStepStatus.DONE, detail = Verbatim("耗时 50 毫秒")))
        assertTrue(repeatsDidHeader("想了想湖边的事", withDetail))
        assertTrue(canExpandDid("想了想湖边的事", withDetail))
        val withoutDetail = listOf(ToolStepUi("c1", "kin_recall", "想了想湖边的事", ToolStepStatus.DONE))
        assertTrue(repeatsDidHeader("想了想湖边的事", withoutDetail))
        assertFalse(canExpandDid("想了想湖边的事", withoutDetail))
        assertFalse(repeatsDidHeader("她想了想湖边的事", withoutDetail))
        assertTrue(canExpandDid("她想了想湖边的事", withoutDetail))
        val multiple = listOf(
            ToolStepUi("c1", "kin_recall", "想了想湖边的事", ToolStepStatus.DONE),
            ToolStepUi("c2", "web_search", "查了查风铃", ToolStepStatus.DONE),
        )
        assertFalse(repeatsDidHeader("已完成 2 步", multiple))
        assertTrue(canExpandDid("已完成 2 步", multiple))
        assertFalse(repeatsDidHeader("她在看温室的记录", emptyList()))
        assertFalse(canExpandDid("她在看温室的记录", emptyList()))
    }
}
