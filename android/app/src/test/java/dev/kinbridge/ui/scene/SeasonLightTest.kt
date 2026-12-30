package dev.kinbridge.ui.scene

import dev.kinbridge.ui.theme.Season
import dev.kinbridge.ui.theme.buildSkyAndMoon
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeasonLightTest {
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val december = LocalDate.of(2026, 12, 30)

    private fun day(date: LocalDate, zone: ZoneId, lat: Double, lon: Double, hour: Int = 12): AstronomySnapshot =
        OfflineAstronomy.computeAstronomy(lat, lon, zone, date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli())

    @Test fun everyPlaceHasItsGoodDayAndTheSouthTurnsTheYearRound() {
        assertEquals(LocalDate.of(2026, 5, 29), SeasonLight.goodDay(Season.SPRING, 2026, 43.0))
        assertEquals(LocalDate.of(2026, 7, 10), SeasonLight.goodDay(Season.SUMMER, 2026, 43.0))
        assertEquals(LocalDate.of(2026, 11, 1), SeasonLight.goodDay(Season.AUTUMN, 2026, 43.0))
        assertEquals(LocalDate.of(2026, 1, 10), SeasonLight.goodDay(Season.WINTER, 2026, 43.0))
        assertEquals(1, SeasonLight.goodDay(Season.SUMMER, 2026, -33.0).monthValue)
        assertEquals(7, SeasonLight.goodDay(Season.WINTER, 2026, -33.0).monthValue)
    }

    @Test fun riseNoonAndSetFallOnEachOther() {
        val here = SunHours(rise = 7.0, set = 16.0)
        val there = SunHours(rise = 4.0, set = 19.0)
        assertEquals(4.0, SeasonLight.hourThere(7.0, here, there), 1e-9)
        assertEquals(11.5, SeasonLight.hourThere(11.5, here, there), 1e-9)
        assertEquals(19.0, SeasonLight.hourThere(16.0, here, there), 1e-9)
        // The middle of the long night is the middle of the short one.
        assertEquals(23.5, SeasonLight.hourThere(23.5, here, there), 1e-9)
    }

    @Test fun theHoursRunOnWithoutAStep() {
        val here = SunHours(rise = 7.1, set = 16.1)
        val there = SunHours(rise = 4.0, set = 19.2)
        var before = SeasonLight.hourThere(7.1, here, there)
        for (step in 1..1439) {
            val now = SeasonLight.hourThere((7.1 + step / 60.0) % 24.0, here, there)
            assertTrue("at step $step", now > before && now - before < 0.05)
            before = now
        }
    }

    @Test fun aSunThatSetsAfterMidnightStillHasADay() {
        assertEquals(20.5, SunHours(rise = 4.0, set = 0.5).length, 1e-9)
    }

    @Test fun inDecemberTheSummerWoodHasTheSunOfJuly() {
        val here = day(december, tokyo, 43.06, 141.35)
        val july = day(LocalDate.of(2026, 7, 10), tokyo, 43.06, 141.35)
        val light = SeasonLight.of(Season.SUMMER, here, tokyo)
        assertNotNull(light)
        val noon = buildSkyAndMoon(here, tokyo, 11.6f)
        assertTrue("winter noon is low", noon.sky.altDeg < 26.0)
        assertTrue("summer noon is high", noon.litBy(light).sky.altDeg > july.sun.altDeg - 4.0)
    }

    @Test fun nightStaysNight() {
        val here = day(december, tokyo, 43.06, 141.35)
        val light = SeasonLight.of(Season.SUMMER, here, tokyo)
        for (hour in listOf(0f, 3f, 5.5f, 18f, 21f, 23.5f)) {
            val real = buildSkyAndMoon(here, tokyo, hour)
            assertTrue("$hour", real.sky.altDeg < 0.0)
            assertTrue("$hour", real.litBy(light).sky.altDeg <= real.sky.altDeg + 1e-6)
        }
    }

    @Test fun moonAndTimesStayReal() {
        val here = day(december, tokyo, 43.06, 141.35)
        val real = buildSkyAndMoon(here, tokyo, 15f)
        val lit = real.litBy(SeasonLight.of(Season.SUMMER, here, tokyo))
        assertEquals(real.moon, lit.moon)
        assertEquals(real.orbit, lit.orbit)
        assertEquals(real.localHour, lit.localHour, 0f)
        assertEquals(real.sky.moonAltDeg, lit.sky.moonAltDeg, 0.0)
    }

    @Test fun whereTheSunDoesNotRiseNothingIsChanged() {
        val far = day(december, ZoneId.of("Europe/Oslo"), 78.2, 15.6)
        assertNull(SeasonLight.of(Season.SUMMER, far, ZoneId.of("Europe/Oslo")))
        val sky = buildSkyAndMoon(far, ZoneId.of("Europe/Oslo"))
        assertEquals(sky, sky.litBy(null))
    }
}
