package dev.kinbridge.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PatternEngineTest {
    @Test
    fun wavePatternHitsLowAtZeroAndHighAtHalfPeriod() {
        val spec = PatternSpec(type = "wave", high = 80, low = 20, periodMs = 4000, durationSec = 30)
        assertEquals(20, PatternEngine.evaluate(spec, elapsedMs = 0L, cap = 100))
        assertEquals(80, PatternEngine.evaluate(spec, elapsedMs = 2000L, cap = 100))
        assertEquals(50, PatternEngine.evaluate(spec, elapsedMs = 1000L, cap = 100))
    }

    @Test
    fun pulseAndClimbRespectSafetyCapAndDurationAutoZero() {
        val pulse = PatternSpec(type = "pulse", high = 90, low = 10, periodMs = 2000, durationSec = 10)
        assertEquals(40, PatternEngine.evaluate(pulse, elapsedMs = 200L, cap = 40))
        assertEquals(10, PatternEngine.evaluate(pulse, elapsedMs = 1200L, cap = 40))
        assertNull(PatternEngine.evaluate(pulse, elapsedMs = 10_000L, cap = 40))

        val climb = PatternSpec(type = "climb", high = 100, low = 0, periodMs = 10_000, durationSec = null)
        assertEquals(50, PatternEngine.evaluate(climb, elapsedMs = 5000L, cap = 100))
    }
}
