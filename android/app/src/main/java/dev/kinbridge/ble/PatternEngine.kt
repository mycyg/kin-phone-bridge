package dev.kinbridge.ble

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Pure local waveform evaluator driven at 250ms ticks on the phone so patterns stay smooth
 * even during brief mobile network jitter and auto-zero cleanly when durationSec expires.
 */
object PatternEngine {
    /**
     * Evaluates the target intensity for [spec] at [elapsedMs].
     * Returns `null` once [PatternSpec.durationSec] has expired (caller should zero channel & clear pattern).
     */
    fun evaluate(spec: PatternSpec, elapsedMs: Long, cap: Int = 100): Int? {
        val safeElapsed = elapsedMs.coerceAtLeast(0L)
        val duration = spec.durationSec
        if (duration != null && safeElapsed >= duration * 1000L) {
            return null
        }
        val high = spec.high.coerceIn(0, cap.coerceIn(0, 100))
        val low = spec.low.coerceIn(0, high)
        val period = spec.periodMs.coerceIn(500, 60_000).toDouble()
        val phase = (safeElapsed.toDouble() / period) % 1.0

        val raw = when (spec.type) {
            "wave" -> low + (high - low) * (0.5 - 0.5 * cos(2.0 * PI * phase))
            "pulse" -> if (phase < 0.5) high.toDouble() else low.toDouble()
            "climb" -> low + (high - low) * phase
            else -> low.toDouble()
        }
        return raw.roundToInt().coerceIn(0, high)
    }
}
