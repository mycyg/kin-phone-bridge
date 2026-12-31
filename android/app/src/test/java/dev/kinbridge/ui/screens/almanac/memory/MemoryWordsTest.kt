package dev.kinbridge.ui.screens.almanac.memory

import dev.kinbridge.ui.Fixtures
import dev.kinbridge.ui.Fixtures.now
import dev.kinbridge.ui.parseTopics
import dev.kinbridge.ui.parseFound
import java.time.ZoneOffset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import dev.kinbridge.ui.Ref
import dev.kinbridge.ui.WeChatState
import dev.kinbridge.ui.TidyItem
import dev.kinbridge.ui.TidyReason
import dev.kinbridge.ui.TidyUp
import dev.kinbridge.ui.Topic
import dev.kinbridge.ui.theme.keepLastLine
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryWordsTest {
    @Test fun recentPillsKeepLongTitlesAndSkipAttachments() {
        val rows = Json.parseToJsonElement("""{"topics":[{"title":"[图片]"},{"title":"[文件] /tmp/sample"},
            {"title":"/synthetic/sample"}, {"title":"旧话题","count":99,"updated_at":"2025-01-01T00:00:00Z"},
            {"title":"温室里的植物在雨季怎样补光","count":1,"updated_at":"2025-01-02T00:00:00Z"}]}""").jsonObject.parseTopics(ZoneOffset.UTC)
        assertEquals(2, rows.size)
        val words = recentTopics(rows, now)
        assertEquals(listOf("温室里的植物在雨季怎样补光", "旧话题"), words.map { it.topic.title })
    }

    @Test fun recentMemoriesKeepServerOrderAndOnlyHideQuietRowsOutsideSearch() {
        val rows = Json.parseToJsonElement("""{"memories":[{"text":"纸鹤","at":10},{"text":"树叶","at":30,"quiet":true},
            {"text":"花盆","at":20}]}""").jsonObject.parseFound(ZoneOffset.UTC)
        assertEquals(listOf("纸鹤", "花盆"), recentMemories(rows).map { it.text })
        assertEquals(listOf("纸鹤", "树叶", "花盆"), rows.map { it.text })
    }

    private fun lit(text: String, query: String) = litRanges(text, query).map { text.substring(it) }

    @Test fun theLightLiesUnderWhatWasLookedFor() {
        assertEquals(listOf("温室"), lit("把温室的门关上", "温室"))
        assertEquals("the longest shared pieces", listOf("温室", "传感器"), lit("温室里的传感器又丢数了", "温室传感器"))
        assertEquals(listOf("Living", "glass"), lit("Living in glass", "living glass"))
        assertEquals("words that say nothing stay dark", emptyList<String>(), lit("这个没有什么", "那个什么时候"))
        assertEquals(emptyList<String>(), lit("别的事", ""))
        val ranges = litRanges("雨雨雨雨", "雨雨")
        assertEquals(listOf(0..1, 2..3), ranges)
    }

    @Test fun theLightKeepsItsPlaceWhereTheEndIsHeldTogether() {
        val text = "出门的时候总是记得带上那把深绿色的雨伞"
        val set = keepLastLine(text)
        val ranges = rangesIn(set, text, litRanges(text, "雨伞"))
        assertEquals("雨伞", set.substring(ranges.single()).filter { it != '\u2060' })
        assertEquals(listOf(0..1), rangesIn("温室", "温室", listOf(0..1)))
    }

    @Test fun aNameIsLookedForInItsPartsToo() {
        assertEquals(listOf("温室", "传感器"), partsOf("温室与传感器"))
        assertTrue(partsOf("温室").isEmpty())
        assertTrue(partsOf("雨和伞").isEmpty())
    }

    @Test fun topicsWeighWhatTheyAreWorth() {
        val words = weighed(listOf(Topic(Ref("a"), "少", 1, now - 30L * 86_400_000), Topic(Ref("b"), "多", 9, now), Topic(Ref("c"), "中", 5, null)), now)
        assertEquals(listOf("多", "中", "少"), words.map { it.topic.title })
        assertEquals(listOf(1f, 0.5f, 0f), words.map { it.often })
        assertEquals(listOf(1f, 0f, 0f), words.map { it.near })
        assertEquals("all alike", 0.5f, weighed(listOf(Topic(Ref("a"), "一", null, null)), now).single().often)
        assertTrue(weighed(emptyList(), now).isEmpty())
    }

    @Test fun whatLeavesKeepsItsPlaceUntilItIsGone() {
        assertEquals(listOf("a", "b", "c"), orderWhileLeaving(listOf("a", "b", "c"), listOf("a", "c")))
        assertEquals(listOf("a", "b", "c"), orderWhileLeaving(listOf("a", "b", "c"), listOf("b", "c")))
        assertEquals("all at once", setOf("a", "b", "x"), orderWhileLeaving(listOf("a", "b"), listOf("x")).toSet())
        assertEquals("what comes back is where it was", listOf("a", "b"), orderWhileLeaving(listOf("a", "b"), listOf("a", "b")))
    }

    @Test fun theNightPutsTogetherWhatIsAlike() {
        val plan = TidyUp(
            48, persistentListOf(TidyItem(Ref("1"), "上个月的停水通知", TidyReason.EXPIRED), TidyItem(Ref("2"), "出门遇雨带深绿色的伞", TidyReason.ALIKE), TidyItem(Ref("3"), "喜欢喝乌龙茶", TidyReason.SAME)),
            persistentListOf("雨天出门总带那把深绿色的伞"),
        )
        val changes = plan.changes()
        assertEquals(3, changes.size)
        assertEquals(listOf("出门遇雨带深绿色的伞"), changes.first().before)
        assertEquals("雨天出门总带那把深绿色的伞", changes.first().after)
        assertEquals(listOf("已过期", "内容重复"), changes.drop(1).map { it.why })
        assertTrue(TidyUp(3, persistentListOf(), persistentListOf()).changes().isEmpty())
    }

    @Test fun storiesHaveKnotsWithTheirDayOnce() {
        val memory = Fixtures.read("memories-events", "wechat-archive-events", "wechat-archive-event").memory
        val knots = memory.threads.first().knots(now)
        assertEquals(KnotKind.STEP, knots.first().kind)
        assertEquals("昨天", knots.first().lead)
        assertEquals(listOf("已约定", "等待中"), knots.mapNotNull { it.lead }.drop(1))
        assertNull(knots.filter { it.kind == KnotKind.STEP }.drop(1).firstOrNull()?.lead)
        val event = memory.wechat.first { it.notes.isNotEmpty() }
        assertEquals(1, event.knots(now).count { it.lead == "已约定" })
        for (state in WeChatState.entries) {
            val row = event.copy(state = state)
            assertEquals(state != WeChatState.AWAY, row.fits(null))
            assertTrue(row.fits(state))
        }
    }

    @Test fun aProgramsWordsAreToldToAPerson() {
        assertEquals("优先部署这个补丁", told("优先部署 poller.patch"))
        assertEquals("Maya 确认告警阈值为 4.5°C", told("Maya 确认告警阈值为 4.5°C"))
        assertNull(told(""))
    }

    @Test fun itSaysWhereItWasSaid() {
        val turns = Fixtures.read("elsewhere").memory.elsewhere
        assertEquals("今天 09:56，她在微信里说", turns.first().saidWhere(now))
        assertEquals("昨天到今天", spanOf(now - 86_400_000L, now, now))
        assertEquals("今天", spanOf(now, now, now))
        assertEquals("", spanOf(null, null, now))
        assertEquals("说说这件事：「温室」", aboutThis("温室。"))
        assertEquals(38 + "说说这件事：「…」".length, aboutThis("一".repeat(90)).length)
        val machine = Regex("""\d{4}-\d\d-\d\d|_|[{}\[\]]|null""")
        for (memory in Fixtures.read("recall").memory.found) assertFalse(memory.whence(now), machine.containsMatchIn(memory.whence(now)))
    }
}
