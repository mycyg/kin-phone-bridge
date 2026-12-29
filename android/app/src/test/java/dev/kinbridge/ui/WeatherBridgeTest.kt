package dev.kinbridge.ui

import dev.kinbridge.ui.scene.*
import dev.kinbridge.ui.theme.*
import dev.kinbridge.network.ReplyStream
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class WeatherBridgeTest {
    @Test fun weather35RoundTrips() {
        val names = "晴 多云 阴 阵雨 雷阵雨 雷阵雨伴有冰雹 小雨 小到中雨 中雨 中到大雨 大雨 大到暴雨 暴雨 暴雨到大暴雨 大暴雨 大暴雨到特大暴雨 特大暴雨 冻雨 雨夹雪 阵雪 小雪 小到中雪 中雪 中到大雪 大雪 大到暴雪 暴雪 雾 霾 浮尘 扬沙 沙尘暴 强沙尘暴 雨 雪".split(" ")
        assertEquals(35, names.size)
        assertEquals(WeatherSlug.entries, names.map(::weather35ToSlug))
        assertEquals(names, WeatherSlug.entries.map(::slugToWeather35))
        assertEquals(WeatherSlug.CLEAR, weather35ToSlug(null))
    }

    @Test fun sixScenesEightPhasesAndModes() {
        assertEquals(listOf("蒲公英原野", "樱色微风", "林中溪流", "萤火夏夜", "银杏大道", "冰封的湖"),
            SceneId.entries.map { it.labelZh })
        for (scene in SceneId.entries) {
            assertEquals(scene, sceneFromSlug(scene.slug))
            assertTrue(scene.descriptionZh.isNotBlank())
        }
        assertEquals(listOf("新月", "蛾眉月", "上弦月", "盈凸月", "满月", "亏凸月", "下弦月", "残月"),
            MoonPhaseSlug.entries.map { it.labelZh })
        assertEquals(SurfaceMode.FROSTED, parseSurfaceMode("frosted"))
        assertEquals(SurfaceMode.CLEAR, parseSurfaceMode("unknown"))
        assertEquals(SceneId.SUMMER_1, sceneFromSlug("unknown"))
    }

    @Test fun projectionUsesLocalHourAndRecomputesTheManualSky() {
        val zone = ZoneId.of("UTC")
        val a = OfflineAstronomy.computeAstronomy(0.0, 0.0, zone, Instant.parse("2026-03-20T12:30:00Z").toEpochMilli())
        val live = buildSkyAndMoon(a, zone)
        assertEquals(12.5f, live.localHour, .001f)
        assertEquals(a.sun.altDeg, live.sky.altDeg, .0001)
        assertEquals(live.localHour, live.orbit.liveHour, .001f)
        assertNotNull(live.orbit.sunriseHour)
        assertEquals(a.moonPhase.illuminationPct / 100, live.moon.lit.toDouble(), .0001)
        assertTrue(live.moon.visibility in 0f..1f)
        val night = buildSkyAndMoon(a, zone, 0f)
        assertTrue(night.sky.altDeg < 0)
        assertEquals(0f, night.localHour, .001f)
    }

    @Test fun countdownHandlesIsoMillisecondsExpiredAndInvalid() {
        val now = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli()
        assertNull(formatCountdownZh("bad", now))
        assertEquals("现在", formatCountdownZh("1", now))
        assertEquals("9秒后", formatCountdownZh((now + 9000).toString(), now))
        assertEquals("2分钟后", formatCountdownZh("2026-01-01T00:02:00Z", now))
        val kinds = listOf("review", "daily", "enrichment", "preparation", "contact", "wander")
        val result = computeNextThinkItems(kinds.associateWith { (now + 60000).toString() }, now)
        assertEquals(kinds, result.map { it.kind })
    }

    @Test fun riskGuardsTheActualRequestEvenIfTheCallerAsksForTaskScope() {
        for (tainted in listOf(true, false)) for (risk in listOf(true, false)) {
            val approval = StudioApprovalUi("a", "t", "示例", tainted, risk)
            assertEquals(!tainted && !risk, approval.canAlwaysAllow)
            val scope = approval.answerBody(true, true).str("scope")
            assertEquals(if (tainted || risk) "once" else "task", scope)
            assertEquals("once", approval.answerBody(false, true).str("scope"))
        }
    }

    @Test fun streamKeepsWireTextSeparateFromDisplay() {
        val stream = ReplyStream()
        val suffix = "a".repeat(32)
        assertEquals("开头", stream.accept("""{"delta":"开头@kin-re"}"""))
        val wire = stream.accept("""{"delta":"f:$suffix"}""")
        assertEquals("开头〔私密内容〕", displayText(wire, emptyMap()))
        assertEquals("开头示例", displayText(wire, mapOf("@kin-ref:$suffix" to "示例")))
        assertEquals("开头@kin-ref:$suffix", stream.finish())
    }
}
