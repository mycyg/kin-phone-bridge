package dev.kinbridge.ui.scene

import dev.kinbridge.ui.theme.ScreenPos
import dev.kinbridge.ui.theme.Season
import dev.kinbridge.ui.theme.SkyProjection
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.cos
import kotlin.math.sin

private const val HourMs = 3_600_000.0

/** When the sun is up, in hours of the local day. It may set after midnight. */
internal data class SunHours(val rise: Double, val set: Double) {
    val length: Double get() = (set - rise + 24.0) % 24.0
}

/**
 * Each place is lit as on a good day of its own season. Whoever chooses the summer wood in December
 * keeps day and night as the clock outside has them; how high the sun climbs in between is July's.
 */
internal class SeasonLight private constructor(
    private val here: SunHours,
    private val there: SunHours,
    private val dayStartMs: Long,
    private val latitude: Double,
    private val longitude: Double,
) {
    /** Where the sun stands over that place at [localHour], when it really stands at [realSun]. */
    fun sunAt(localHour: Double, realSun: HorizontalCoords): HorizontalCoords {
        val hour = hourThere(localHour, here, there)
        val sun = OfflineAstronomy.sunAt(dayStartMs + (hour * HourMs).toLong(), latitude, longitude)
        // Far north a summer night never gets dark, but outside it is night all the same.
        return if (isDay(localHour, here)) sun else sun.copy(altDeg = minOf(sun.altDeg, realSun.altDeg))
    }

    companion object {
        /** Null where the sun does not both rise and set on one of the two days. */
        fun of(season: Season, astronomy: AstronomySnapshot, zone: ZoneId): SeasonLight? {
            val here = astronomy.sunHours(zone) ?: return null
            val day = goodDay(season, astronomy.date.year, astronomy.latitude)
            val noon = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            val there = OfflineAstronomy.computeAstronomy(astronomy.latitude, astronomy.longitude, zone, noon)
                .sunHours(zone) ?: return null
            val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
            return SeasonLight(here, there, start, astronomy.latitude, astronomy.longitude)
        }

        /** The days the four places were painted for. South of the equator the year stands on its head. */
        fun goodDay(season: Season, year: Int, latitude: Double): LocalDate {
            val north = when (season) {
                Season.SPRING -> LocalDate.of(year, 5, 29)
                Season.SUMMER -> LocalDate.of(year, 7, 10)
                Season.AUTUMN -> LocalDate.of(year, 11, 1)
                Season.WINTER -> LocalDate.of(year, 1, 10)
            }
            return if (latitude < 0.0) north.plusMonths(6) else north
        }

        /** [hour] of a day that runs like [here], as the hour of a day that runs like [there]. */
        fun hourThere(hour: Double, here: SunHours, there: SunHours): Double =
            if (isDay(hour, here)) {
                there.rise + sinceRise(hour, here) / here.length * there.length
            } else {
                val sinceSunset = sinceRise(hour, here) - here.length
                there.rise + there.length + sinceSunset / (24.0 - here.length) * (24.0 - there.length)
            }

        private fun sinceRise(hour: Double, day: SunHours): Double = (hour - day.rise + 24.0) % 24.0

        private fun isDay(hour: Double, day: SunHours): Boolean = sinceRise(hour, day) <= day.length
    }
}

internal fun AstronomySnapshot.sunHours(zone: ZoneId): SunHours? {
    val rise = sunriseMs ?: return null
    val set = sunsetMs ?: return null
    return SunHours(hourOf(rise, zone), hourOf(set, zone)).takeIf { it.length > 0.0 }
}

internal fun hourOf(ms: Long, zone: ZoneId): Double =
    Instant.ofEpochMilli(ms).atZone(zone).toLocalTime().toNanoOfDay() / 3.6e12

/** The same sky with the sun of [light]. The moon, the times of rising and setting and the clock stay real. */
internal fun SkyProjection.litBy(light: SeasonLight?): SkyProjection {
    if (light == null) return this
    val sun = light.sunAt(localHour.toDouble(), HorizontalCoords(sky.altDeg, 0.0))
    return copy(sky = sky.copy(altDeg = sun.altDeg, sunPos = sun.onPicture()))
}

/** Where a body stands on the picture: 0..1 across and down. */
internal fun HorizontalCoords.onPicture(): ScreenPos {
    val height = Math.toRadians(altDeg)
    return ScreenPos(0.5 - 0.45 * sin(Math.toRadians(azDeg)) * cos(height), 0.78 - 0.7 * sin(height))
}
