package dev.kinbridge.ui.art

import dev.kinbridge.ui.scene.OfflineAstronomy
import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.theme.WeatherCatalog
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The band of the day against the numbers the prototype paints it with. */
class DaySkyTest {
    private val zone = ZoneId.of("Asia/Tokyo")

    private fun sky(scene: SceneId, date: LocalDate, weather: String = "clear"): DaySky {
        val noon = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        return daySkyOf(scene, OfflineAstronomy.computeAstronomy(43.06, 141.35, zone, noon), zone, WeatherCatalog.weatherOf(weather))
    }

    private fun near(expected: List<Int>, argb: Int, what: String) {
        val found = listOf(argb shr 16 and 255, argb shr 8 and 255, argb and 255)
        assertTrue("$what: $found instead of $expected", found.zip(expected).all { (a, b) -> abs(a - b) <= 5 })
    }

    @Test fun aWinterDayHasTheColoursOfThePrototype() {
        val day = sky(SceneId.WINTER_1, LocalDate.of(2026, 12, 30))
        near(listOf(99, 190, 230), day.top[24], "noon overhead")
        near(listOf(207, 226, 237), day.low[24], "noon at the horizon")
        near(listOf(11, 16, 39), day.top[4], "night overhead")
        near(listOf(47, 70, 120), day.low[4], "night at the horizon")
        near(listOf(74, 143, 206), day.top[15], "morning overhead")
        near(listOf(218, 206, 207), day.low[15], "morning at the horizon")
    }

    @Test fun aSummerDayIsTheGreenLightOfTheWood() {
        val day = sky(SceneId.SUMMER_1, LocalDate.of(2027, 7, 10))
        near(listOf(189, 218, 201), day.top[24], "noon overhead")
        near(listOf(161, 185, 158), day.low[24], "noon at the horizon")
        near(listOf(22, 42, 61), day.top[4], "night overhead")
        near(listOf(32, 64, 86), day.low[4], "night at the horizon")
    }

    @Test fun noNightIsBlack() {
        for (scene in SceneId.entries) for (weather in listOf("clear", "heavy-snow", "rain", "fog")) {
            val day = sky(scene, LocalDate.of(2026, 12, 30), weather)
            for (i in listOf(0, 4, 46, 48)) {
                val blue = day.low[i] and 255
                assertTrue("$scene $weather column $i", blue > 34)
            }
        }
    }

    @Test fun starsBelongToTheNight() {
        val day = sky(SceneId.WINTER_1, LocalDate.of(2026, 12, 30))
        assertEquals(SkyColumns, day.starlight.size)
        assertTrue(day.starlightAt(4f / 48f) > 0.9f)
        assertEquals(0f, day.starlightAt(0.5f), 0.001f)
        assertEquals(day.starlight.first(), day.starlightAt(-1f), 0f)
        assertEquals(day.starlight.last(), day.starlightAt(2f), 0f)
    }
}
