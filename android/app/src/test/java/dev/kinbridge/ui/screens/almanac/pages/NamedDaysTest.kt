package dev.kinbridge.ui.screens.almanac.pages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class NamedDaysTest {
    @Test fun theYearAheadHasFiveDaysWithAName() {
        val days = namedDays(LocalDate.of(2026, 12, 30))
        assertEquals(listOf("春节", "春分", "夏至", "中秋", "冬至"), days.map { it.name })
        assertEquals(listOf("2027-02-06", "2027-03-21", "2027-06-21", "2027-09-15", "2027-12-22"), days.map { it.date.toString() })
        assertEquals(38, days.first().ahead)
        assertTrue(days.all { it.ahead in 1..YearAhead })
    }

    @Test fun daysAreLongInSummerAndShortInWinter() {
        val north = 49.3
        val longest = daylightOn(LocalDate.of(2027, 6, 21), north)
        val shortest = daylightOn(LocalDate.of(2026, 12, 21), north)
        assertEquals(16.2, longest, 0.3)
        assertEquals(8.2, shortest, 0.3)
        assertEquals("below the equator it is the other way round", longest, daylightOn(LocalDate.of(2026, 12, 21), -north), 0.3)
        assertEquals(24.0, daylightOn(LocalDate.of(2027, 6, 21), 80.0), 0.01)
        assertEquals(0.0, daylightOn(LocalDate.of(2026, 12, 21), 80.0), 0.01)
    }

    @Test fun whatIsSoNowIsAmongTheChoices() {
        assertEquals("2 小时", gapsWith(120).first { it.first == 120 }.second)
        val odd = gapsWith(200)
        assertEquals(odd.sortedBy { it.first }, odd)
        assertTrue(odd.any { it.first == 200 && it.second.isNotBlank() })
        assertEquals(gapsWith(null), gapsWith(0))
    }
}
