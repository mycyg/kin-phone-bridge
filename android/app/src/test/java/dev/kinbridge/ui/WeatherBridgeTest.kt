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
        val names = listOf(
            "晴" to WeatherSlug.CLEAR, "多云" to WeatherSlug.PARTLY_CLOUDY, "阴" to WeatherSlug.OVERCAST,
            "阵雨" to WeatherSlug.SHOWERS, "雷阵雨" to WeatherSlug.THUNDERSTORM,
            "雷阵雨伴有冰雹" to WeatherSlug.THUNDERSTORM_HAIL,
            "小雨" to WeatherSlug.LIGHT_RAIN, "小到中雨" to WeatherSlug.LIGHT_TO_MODERATE_RAIN,
            "中雨" to WeatherSlug.MODERATE_RAIN, "中到大雨" to WeatherSlug.MODERATE_TO_HEAVY_RAIN,
            "大雨" to WeatherSlug.HEAVY_RAIN, "大到暴雨" to WeatherSlug.HEAVY_TO_STORM_RAIN,
            "暴雨" to WeatherSlug.STORM_RAIN, "暴雨到大暴雨" to WeatherSlug.STORM_TO_SEVERE_RAIN,
            "大暴雨" to WeatherSlug.SEVERE_STORM_RAIN, "大暴雨到特大暴雨" to WeatherSlug.SEVERE_TO_EXTREME_RAIN,
            "特大暴雨" to WeatherSlug.EXTREME_STORM_RAIN, "冻雨" to WeatherSlug.FREEZING_RAIN,
            "雨夹雪" to WeatherSlug.SLEET, "阵雪" to WeatherSlug.SNOW_SHOWERS,
            "小雪" to WeatherSlug.LIGHT_SNOW, "小到中雪" to WeatherSlug.LIGHT_TO_MODERATE_SNOW,
            "中雪" to WeatherSlug.MODERATE_SNOW, "中到大雪" to WeatherSlug.MODERATE_TO_HEAVY_SNOW,
            "大雪" to WeatherSlug.HEAVY_SNOW, "大到暴雪" to WeatherSlug.HEAVY_TO_BLIZZARD,
            "暴雪" to WeatherSlug.BLIZZARD, "雾" to WeatherSlug.FOG, "霾" to WeatherSlug.HAZE,
            "浮尘" to WeatherSlug.FLOATING_DUST, "扬沙" to WeatherSlug.BLOWING_SAND,
            "沙尘暴" to WeatherSlug.SANDSTORM, "强沙尘暴" to WeatherSlug.SEVERE_SANDSTORM,
            "雨" to WeatherSlug.RAIN, "雪" to WeatherSlug.SNOW,
        )
        assertEquals(35, names.size)
        for ((name, slug) in names) {
            assertEquals(slug, weather35ToSlug(name))
            assertEquals(name, slugToWeather35(slug))
        }
        assertEquals(WeatherSlug.CLEAR, weather35ToSlug(null))
    }

    @Test fun sixScenesEightPhasesAndModes() {
        assertEquals(listOf("蒲公英小径", "春风花野", "林间清溪", "白桦林道", "银杏长廊", "雪湖灯火"),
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
        val east = ZoneId.of("Asia/Shanghai")
        val nextDay = OfflineAstronomy.computeAstronomy(31.2, 121.5, east, Instant.parse("2026-03-20T18:30:00Z").toEpochMilli())
        assertEquals("2026-03-21", nextDay.date.toString())
        val early = buildSkyAndMoon(nextDay, east)
        assertEquals(2.5f, early.localHour, .001f)
        assertTrue(early.sky.altDeg < 0)
        val noon = buildSkyAndMoon(nextDay, east, 12f)
        assertEquals(12f, noon.localHour, .001f)
        assertTrue(noon.sky.altDeg > 0)
    }

    @Test fun countdownHandlesIsoMillisecondsExpiredAndInvalid() {
        val now = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli()
        assertNull(formatCountdownZh("bad", now))
        assertEquals("马上", formatCountdownZh("1", now))
        assertEquals("马上", formatCountdownZh((now + 9000).toString(), now))
        assertEquals("2 分钟后", formatCountdownZh("2026-01-01T00:02:00Z", now))
        val kinds = listOf("review", "daily", "enrichment", "preparation", "contact", "wander")
        val result = computeNextThinkItems(kinds.associateWith { (now + 60000).toString() }, now)
        assertEquals(kinds, result.map { it.kind })
    }

    @Test fun riskGuardsTheActualRequestEvenIfTheCallerAsksForTaskScope() {
        for (tainted in listOf(true, false)) for (risk in listOf(true, false)) {
            val approval = StudioApprovalUi("a", "t", "示例", tainted, risk)
            assertEquals(!tainted && !risk, approval.canAlwaysAllow)
            for (allow in listOf(true, false)) {
                val body = approval.answerBody(allow, true)
                assertEquals("t", body.str("id"))
                assertEquals("a", body.str("approvalId"))
                assertEquals(allow.toString(), body.str("allow"))
                assertEquals(if (!allow || tainted || risk) "once" else "task", body.str("scope"))
            }
        }
    }

    @Test fun streamKeepsWireTextSeparateFromDisplay() {
        val stream = ReplyStream()
        val suffix = "a".repeat(32)
        assertEquals("开头", stream.accept("""{"delta":"开头@kin-re"}"""))
        val wire = stream.accept("""{"delta":"f:$suffix"}""")
        assertEquals("开头〔私密内容〕", displayText(wire, emptyMap()))
        assertEquals("开头示例", displayText(wire, mapOf("@kin-ref:$suffix" to "示例")))
        stream.accept("""{"type":"done","text":""}""")
        assertEquals("开头@kin-ref:$suffix", stream.finish())
    }
}
