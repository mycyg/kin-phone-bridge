package dev.kinbridge.service

import dev.kinbridge.network.AlertItemDto
import org.junit.Assert.*
import org.junit.Test

class AlertNotificationsTest {
    private fun alert(kind: String, hint: String? = null, tainted: Boolean = false) = AlertItemDto(alertId = "a", kind = kind, titleHint = hint, tainted = tainted)

    @Test fun aLockedScreenSaysThatSomethingHappenedNotWhat() {
        assertEquals("有件事等你点头", AlertNotifications.says(alert("approval", "Codex 想重启温室")))
        assertEquals("有件私密的事做完了", AlertNotifications.says(alert("task_done", tainted = true)))
        assertEquals("有件私密的事做完了", AlertNotifications.says(alert("task_completed", tainted = true)))
        assertEquals("工作室有件私密的事等你点头", AlertNotifications.says(alert("approval", tainted = true)))
        assertNull(AlertNotifications.hint(alert("proactive", "小红花").copy(purpose = "period")))
        assertNull(AlertNotifications.hint(alert("proactive", "小红花").copy(cycleId = "c")))
        assertEquals("有件事想问你", AlertNotifications.says(alert("question")))
        assertEquals("Kin 有话跟你说", AlertNotifications.says(alert("proactive")))
    }

    @Test fun aPeriodIsNeverNamed() {
        for (title in listOf("生理期大概明天来", "姨妈快来了", "周期预告：她的生理期预计 2027-01-04 前后")) assertEquals("日历册里有件事", AlertNotifications.hint(alert("proactive", title)))
        assertEquals("该喝水了", AlertNotifications.hint(alert("proactive", "该喝水了")))
        for (hidden in listOf(alert("approval", "合同", tainted = true), alert("proactive", "@kin-ref:" + "a".repeat(32)), alert("proactive", " "), alert("proactive")))
            assertNull(AlertNotifications.hint(hidden))
    }
}
