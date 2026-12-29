package dev.kinbridge.widget

import dev.kinbridge.ui.theme.WeatherSlug
import org.junit.Assert.*
import org.junit.Test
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
            """[{"reminders":[{"title":"过期","at":${now - 1}},{"title":"散步","at":${now + 5000}}]}]""",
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
            {"date":"2026-03-21","reminders":[{"title":"散步","at":${now + 86400000}}]}]}""")
        assertEquals("散步", result.nextReminder)
    }

    @Test fun nestedPrivateFieldsDoNotReachAnyWidget() {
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
        assertEquals(0, snapshot().activeTasks)
        assertTrue(snapshot().moonPhase.isNotBlank())
    }
}
