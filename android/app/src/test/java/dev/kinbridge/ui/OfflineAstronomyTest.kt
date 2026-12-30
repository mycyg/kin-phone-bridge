package dev.kinbridge.ui.scene

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The places are round numbers near the middle of each zone, not anybody's address. Expected times
 * come from the sunrise equation with the declination and the equation of time of that date.
 */
class OfflineAstronomyTest {

    private class Place(val lat: Double, val lon: Double, val zone: ZoneId)

    private val equator = Place(0.0, 0.0, ZoneOffset.UTC)
    private val newYork = Place(40.0, -74.0, ZoneId.of("America/New_York"))
    private val oslo = Place(60.0, 10.0, ZoneId.of("Europe/Oslo"))
    private val arctic = Place(78.22, 15.63, ZoneId.of("Europe/Oslo"))
    private val auckland = Place(-37.0, 175.0, ZoneId.of("Pacific/Auckland"))

    // ---- Sunrise and sunset ------------------------------------------------------------------------

    @Test
    fun equinoxOnTheEquator() {
        val day = at(equator, "2024-03-20T12:00:00Z")
        assertNear("2024-03-20T06:04:00Z", day.sunriseMs)
        assertNear("2024-03-20T18:11:00Z", day.sunsetMs)
        assertEquals(LocalDate.of(2024, 3, 20), day.date)
    }

    @Test
    fun midsummerInNewYork() {
        val day = at(newYork, "2024-06-20T16:00:00Z")
        assertNear("2024-06-20T09:27:00Z", day.sunriseMs)
        assertNear("2024-06-21T00:28:00Z", day.sunsetMs)
        assertEquals("the local day, not the UTC one", LocalDate.of(2024, 6, 20), day.date)
    }

    @Test
    fun midwinterInNewYork() {
        val day = at(newYork, "2024-12-21T17:00:00Z")
        assertNear("2024-12-21T12:14:00Z", day.sunriseMs)
        assertNear("2024-12-21T21:34:00Z", day.sunsetMs)
    }

    @Test
    fun midsummerInOslo() {
        val day = at(oslo, "2024-06-21T10:00:00Z")
        assertNear("2024-06-21T01:56:00Z", day.sunriseMs)
        assertNear("2024-06-21T20:48:00Z", day.sunsetMs)
        assertFalse(day.isPolarDay)
    }

    @Test
    fun midsummerInAucklandIsInDecember() {
        val day = at(auckland, "2024-12-21T00:00:00Z")
        assertEquals(LocalDate.of(2024, 12, 21), day.date)
        assertNear("2024-12-20T16:57:00Z", day.sunriseMs)
        assertNear("2024-12-21T07:39:00Z", day.sunsetMs)
    }

    @Test
    fun noonStandsInTheNorthFromAuckland() {
        // Azimuth is measured from due south, so a sun in the north is half a turn away.
        val south = OfflineAstronomy.sunAt(ms("2024-12-21T00:18:00Z"), auckland.lat, auckland.lon)
        assertTrue("azimuth ${south.azDeg}", abs(south.azDeg) > 170.0)
        assertTrue("compass ${south.compassDeg}", south.compassDeg < 10.0 || south.compassDeg > 350.0)
        assertEquals(90.0 - (37.0 - 23.44), south.altDeg, 0.3)

        val north = OfflineAstronomy.sunAt(ms("2024-06-20T16:58:00Z"), newYork.lat, newYork.lon)
        assertEquals(180.0, north.compassDeg, 5.0)
        assertEquals(90.0 - (40.0 - 23.44), north.altDeg, 0.3)
    }

    @Test
    fun everyEventLiesExactlyAtItsAltitudeAndInsideItsDay() {
        for (place in listOf(equator, newYork, oslo, auckland, arctic)) {
            val counts = IntArray(6)
            var date = LocalDate.of(2024, 1, 5)
            while (date.year == 2024) {
                val start = date.atStartOfDay(place.zone).toInstant().toEpochMilli()
                val end = date.plusDays(1).atStartOfDay(place.zone).toInstant().toEpochMilli()
                val day = OfflineAstronomy.computeAstronomy(place.lat, place.lon, place.zone, start + 3_600_000L)
                assertEquals(date, day.date)

                val sun = { t: Long -> OfflineAstronomy.sunAt(t, place.lat, place.lon).altDeg }
                val moon = { t: Long -> OfflineAstronomy.moonAt(t, place.lat, place.lon).altDeg }
                assertCrossing(day.sunriseMs, start, end, -0.833, true, sun)
                assertCrossing(day.sunsetMs, start, end, -0.833, false, sun)
                assertCrossing(day.civilDawnMs, start, end, -6.0, true, sun)
                assertCrossing(day.civilDuskMs, start, end, -6.0, false, sun)
                assertCrossing(day.moonriseMs, start, end, 0.133, true, moon)
                assertCrossing(day.moonsetMs, start, end, 0.133, false, moon)
                listOf(day.sunriseMs, day.sunsetMs, day.civilDawnMs, day.civilDuskMs, day.moonriseMs, day.moonsetMs)
                    .forEachIndexed { index, event -> if (event != null) counts[index]++ }
                date = date.plusDays(11)
            }
            if (place != arctic) {
                assertTrue("$place: ${counts.toList()}", counts.all { it >= 24 })
            }
        }
    }

    @Test
    fun anOrdinaryDayRunsInOrder() {
        val day = at(newYork, "2024-06-20T16:00:00Z")
        val morning = day.goldenMorning!!
        val evening = day.goldenEvening!!
        assertEquals(day.sunriseMs, morning.startMs)
        assertEquals(day.sunsetMs, evening.endMs)
        val inOrder = listOf(
            day.civilDawnMs!!, day.sunriseMs!!, morning.endMs, evening.startMs, day.sunsetMs!!, day.civilDuskMs!!,
        )
        assertEquals(inOrder.sorted(), inOrder)
        assertEquals(6.0, OfflineAstronomy.sunAt(morning.endMs, newYork.lat, newYork.lon).altDeg, 0.001)
        assertEquals(6.0, OfflineAstronomy.sunAt(evening.startMs, newYork.lat, newYork.lon).altDeg, 0.001)

        assertTrue(day.isSunUp)
        assertFalse("high noon is not golden", day.isGoldenHour)
        val golden = (morning.startMs + morning.endMs) / 2L
        assertTrue(golden in morning)
        val then = OfflineAstronomy.computeAstronomy(newYork.lat, newYork.lon, newYork.zone, golden)
        assertTrue(then.isGoldenHour)
    }

    @Test
    fun daysOfTwentyThreeAndTwentyFiveHoursKeepTheirSunrise() {
        for (noon in listOf("2024-03-10T17:00:00Z", "2024-11-03T17:00:00Z")) {
            val day = at(newYork, noon)
            val rise = Instant.ofEpochMilli(day.sunriseMs!!).atZone(newYork.zone)
            val set = Instant.ofEpochMilli(day.sunsetMs!!).atZone(newYork.zone)
            assertEquals(day.date, rise.toLocalDate())
            assertEquals(day.date, set.toLocalDate())
            assertTrue(rise.isBefore(set))
        }
    }

    // ---- The far north -----------------------------------------------------------------------------

    @Test
    fun polarDay() {
        val day = at(arctic, "2024-06-21T10:00:00Z")
        assertTrue(day.isPolarDay)
        assertFalse(day.isPolarNight)
        assertNull(day.sunriseMs)
        assertNull(day.sunsetMs)
        assertNull(day.civilDawnMs)
        assertNull(day.civilDuskMs)
        assertNull("even at midnight the sun is too high for it", day.goldenMorning)
        assertNull(day.goldenEvening)
        assertTrue(day.isSunUp)
        assertFalse("it does not get dark", day.moonVisibleTonight)
    }

    @Test
    fun polarNight() {
        val day = at(arctic, "2024-12-21T11:00:00Z")
        assertTrue(day.isPolarNight)
        assertFalse(day.isPolarDay)
        assertNull(day.sunriseMs)
        assertNull(day.sunsetMs)
        assertNull("the sun stays below -6 even at noon", day.civilDawnMs)
        assertNull(day.civilDuskMs)
        assertNull(day.goldenMorning)
        assertNull(day.goldenEvening)
        assertFalse(day.isSunUp)
    }

    @Test
    fun aFullMoonInPolarNightNeverSets() {
        val day = at(arctic, "2024-12-15T11:00:00Z")
        assertTrue(day.isPolarNight)
        assertTrue(day.isMoonUp)
        assertNull(day.moonriseMs)
        assertNull(day.moonsetMs)
        assertTrue(day.moonVisibleTonight)
    }

    @Test
    fun aLowSunIsGoldenFromRiseToSet() {
        val day = at(arctic, "2024-02-28T11:00:00Z")
        val morning = day.goldenMorning!!
        val evening = day.goldenEvening!!
        assertEquals(day.sunriseMs, morning.startMs)
        assertEquals("both meet at the highest point", morning.endMs, evening.startMs)
        assertEquals(day.sunsetMs, evening.endMs)
    }

    @Test
    fun theFirstSunAfterPolarNightIsNotMissed() {
        // The sun shows itself for longer every day; on the first it is only up for minutes.
        for (dayOfMonth in 8..22) {
            val date = LocalDate.of(2024, 2, dayOfMonth)
            val start = date.atStartOfDay(arctic.zone).toInstant().toEpochMilli()
            val highest = (0 until 24 * 60).maxOf { minute ->
                OfflineAstronomy.sunAt(start + minute * 60_000L, arctic.lat, arctic.lon).altDeg
            }
            val day = OfflineAstronomy.computeAstronomy(arctic.lat, arctic.lon, arctic.zone, start)
            assertTrue("$date: $highest", highest.isFinite())
            if (highest > -0.833) {
                assertNotNull("$date: up to $highest", day.sunriseMs)
                assertNotNull("$date: up to $highest", day.sunsetMs)
                assertFalse(day.isPolarNight)
            } else if (highest < -0.834) {
                assertNull("$date: up to $highest", day.sunriseMs)
                assertTrue(day.isPolarNight)
            }
        }
    }

    // ---- The moon ----------------------------------------------------------------------------------

    @Test
    fun knownPhases() {
        val new = OfflineAstronomy.moonPhase(ms("2024-01-11T11:57:00Z"))
        assertEquals(MoonPhaseSlug.NEW, new.slug)
        assertTrue("${new.illuminationPct}", new.illuminationPct < 1.0)
        assertEquals(0, new.illuminationStep5)

        val firstQuarter = OfflineAstronomy.moonPhase(ms("2024-01-18T03:53:00Z"))
        assertEquals(MoonPhaseSlug.FIRST_QUARTER, firstQuarter.slug)
        assertEquals(50.0, firstQuarter.illuminationPct, 4.0)

        val full = OfflineAstronomy.moonPhase(ms("2024-01-25T17:54:00Z"))
        assertEquals(MoonPhaseSlug.FULL, full.slug)
        assertTrue("${full.illuminationPct}", full.illuminationPct > 99.0)
        assertEquals(100, full.illuminationStep5)

        val lastQuarter = OfflineAstronomy.moonPhase(ms("2024-02-02T23:18:00Z"))
        assertEquals(MoonPhaseSlug.LAST_QUARTER, lastQuarter.slug)
        assertEquals(50.0, lastQuarter.illuminationPct, 4.0)
    }

    @Test
    fun aMonthPassesThroughAllEightPhasesInOrder() {
        val start = ms("2024-01-11T12:00:00Z")
        val seen = ArrayList<MoonPhaseSlug>()
        for (hour in 0..30 * 24) {
            val phase = OfflineAstronomy.moonPhase(start + hour * 3_600_000L)
            if (seen.lastOrNull() != phase.slug) seen.add(phase.slug)

            assertTrue(phase.phase in 0.0..1.0)
            assertTrue(phase.illuminationPct in 0.0..100.0)
            assertEquals(0, phase.illuminationStep5 % 5)
            assertTrue(abs(phase.illuminationStep5 - phase.illuminationPct) <= 2.5 + 1e-9)
        }
        assertEquals(MoonPhaseSlug.entries.toSet(), seen.toSet())
        assertEquals("each follows the one before it", MoonPhaseSlug.entries, seen.take(8))
    }

    @Test
    fun onOneDayInTheMonthTheMoonDoesNotRise() {
        val start = ms("2024-01-01T12:00:00Z")
        val without = (0 until 30).count { day ->
            val now = start + day * 86_400_000L
            OfflineAstronomy.computeAstronomy(40.0, 0.0, ZoneOffset.UTC, now).moonriseMs == null
        }
        assertTrue("$without days without a moonrise", without in 1..2)
    }

    @Test
    fun theHalfMoonIsTurnedRoundInTheSouth() {
        // First quarter, about when it stands highest. Positive is towards the left.
        val evening = ms("2024-01-18T18:00:00Z")
        assertTrue(sin(OfflineAstronomy.moonLean(evening, 40.0, 0.0)) < -0.5)
        assertTrue(sin(OfflineAstronomy.moonLean(evening, -37.0, 0.0)) > 0.5)
    }

    @Test
    fun aFullMoonIsVisibleTonightAndANewMoonIsNot() {
        assertTrue(at(equator, "2024-01-25T12:00:00Z").moonVisibleTonight)
        assertTrue("and once the night has begun", at(equator, "2024-01-25T22:00:00Z").moonVisibleTonight)
        assertFalse(at(equator, "2024-01-11T12:00:00Z").moonVisibleTonight)
        assertTrue(at(auckland, "2024-01-25T00:00:00Z").moonVisibleTonight)
    }

    // ---- What is asked -----------------------------------------------------------------------------

    @Test
    fun withoutAPlaceItIsTheNeutralOne() {
        val now = ms("2024-03-20T12:00:00Z")
        val neutral = OfflineAstronomy.computeAstronomy(nowMs = now)
        assertEquals(OfflineAstronomy.computeAstronomy(0.0, 0.0, ZoneOffset.UTC, now), neutral)
    }

    @Test(expected = IllegalArgumentException::class)
    fun aLatitudeBeyondThePoleIsRefused() {
        OfflineAstronomy.computeAstronomy(90.5, 0.0, ZoneOffset.UTC, 0L)
    }

    // ---- Helpers -----------------------------------------------------------------------------------

    @Test
    fun c1PhaseNamesAndBriefOverlapBeforeSunrise() {
        assertEquals(
            listOf("new", "waxing_crescent", "first_quarter", "waxing_gibbous",
                "full", "waning_gibbous", "last_quarter", "waning_crescent"),
            MoonPhaseSlug.entries.map { it.slug },
        )
        val place = Place(59.91, 10.75, oslo.zone)
        val morning = at(place, "2025-02-24T06:28:00Z")
        assertTrue(morning.sunriseMs!! - morning.moonriseMs!! in 240001L..299999L)
        for (hour in listOf("00", "12", "22")) {
            assertTrue(at(place, "2025-02-23T${hour}:00:00Z").moonVisibleTonight)
        }
    }

    @Test
    fun aSunsetOnlyDayIncludesMoonriseAfterMidnight() {
        val pole = Place(90.0, 0.0, ZoneOffset.UTC)
        val day = at(pole, "2026-09-25T12:00:00Z")
        assertNull(day.sunriseMs)
        assertNull(day.moonriseMs)
        assertTrue(day.sunsetMs!! > day.nowMs)
        assertTrue(day.moonVisibleTonight)
    }

    private fun ms(utc: String): Long = Instant.parse(utc).toEpochMilli()

    private fun at(place: Place, utc: String): AstronomySnapshot =
        OfflineAstronomy.computeAstronomy(place.lat, place.lon, place.zone, ms(utc))

    /** Within five minutes: the series is good to a few. */
    private fun assertNear(expectedUtc: String, actualMs: Long?) {
        assertNotNull("expected something near $expectedUtc", actualMs)
        val off = abs(actualMs!! - ms(expectedUtc)) / 60_000.0
        assertTrue("$off minutes from $expectedUtc: ${Instant.ofEpochMilli(actualMs)}", off <= 5.0)
    }

    private fun assertCrossing(
        atMs: Long?,
        startMs: Long,
        endMs: Long,
        heightDeg: Double,
        isRising: Boolean,
        altitude: (Long) -> Double,
    ) {
        if (atMs == null) return
        assertTrue(atMs in startMs..endMs)
        assertEquals(heightDeg, altitude(atMs), 0.001)
        val before = altitude(atMs - 1_000L)
        val after = altitude(atMs + 1_000L)
        assertEquals("direction at ${Instant.ofEpochMilli(atMs)}", isRising, after > before)
    }
}
