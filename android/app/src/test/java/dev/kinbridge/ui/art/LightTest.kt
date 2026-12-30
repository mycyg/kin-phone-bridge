package dev.kinbridge.ui.art

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LightTest {
    /** Nothing runs in it: the tests take the steps themselves. */
    private val still = CoroutineScope(Job().apply { cancel() })

    @Test fun coloursMixAsOnTheCanvasOfThePrototype() {
        val half = mix(Color(0xFF000000), Color(0xFF804020), 0.5f)
        assertEquals(0x40 / 255f, half.red, 0.004f)
        assertEquals(0x20 / 255f, half.green, 0.004f)
        assertEquals(0x10 / 255f, half.blue, 0.004f)
        assertEquals(0.5f, mix(Color.Transparent, Color.White, 0.5f).alpha, 0.004f)
    }

    @Test fun easingKeepsToItsEnds() {
        assertEquals(0f, smooth(-3f), 0f)
        assertEquals(0.5f, smooth(0.5f), 1e-6f)
        assertEquals(1f, smooth(9f), 0f)
        assertEquals(0f, smoothBetween(2f, 4f, 1f), 0f)
        assertEquals(1f, smoothBetween(2f, 4f, 4f), 0f)
    }

    /** Steps that long come when the phone has a lot to do. */
    @Test fun aStiffSpringSurvivesLongFrames() {
        for (frame in listOf(0.008f, 0.016f, 0.033f, 0.12f)) for (pull in listOf(Pull(1300f, 70f), Pull(230f, 29f), Pull(105f, 20.5f))) {
            val chase = Chase(0f, still, near = 0.5f) { }
            chase.to(600f, pull)
            var most = 0f
            repeat(120) {
                chase.step(frame)
                most = maxOf(most, chase.value)
            }
            assertEquals("$pull at $frame", 600f, chase.value, 1f)
            assertTrue("$pull at $frame went to $most", most < 615f)
        }
    }

    @Test fun aNewGoalDoesNotStopTheLight() {
        val chase = Chase(0f, still, near = 0.5f) { }
        val pull = Pull(1300f, 70f)
        var before = 0f
        for (i in 1..30) {
            chase.to(i * 8f, pull)
            chase.step(0.016f)
            assertTrue("step $i", chase.value > before)
            before = chase.value
        }
        assertTrue("it keeps up", 240f - chase.value < 60f)
    }

    @Test fun theCrestSwingsButStaysNearItsValue() {
        for (t in 0..200) for (y in 0..56 step 4) assertTrue(abs(crestOffset(y.toFloat(), t * 0.1f, 1f, 0f)) <= 20f)
        assertFalse(crestOffset(10f, 0f, 1f, 0f) == crestOffset(10f, 1f, 1f, 0f))
    }

    @Test fun aSoftLineNeverOvershootsWhatItTells() {
        val points = listOf(SoftPoint(0f, 0.2f), SoftPoint(3f, 0.2f), SoftPoint(4f, 0.9f), SoftPoint(9f, 0.9f), SoftPoint(10f, 0.1f))
        val line = DayLine(points)
        for (i in 0..200) assertTrue(line.at(i / 200f) in 0.0999f..0.9001f)
        assertEquals("calm stays calm", 0.2f, line.at(0.15f), 1e-4f)
        assertEquals(0.9f, line.at(line.share(6f)), 1e-4f)
        for (point in points) assertEquals(point.value, line.at(line.share(point.hour)), 1e-3f)
    }

    @Test fun aFingerReadsTheNearestMoment() {
        val line = DayLine(listOf(SoftPoint(8f, 0.1f), SoftPoint(12f, 0.5f), SoftPoint(20f, 0.7f)))
        assertEquals(0, line.nearest(0f))
        assertEquals(1, line.nearest(line.share(13f)))
        assertEquals(2, line.nearest(line.share(17f)))
        assertEquals(0f, lineShare(0f, 300f), 0f)
        assertEquals(1f, lineShare(300f, 300f), 0f)
    }

    @Test fun hoursAreWrittenAsOnAClock() {
        assertEquals("00:00", clockWords(0f))
        assertEquals("09:05", clockWords(9f + 5f / 60f))
        assertEquals("23:59", clockWords(24f))
    }

    @Test fun theMoonGrowsAndWanes() {
        assertEquals(1f, moonEdge(0f).halfWidth, 1e-4f)
        assertEquals("a straight edge at the first quarter", 0f, moonEdge(0.25f).halfWidth, 1e-4f)
        assertEquals("round when full", 1f, moonEdge(0.5f).halfWidth, 1e-4f)
        assertTrue("a sickle opens to the left while it grows", moonEdge(0.1f).bulgesRight)
        assertFalse(moonEdge(0.4f).bulgesRight)
        assertFalse(moonEdge(0.9f).bulgesRight)
        assertTrue(moonEdge(0.6f).bulgesRight)
    }

    @Test fun lightFallsAsAStyleSheetWritesIt() {
        val down = lightWay(180f)
        assertEquals(0f, down.x, 1e-4f)
        assertEquals(1f, down.y, 1e-4f)
        val right = lightWay(90f)
        assertEquals(1f, right.x, 1e-4f)
        assertEquals(0f, right.y, 1e-4f)
    }

    @Test fun threadsAreTiedFromTheSideOfTheSun() {
        assertTrue(knotDelay(0, 0, 3, fromLeft = true) < knotDelay(0, 2, 3, fromLeft = true))
        assertTrue(knotDelay(0, 2, 3, fromLeft = false) < knotDelay(0, 0, 3, fromLeft = false))
        assertTrue("every row waits for the one before", tieDelay(2) > tieDelay(1))
        val end = loomTakes(3, 3)
        for (row in 0..2) for (strand in 0..2) assertEquals(1f, drawn(end, knotDelay(row, strand, 3, true), 320f), 0f)
        assertEquals(0f, drawn(0f, tieDelay(0), 100f), 0f)
        assertEquals(1f, overshoot(1f), 1e-6f)
        assertTrue(overshoot(0.8f) > 1f)
    }

    @Test fun aFingerFindsItsStrand() {
        assertEquals(0, strandAt(3f, 3))
        assertEquals(2, strandAt(75f, 3))
        assertNull(strandAt(140f, 3))
        assertNull(strandAt(-2f, 3))
    }
}
