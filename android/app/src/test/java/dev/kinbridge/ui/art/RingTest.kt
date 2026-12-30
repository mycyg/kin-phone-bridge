package dev.kinbridge.ui.art

import dev.kinbridge.ui.theme.LivingGlassColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RingTest {
    @Test fun midnightIsBelowAndTheDayRunsClockwise() {
        assertEquals(0f, minuteAt(0f, 10f), 0.01f)
        assertEquals(360f, minuteAt(-10f, 0f), 0.01f)
        assertEquals(720f, minuteAt(0f, -10f), 0.01f)
        assertEquals(1080f, minuteAt(10f, 0f), 0.01f)
    }

    @Test fun theLightRestsEveryFiveMinutesAndOnMarks() {
        val marks = listOf(HourMark(9.1f, "a", "浇花"), HourMark(9.3f, "b", "电话"))
        assertEquals(600f, restingMinute(601.9f, emptyList()), 0.01f)
        assertEquals(605f, restingMinute(603f, emptyList()), 0.01f)
        assertEquals(9.1f * 60f, restingMinute(538f, marks), 0.01f)
        assertEquals(9.3f * 60f, restingMinute(567f, marks), 0.01f)
        assertEquals(575f, restingMinute(574f, marks), 0.01f)
    }

    @Test fun theDayNeverEndsPastMidnight() {
        assertEquals(1439f, restingMinute(1439.9f, emptyList()), 0.01f)
        assertEquals(0f, restingMinute(0.4f, emptyList()), 0.01f)
    }

    @Test fun aRoundBeginsAtTheTop() {
        assertEquals(1f, dayAt(0f, -10f, 28), 0.001f)
        assertEquals(8f, dayAt(10f, 0f, 28), 0.001f)
        assertEquals(15f, dayAt(0f, 10f, 28), 0.001f)
        assertEquals(0f, turnOf(1f, 28), 0.001f)
        assertEquals(180f, turnOf(15f, 28), 0.001f)
        assertEquals("the first day of the next round", 360f, turnOf(29f, 28), 0.001f)
    }

    @Test fun fingerAndLightMeanTheSameDay() {
        for (length in listOf(21, 28, 35, 90)) for (day in 1..length) {
            val angle = turnOf(day.toFloat(), length) / 180f * PI.toFloat()
            assertEquals(day.toFloat(), dayAt(sin(angle) * 40f, -cos(angle) * 40f, length).let { if (day == 1 && it > length) it - length else it }, 0.01f)
        }
    }

    @Test fun garnetIsNoWarningAndDimmerAtNight() {
        for (colors in listOf(LivingGlassColors.Spring, LivingGlassColors.Summer, LivingGlassColors.Autumn, LivingGlassColors.Winter)) {
            val byDay = garnet(colors, 1f)
            val atNight = garnet(colors, 0f)
            assertTrue("red leads", byDay.red > byDay.green && byDay.red > byDay.blue)
            assertTrue("but not alone", byDay.green > 0.42f)
            assertTrue(atNight.red < byDay.red && atNight.green < byDay.green)
        }
    }
}
