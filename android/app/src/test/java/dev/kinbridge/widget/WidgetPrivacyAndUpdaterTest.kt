package dev.kinbridge.widget

import dev.kinbridge.ui.theme.WeatherSlug
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.time.ZoneId

class WidgetPrivacyAndUpdaterTest {
    private val now = Instant.parse("2026-03-20T12:00:00Z").toEpochMilli()
    private fun snapshot(p: String? = null, a: String? = null, c: String? = null, s: String? = null) =
        buildWidgetSnapshot(p, a, c, s, "summer-1", now, null, null, ZoneId.of("UTC"))

    @Test fun filtersCompleteAndBrokenReferences() {
        val privateRef = "@kin-ref:" + "a".repeat(32)
        assertTrue(WidgetPrivacyFilter.containsSensitiveRef("前缀$privateRef"))
        assertTrue(WidgetPrivacyFilter.containsSensitiveRef("@kin-ref:"))
        assertFalse(WidgetPrivacyFilter.containsSensitiveRef(null))
        assertEquals("有一项任务等待确认", WidgetPrivacyFilter.redactStudioTitle(privateRef, false))
        assertEquals("有一项任务等待确认", WidgetPrivacyFilter.redactStudioTitle(" ", false))
        assertEquals("工作室有一项私密任务等待确认", WidgetPrivacyFilter.redactStudioTitle(privateRef, true))
        assertEquals("工作室有一项私密任务等待确认", WidgetPrivacyFilter.redactStudioTitle("示例", true))
        assertEquals("隐藏", WidgetPrivacyFilter.redactText("示例", true, "隐藏"))
        assertEquals("公开", WidgetPrivacyFilter.redactText("公开", false, "隐藏"))
    }

    @Test fun snapshotUsesNextFutureReminderAndHighestPriorityApproval() {
        val result = snapshot(
            """{"mood":{"feeling":"轻快","valence":0.7},"thought":"看云","heartbeat":{"nextReviewAt":${now + 60000}}}""",
            """{"location":{"city":"示例城"},"weather":{"now":{"weather35":"小雪","tempC":2},"warnings":["降温"]}}""",
            """[{"reminders":[{"title":"过期","at":${now - 1}},
               {"title":"晚些","at":${now + 30000}},{"title":"完成","done":true,"at":${now + 1}},
               {"title":"散步","at":${now + 5000}},{"title":"阅读","at":${now + 10000}}]}]""",
            """{"work":[{"id":"a","state":"running","workers":[{},{}],"asks":[{"id":"1","summary":"整理","priority":1}]},
               {"id":"b","pending_approvals":[{"id":"2","summary":"检查","priority":5}]},{"state":"done"}]}""")
        assertEquals("轻快", result.feeling)
        assertEquals("看云", result.latestThought)
        assertEquals("回顾 · 1分钟后", result.nextThink)
        assertEquals("示例城", result.city)
        assertEquals(WeatherSlug.LIGHT_SNOW, result.weatherSlug)
        assertEquals("2°", result.temperature)
        assertTrue(result.hasWarning)
        assertEquals("散步", result.nextReminder)
        assertEquals(2, result.activeTasks)
        assertEquals(2, result.workerCount)
        assertEquals(2, result.pendingAsks)
        assertEquals("检查", result.approvalSummary)
        assertEquals("b", result.taskId)
        assertTrue(result.sunUp)
        assertTrue(result.sunrise.startsWith("06:"))
        assertTrue(result.sunset.startsWith("18:"))
        assertTrue(result.moonPhase.isNotBlank())
    }

    @Test fun nextReminderCanBeOnAnotherDayInTheCachedWeek() {
        val result = snapshot(c = """{"days":[{"date":"2026-03-19","reminders":["昨天"]},
            {"date":"2026-03-20","reminders":[{"title":"过期","at":${now - 1}}]},
            {"date":"2026-03-22","reminders":[{"title":"后来","at":${now + 172800000}}]},
            {"date":"2026-03-21","reminders":[{"title":"阅读","at":${now + 90000000}},
                {"title":"已做","done":true,"at":${now + 85000000}},{"title":"散步","at":${now + 86400000}},
                {"title":"晚些","at":${now + 88000000}}]}]}""")
        assertEquals("散步", result.nextReminder)
    }

    @Test fun nestedPrivateFieldsDoNotReachAnyWidget() {
        for (flag in listOf(""""ephemeral":true""", """"shutter":true""", """"mode":"shutter"""")) {
            val top = snapshot("""{$flag,"feeling":"标记甲","thought":"标记乙"}""",
                """{$flag,"city":"标记丙"}""", """{$flag,"reminders":[{"title":"标记丁"}]}""",
                """{$flag,"tasks":[{"id":"标记戊","title":"标记己"}]}""")
            val nested = snapshot("""{"mood":{$flag,"feeling":"标记甲"},"thought":{$flag,"text":"标记乙"}}""",
                """{"location":{$flag,"city":"标记丙"}}""", """{"reminders":[{$flag,"title":"标记丁"}]}""",
                """{"tasks":[{$flag,"id":"标记戊","title":"标记己"}],"approvals":[{$flag,"summary":"标记庚"}]}""")
            assertFalse(top.toString().contains("标记"))
            assertFalse(nested.toString().contains("标记"))
        }
        val result = snapshot(
            """{"mood":{"tainted":true,"feeling":"隐藏甲"},"thought":{"tainted":true,"text":"隐藏乙"}}""",
            """{"city":"隐藏丙@kin-ref:","weather35":"@kin-ref:abc"}""",
            """{"reminders":[{"tainted":true,"title":"隐藏丁"}]}""",
            """[{"id":"隐藏戊","title":"隐藏己","tainted":true,"asks":[{"summary":"隐藏庚"}]}]""")
        assertFalse(result.toString().contains("隐藏"))
        assertFalse(result.toString().contains("@kin-ref:"))
        assertEquals(1, result.pendingAsks)
        assertNull(result.taskId)
        assertEquals("工作室有一项私密任务等待确认", result.approvalSummary)
    }

    @Test fun privateTaskProtectsSeparateApprovalAndMalformedSnapshotsStayUsable() {
        val result = snapshot(
            """{"thought":"@kin-ref:","feeling":"@kin-ref:abcd"}""", "bad",
            """{"reminders":[{"title":"@kin-ref:"}]}""",
            """{"tasks":[{"id":"b","title":"公开任务"},{"id":"a","tainted":true}],"pendingApprovals":[{"taskId":"a","summary":"私密摘要"}]}""")
        assertFalse(result.toString().contains("@kin-ref:"))
        assertFalse(result.toString().contains("私密摘要"))
        assertEquals(1, result.pendingAsks)
        assertNull(result.taskId)
        assertEquals("工作室有一项私密任务等待确认", result.approvalSummary)
        assertEquals(0, snapshot().activeTasks)
        assertTrue(snapshot().moonPhase.isNotBlank())
    }

    @Test fun refreshReadsCachedSectionsAndPublishesTheSelectedWeather() = runTest {
        val cache = mutableMapOf(
            "ambient" to """{"location":{"city":"示例城","lat":0,"lon":179},"weather35":"小雪"}""",
            "presence" to """{"thought":"样例"}""",
            "calendar7d" to """{"reminders":[{"title":"散步","at":${now + 1000}}]}""",
            "studioActive" to """{"tasks":[{"id":"t","title":"示例任务"}]}""",
        )
        val reads = mutableListOf<String>()
        suspend fun refresh(follow: Boolean) = WidgetUpdater.refreshFrom(
            { reads.add(it); cache[it] }, "winter-1", followLocation = follow, followWeather = follow,
            manualWeatherSlug = "storm_rain", nowMs = now, zoneId = ZoneId.of("UTC"))
        val live = refresh(true)
        assertEquals(cache.keys, reads.toSet())
        assertEquals(live, WidgetUpdater.latest.value)
        assertEquals("winter-1", live.sceneSlug)
        assertEquals("样例", live.latestThought)
        assertEquals("散步", live.nextReminder)
        assertEquals("t", live.taskId)
        assertEquals(WeatherSlug.LIGHT_SNOW, live.weatherSlug)
        assertFalse(live.sunUp)
        cache["presence"] = """{"thought":"新样例"}"""
        val manual = refresh(false)
        assertEquals("新样例", manual.latestThought)
        assertEquals(WeatherSlug.STORM_RAIN, manual.weatherSlug)
        assertEquals("暴雨", manual.weather35)
        assertTrue(manual.sunUp)
        assertEquals(manual, WidgetUpdater.latest.value)
    }
}
