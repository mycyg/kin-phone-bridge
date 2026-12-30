package dev.kinbridge.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class UsageAggregatorTest {
    @Test
    fun aggregatesForegroundIntervalsStripsHyperOsShellAndPrivacyBlacklist() {
        val zone = ZoneId.of("Asia/Shanghai")
        val day = LocalDate.of(2026, 12, 6)
        val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val m = 60_000L

        val events = listOf(
            // Unlock + late-night Bilibili (00:30..01:00 = 30 min)
            RawUsageEvent("android", UsageStatsCollector.EV_KEYGUARD_HIDDEN, dayStart + 30 * m),
            RawUsageEvent("tv.danmaku.bili", UsageStatsCollector.EV_RESUMED, dayStart + 30 * m),
            RawUsageEvent("tv.danmaku.bili", UsageStatsCollector.EV_PAUSED, dayStart + 60 * m),
            // HyperOS Launcher should be excluded
            RawUsageEvent("com.miui.home", UsageStatsCollector.EV_RESUMED, dayStart + 60 * m),
            RawUsageEvent("com.miui.home", UsageStatsCollector.EV_PAUSED, dayStart + 65 * m),
            // Blacklisted bank app (09:00..09:20 = 20 min) must NOT appear in topApps or recent2h
            RawUsageEvent("com.example.bank", UsageStatsCollector.EV_RESUMED, dayStart + 540 * m),
            RawUsageEvent("com.example.bank", UsageStatsCollector.EV_PAUSED, dayStart + 560 * m),
            // WeChat active in recent 2h (10:30..11:00 = 30 min, still foreground at 11:00)
            RawUsageEvent("android", UsageStatsCollector.EV_KEYGUARD_HIDDEN, dayStart + 630 * m),
            RawUsageEvent("com.tencent.mm", UsageStatsCollector.EV_RESUMED, dayStart + 630 * m),
        )

        val nowMs = dayStart + 660 * m // 11:00
        val labels = mapOf(
            "tv.danmaku.bili" to ("哔哩哔哩" to "video"),
            "com.tencent.mm" to ("微信" to "social"),
            "com.example.bank" to ("某银行" to "other"),
        )
        val summary = UsageStatsCollector.aggregateUsageEvents(
            events = events,
            dayStartMs = dayStart,
            nowMs = nowMs,
            today = day,
            zoneId = zone,
            blacklist = setOf("com.example.bank"),
            labelResolver = { pkg -> labels[pkg] ?: (pkg to "other") },
        )

        assertEquals("2026-12-06", summary.date)
        assertEquals(2, summary.unlockCountToday)
        assertEquals(30, summary.lateNightMinutes)
        assertEquals(80, summary.totalScreenTimeMin) // 30 bili + 20 bank + 30 wechat (miui.home excluded)
        assertEquals("微信", summary.currentForegroundApp?.label)
        assertEquals(2, summary.topAppsToday.size)
        assertFalse(summary.topAppsToday.any { it.label == "某银行" })
        assertEquals(1, summary.recent2h.size)
        assertEquals("微信", summary.recent2h.first().label)
    }

    @Test
    fun hidesCurrentForegroundAppWhenItIsBlacklisted() {
        val zone = ZoneId.of("Asia/Shanghai")
        val day = LocalDate.of(2026, 12, 6)
        val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val summary = UsageStatsCollector.aggregateUsageEvents(
            events = listOf(RawUsageEvent("com.example.secret", UsageStatsCollector.EV_RESUMED, dayStart + 600_000L)),
            dayStartMs = dayStart,
            nowMs = dayStart + 900_000L,
            today = day,
            zoneId = zone,
            blacklist = setOf("com.example.secret"),
            labelResolver = { it to "other" },
        )
        assertNull(summary.currentForegroundApp)
        assertEquals(0, summary.topAppsToday.size)
    }

    @Test fun localFiveAmEndsLateNightAcrossBothClockChanges() {
        val zone = ZoneId.of("America/New_York")
        for ((date, minutes) in listOf("2026-03-08" to 240, "2026-11-01" to 360)) {
            val day = LocalDate.parse(date)
            val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val now = day.atTime(7, 0).atZone(zone).toInstant().toEpochMilli()
            val summary = UsageStatsCollector.aggregateUsageEvents(
                listOf(RawUsageEvent("example.app", UsageStatsCollector.EV_RESUMED, start)),
                start, now, day, zone, emptySet()) { it to "other" }
            assertEquals(date, minutes, summary.lateNightMinutes)
        }
    }
}
