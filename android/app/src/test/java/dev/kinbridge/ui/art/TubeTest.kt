package dev.kinbridge.ui.art

import dev.kinbridge.ui.scene.OfflineAstronomy
import dev.kinbridge.ui.scene.SceneId
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TubeTest {
    private val zone = ZoneId.of("Asia/Tokyo")
    private val plan = TubePlan(width = 340f, height = 72f)
    private val day = tubeDayOf(
        OfflineAstronomy.computeAstronomy(35.68, 139.69, zone, LocalDate.of(2026, 12, 30).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()),
        SceneId.WINTER_1, null, zone,
    )

    @Test fun aMinuteAndItsPlaceAreTheSame() {
        for (minute in 0..1439 step 37) assertEquals(minute.toFloat(), plan.minuteAt(plan.x(minute.toFloat())), 0.02f)
        assertEquals(0f, plan.minuteAt(-50f), 0f)
        assertEquals(1439f, plan.minuteAt(900f), 0f)
    }

    @Test fun theSunStandsAboveTheGroundByDayOnly() {
        assertTrue(plan.y(day.sunHeightAt(12f * 60f)) < plan.ground)
        assertTrue(plan.y(day.sunHeightAt(2f * 60f)) > plan.ground)
        assertEquals(day.sunHeights.first(), day.sunHeightAt(-20f), 0.001f)
        assertEquals(day.sunHeights.last(), day.sunHeightAt(2000f), 0.05f)
    }

    @Test fun riseAndSetAreThoseOfTokyo() {
        assertEquals(6.85f, day.sunrise!!, 0.05f)
        assertEquals(16.6f, day.sunset!!, 0.05f)
    }

    @Test fun dropsThatWouldTouchHangAboveEachOther() {
        assertArrayEquals(intArrayOf(0, 0, 0), lanesFor(floatArrayOf(10f, 40f, 80f), 19f))
        assertArrayEquals(intArrayOf(0, 1, 2), lanesFor(floatArrayOf(10f, 14f, 18f), 19f))
        assertArrayEquals(intArrayOf(0, 1, 0), lanesFor(floatArrayOf(10f, 20f, 30f), 19f))
        assertEquals("a fourth takes the line that is free the longest", 0, lanesFor(floatArrayOf(10f, 12f, 14f, 16f), 19f).last())
        assertEquals(0, lanesFor(FloatArray(0), 19f).size)
    }

    @Test fun marksGiveWayInTheOrderOfTheirImportance() {
        assertArrayEquals(booleanArrayOf(true, true, true), marksWithRoom(listOf(100f, 240f, 170f), 56f))
        assertArrayEquals(booleanArrayOf(true, true, false), marksWithRoom(listOf(100f, 240f, 130f), 56f))
        assertArrayEquals(booleanArrayOf(true, false, true), marksWithRoom(listOf(100f, null, 200f), 56f))
    }

    @Test fun dropsAreMovedByQuartersOfAnHour() {
        assertEquals(9 * 60 + 15, DropPool.nearestStep(9 * 60 + 12f))
        assertEquals(0, DropPool.nearestStep(-40f))
        assertEquals(23 * 60 + 45, DropPool.nearestStep(1439f))
    }

    @Test fun onlyWhatIsStillToComeCanBeMoved() {
        assertTrue(TubeDrop("a", 600, "浇花", DropKind.YOURS).canMove)
        assertFalse(TubeDrop("a", 600, "浇花", DropKind.YOURS, isDone = true).canMove)
        assertFalse(TubeDrop("a", 600, "写了日记", DropKind.HERS).canMove)
        assertFalse(TubeDrop("a", 600, "生日", DropKind.YOURS, isFixed = true).canMove)
    }

    @Test fun aStretchOfTimeHasOneUnit() {
        assertEquals("1 分钟", spanWords(0f))
        assertEquals("25 分钟", spanWords(25f / 60f))
        assertEquals("1 小时", spanWords(1.2f))
        assertEquals("3 小时", spanWords(2.6f))
    }

    @Test fun theSkyIsToldInOneSentence() {
        assertEquals("太阳出来了", skyWords((day.sunrise!! * 60f).toInt(), day))
        assertEquals("太阳落下去了", skyWords((day.sunset!! * 60f).toInt(), day))
        assertTrue(skyWords(4 * 60, day).startsWith("离天亮还有"))
        assertTrue(skyWords(13 * 60, day).startsWith("离天黑还有"))
        assertTrue(skyWords(22 * 60, day).startsWith("天黑了"))
    }
}
