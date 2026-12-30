package dev.kinbridge.ui

import androidx.compose.runtime.Immutable
import java.time.ZoneId
import java.time.Instant

/**
 * Where the light is reckoned for.
 *
 * @property isKnown somebody has said where that is. Otherwise nothing is said of when the sun sets.
 */
@Immutable
internal data class Where(val lat: Double, val lon: Double, val isKnown: Boolean) {
    companion object {
        private const val HALF_WAY_UP = 35.0

        /** A place nobody has told of is the one the clock of this phone belongs to, half way up the north: then the morning is a morning. */
        fun of(lat: Double?, lon: Double?, zone: ZoneId, now: Long): Where {
            if (lat != null && lon != null) return Where(lat, lon, isKnown = true)
            val meridian = zone.rules.getOffset(Instant.ofEpochMilli(now)).totalSeconds / 240.0
            return Where(HALF_WAY_UP, if (meridian > 180) meridian - 360 else meridian, isKnown = false)
        }
        fun of(sky: SkyNow?, zone: ZoneId, now: Long): Where = of(sky?.lat, sky?.lon, zone, now)
    }
}
