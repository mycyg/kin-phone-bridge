package dev.kinbridge.ui.scene

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/*
 * Where the sun and moon really are, from a date and a rough position. No network. Low-precision
 * series, good to a few minutes.
 *
 * Port of ref/sky.js, with a whole local day worked out at once. Pure Kotlin and java.time.
 */

/** Eight equal parts of the lunar month, each centred on its name. */
enum class MoonPhaseSlug(val slug: String) {
    NEW("new"),
    WAXING_CRESCENT("waxing_crescent"),
    FIRST_QUARTER("first_quarter"),
    WAXING_GIBBOUS("waxing_gibbous"),
    FULL("full"),
    WANING_GIBBOUS("waning_gibbous"),
    LAST_QUARTER("last_quarter"),
    WANING_CRESCENT("waning_crescent"),
    ;

    companion object {
        /** [phase] runs 0..1: 0 is new, 0.25 the first quarter, 0.5 full, 0.75 the last quarter. */
        fun ofPhase(phase: Double): MoonPhaseSlug = entries[Math.floorMod((phase * 8.0).roundToInt(), 8)]
    }
}

/**
 * Where a body stands, in degrees.
 *
 * @property azDeg from due south, west positive, as in the reference. See [compassDeg].
 */
data class HorizontalCoords(val altDeg: Double, val azDeg: Double) {
    /** From due north, clockwise, 0..360. */
    val compassDeg: Double
        get() = ((azDeg + 180.0) % 360.0 + 360.0) % 360.0
}

/**
 * @property phase 0..1 through the lunar month, 0 being new.
 * @property illuminationPct the lit part of the disc, 0..100, exact.
 * @property illuminationStep5 the same to the nearest 5, for words and pictures that need no more.
 */
data class MoonPhaseInfo(
    val slug: MoonPhaseSlug,
    val phase: Double,
    val illuminationPct: Double,
    val illuminationStep5: Int,
)

/** A stretch of time in epoch milliseconds, both ends included. */
data class TimeSpan(val startMs: Long, val endMs: Long) {
    operator fun contains(ms: Long): Boolean = ms in startMs..endMs
}

/**
 * The sky for one local day and one moment in it. Times are epoch milliseconds; one that is null does
 * not happen on that day, which is ordinary for the moon anywhere and for the sun near the poles.
 */
data class AstronomySnapshot(
    val date: LocalDate,
    val nowMs: Long,
    val sun: HorizontalCoords,
    val moon: HorizontalCoords,
    val sunriseMs: Long?,
    val sunsetMs: Long?,
    val civilDawnMs: Long?,
    val civilDuskMs: Long?,
    /**
     * The rising sun between -0.833 and +6 degrees. Where it does not set, this begins at its lowest
     * point; where it does not climb so far, it ends at the highest.
     */
    val goldenMorning: TimeSpan?,
    /** The sinking sun between +6 and -0.833 degrees, with the same allowances. */
    val goldenEvening: TimeSpan?,
    val moonriseMs: Long?,
    val moonsetMs: Long?,
    /** The sun stays up the whole local day. */
    val isPolarDay: Boolean,
    /** The sun stays down the whole local day. */
    val isPolarNight: Boolean,
    val moonPhase: MoonPhaseInfo,
    /** Which way the lit side leans: radians from straight up, towards the left. */
    val moonLeanRad: Double,
    /** The moon is up and at least 2 percent lit during this date's night. */
    val moonVisibleTonight: Boolean,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
) {
    val isSunUp: Boolean
        get() = sun.altDeg > OfflineAstronomy.SUN_HORIZON_DEG

    val isMoonUp: Boolean
        get() = moon.altDeg > OfflineAstronomy.MOON_HORIZON_DEG

    val isGoldenHour: Boolean
        get() = sun.altDeg in OfflineAstronomy.SUN_HORIZON_DEG..OfflineAstronomy.GOLDEN_TOP_DEG
}

object OfflineAstronomy {
    /** The sun's upper edge on the horizon, with refraction. */
    const val SUN_HORIZON_DEG: Double = -0.833
    const val CIVIL_TWILIGHT_DEG: Double = -6.0
    const val GOLDEN_TOP_DEG: Double = 6.0

    /** The moon is near enough for parallax to outweigh refraction. */
    const val MOON_HORIZON_DEG: Double = 0.133

    /** Thinner than this and the crescent is lost in the twilight. */
    private const val MIN_VISIBLE_LIT = 0.02

    private const val RAD = PI / 180.0
    private const val DAY_MS = 86_400_000L
    private const val OBLIQUITY = 23.4397 * RAD
    private const val SUN_DISTANCE_KM = 149_598_000.0
    private const val SAMPLE_MS = 5L * 60_000L

    private class Body(val ra: Double, val dec: Double, val distanceKm: Double)

    private class Crossing(val ms: Long, val isRising: Boolean)

    // ---- Positions ---------------------------------------------------------------------------------

    fun sunAt(ms: Long, lat: Double, lon: Double): HorizontalCoords = horizontal(sun(days(ms)), ms, lat, lon)

    fun moonAt(ms: Long, lat: Double, lon: Double): HorizontalCoords = horizontal(moon(days(ms)), ms, lat, lon)

    fun moonPhase(ms: Long): MoonPhaseInfo {
        val d = days(ms)
        val s = sun(d)
        val m = moon(d)
        val elongation = acos(
            (sin(s.dec) * sin(m.dec) + cos(s.dec) * cos(m.dec) * cos(s.ra - m.ra)).coerceIn(-1.0, 1.0),
        )
        val inclination = atan2(
            s.distanceKm * sin(elongation),
            m.distanceKm - s.distanceKm * cos(elongation),
        )
        val lit = (1.0 + cos(inclination)) / 2.0
        val phase = 0.5 + 0.5 * inclination * (if (limbAngle(s, m) < 0.0) -1.0 else 1.0) / PI
        return MoonPhaseInfo(
            slug = MoonPhaseSlug.ofPhase(phase),
            phase = phase,
            illuminationPct = lit * 100.0,
            illuminationStep5 = (lit * 20.0).roundToInt() * 5,
        )
    }

    /** Which way the lit side of the moon leans from that place: radians from straight up, leftwards. */
    fun moonLean(ms: Long, lat: Double, lon: Double): Double {
        val d = days(ms)
        val s = sun(d)
        val m = moon(d)
        val hourAngle = siderealTime(d, lon) - m.ra
        val parallactic = atan2(
            sin(hourAngle),
            tan(RAD * lat) * cos(m.dec) - sin(m.dec) * cos(hourAngle),
        )
        return limbAngle(s, m) - parallactic
    }

    // ---- A local day -------------------------------------------------------------------------------

    /**
     * The sky at [nowMs] and through the local day around it, from 00:00 to 24:00 in [zoneId]. That
     * day is 23 or 25 hours long when the clocks change. The defaults are a neutral place, for a
     * caller that has none.
     *
     * Costs a couple of thousand sines: call it once a minute, not once a frame.
     */
    fun computeAstronomy(
        lat: Double = 0.0,
        lon: Double = 0.0,
        zoneId: ZoneId = ZoneOffset.UTC,
        nowMs: Long,
    ): AstronomySnapshot {
        require(lat in -90.0..90.0) { "Latitude out of range: $lat" }
        require(lon in -180.0..180.0) { "Longitude out of range: $lon" }

        val date = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val startMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMs = date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()

        val sunAlt = { ms: Long -> sunAt(ms, lat, lon).altDeg }
        val moonAlt = { ms: Long -> moonAt(ms, lat, lon).altDeg }
        val sunTurns = turningPoints(startMs, endMs, sunAlt)
        val moonTurns = turningPoints(startMs, endMs, moonAlt)

        val horizon = crossings(sunTurns, SUN_HORIZON_DEG, sunAlt)
        val civil = crossings(sunTurns, CIVIL_TWILIGHT_DEG, sunAlt)
        val moonHorizon = crossings(moonTurns, MOON_HORIZON_DEG, moonAlt)
        val staysPut = horizon.isEmpty()
        val startsUp = sunAlt(startMs) > SUN_HORIZON_DEG

        val polarNight = staysPut && !startsUp
        val from = if (polarNight) startMs else date.atTime(12, 0).atZone(zoneId).toInstant().toEpochMilli()
        val until = startMs + 36L * 3_600_000L
        val visible = moonShowsBetween(from, endMs, horizon, moonHorizon, sunAlt, moonAlt) ||
            (!polarNight && moonShowsBetween(
                endMs, until,
                crossings(turningPoints(endMs, until, sunAlt), SUN_HORIZON_DEG, sunAlt),
                crossings(turningPoints(endMs, until, moonAlt), MOON_HORIZON_DEG, moonAlt),
                sunAlt, moonAlt,
            ))

        return AstronomySnapshot(
            date = date,
            nowMs = nowMs,
            sun = sunAt(nowMs, lat, lon),
            moon = moonAt(nowMs, lat, lon),
            sunriseMs = horizon.firstOrNull { it.isRising }?.ms,
            sunsetMs = horizon.lastOrNull { !it.isRising }?.ms,
            civilDawnMs = civil.firstOrNull { it.isRising }?.ms,
            civilDuskMs = civil.lastOrNull { !it.isRising }?.ms,
            goldenMorning = goldenSpan(sunTurns, isRising = true, altitude = sunAlt),
            goldenEvening = goldenSpan(sunTurns, isRising = false, altitude = sunAlt),
            moonriseMs = moonHorizon.firstOrNull { it.isRising }?.ms,
            moonsetMs = moonHorizon.lastOrNull { !it.isRising }?.ms,
            isPolarDay = staysPut && startsUp,
            isPolarNight = staysPut && !startsUp,
            moonPhase = moonPhase(nowMs),
            moonLeanRad = moonLean(nowMs, lat, lon),
            moonVisibleTonight = visible,
            latitude = lat, longitude = lon,
        )
    }

    fun moonVisibleTonight(nowMs: Long, lat: Double, lon: Double, zoneId: ZoneId = ZoneOffset.UTC): Boolean =
        computeAstronomy(lat, lon, zoneId, nowMs).moonVisibleTonight

    // Sample just inside each endpoint. A thin crescent can pass 2% during the overlap.
    private fun moonShowsBetween(
        from: Long, until: Long, sun: List<Crossing>, moon: List<Crossing>,
        sunAlt: (Long) -> Double, moonAlt: (Long) -> Double,
    ): Boolean {
        fun visible(t: Long) = t >= from && t < until && sunAlt(t) < SUN_HORIZON_DEG &&
            moonAlt(t) > MOON_HORIZON_DEG && moonPhase(t).illuminationPct >= MIN_VISIBLE_LIT * 100.0
        return visible(from) || visible(until - 1) ||
            sun.any { visible(if (it.isRising) it.ms - 1 else it.ms + 1) } ||
            moon.any { visible(if (it.isRising) it.ms + 1 else it.ms - 1) }
    }

    // ---- Searching ---------------------------------------------------------------------------------

    /**
     * The two ends of the day and every high and low between them. From one to the next the altitude
     * only rises or only falls, so each stretch crosses any height once at most and a binary search
     * cannot miss it, not even a sun that shows itself for a few minutes at the edge of polar night.
     */
    private fun turningPoints(startMs: Long, endMs: Long, altitude: (Long) -> Double): LongArray {
        val turns = ArrayList<Long>()
        turns.add(startMs)
        // Sampled from just before the day to just after it, so that a high or a low within minutes of
        // midnight still has a neighbour on both sides.
        var before = startMs - SAMPLE_MS
        var beforeAlt = altitude(before)
        var here = startMs
        var hereAlt = altitude(here)
        while (before < endMs) {
            val after = here + SAMPLE_MS
            val afterAlt = altitude(after)
            val sign = when {
                hereAlt > beforeAlt && hereAlt >= afterAlt -> 1.0
                hereAlt < beforeAlt && hereAlt <= afterAlt -> -1.0
                else -> 0.0
            }
            if (sign != 0.0) {
                val turn = extremum(before, after, sign, altitude)
                if (turn > startMs && turn < endMs) turns.add(turn)
            }
            before = here
            beforeAlt = hereAlt
            here = after
            hereAlt = afterAlt
        }
        turns.add(endMs)
        return turns.toLongArray()
    }

    /** Ternary search for the one high ([sign] 1) or low ([sign] -1) between two times. */
    private fun extremum(fromMs: Long, toMs: Long, sign: Double, altitude: (Long) -> Double): Long {
        var low = fromMs
        var high = toMs
        while (high - low > 2L) {
            val third = (high - low) / 3L
            val a = low + third
            val b = high - third
            if (sign * altitude(a) < sign * altitude(b)) low = a else high = b
        }
        return (low + high) / 2L
    }

    private fun crossings(turns: LongArray, heightDeg: Double, altitude: (Long) -> Double): List<Crossing> {
        val found = ArrayList<Crossing>(2)
        for (i in 1 until turns.size) {
            val startsAbove = altitude(turns[i - 1]) > heightDeg
            val endsAbove = altitude(turns[i]) > heightDeg
            if (startsAbove != endsAbove) {
                found.add(Crossing(bisect(turns[i - 1], turns[i], heightDeg, endsAbove, altitude), endsAbove))
            }
        }
        return found
    }

    /** The first millisecond on the far side of [heightDeg], between two times that lie on either side. */
    private fun bisect(
        fromMs: Long,
        toMs: Long,
        heightDeg: Double,
        endsAbove: Boolean,
        altitude: (Long) -> Double,
    ): Long {
        var low = fromMs
        var high = toMs
        while (high - low > 1L) {
            val mid = low + (high - low) / 2L
            if ((altitude(mid) > heightDeg) == endsAbove) high = mid else low = mid
        }
        return high
    }

    /** The first stretch of the day in which the sun is in the golden band and moving the given way. */
    private fun goldenSpan(turns: LongArray, isRising: Boolean, altitude: (Long) -> Double): TimeSpan? {
        for (i in 1 until turns.size) {
            val from = turns[i - 1]
            val to = turns[i]
            val fromAlt = altitude(from)
            val toAlt = altitude(to)
            if ((toAlt > fromAlt) != isRising) continue
            val lowest = minOf(fromAlt, toAlt)
            val highest = maxOf(fromAlt, toAlt)
            if (highest <= SUN_HORIZON_DEG || lowest >= GOLDEN_TOP_DEG) continue
            val entersAt = if (isRising) SUN_HORIZON_DEG else GOLDEN_TOP_DEG
            val leavesAt = if (isRising) GOLDEN_TOP_DEG else SUN_HORIZON_DEG
            val start = if (entersAt in lowest..highest) bisect(from, to, entersAt, isRising, altitude) else from
            val end = if (leavesAt in lowest..highest) bisect(from, to, leavesAt, isRising, altitude) else to
            return TimeSpan(start, end)
        }
        return null
    }

    // ---- The series --------------------------------------------------------------------------------

    /** Days since noon on the first of January 2000. */
    private fun days(ms: Long): Double = ms / DAY_MS.toDouble() - 0.5 + 2440588.0 - 2451545.0

    private fun siderealTime(d: Double, lon: Double): Double = RAD * (280.16 + 360.9856235 * d) + RAD * lon

    private fun sun(d: Double): Body {
        val m = RAD * (357.5291 + 0.98560028 * d)
        val centre = 1.9148 * sin(m) + 0.02 * sin(2.0 * m) + 0.0003 * sin(3.0 * m)
        return equatorial(m + RAD * (centre + 102.9372) + PI, 0.0, SUN_DISTANCE_KM)
    }

    private fun moon(d: Double): Body {
        val l = RAD * (218.316 + 13.176396 * d)
        val m = RAD * (134.963 + 13.064993 * d)
        val f = RAD * (93.272 + 13.22935 * d)
        return equatorial(l + RAD * 6.289 * sin(m), RAD * 5.128 * sin(f), 385_001.0 - 20_905.0 * cos(m))
    }

    /** From ecliptic longitude [l] and latitude [b]. */
    private fun equatorial(l: Double, b: Double, distanceKm: Double): Body = Body(
        ra = atan2(sin(l) * cos(OBLIQUITY) - tan(b) * sin(OBLIQUITY), cos(l)),
        dec = asin(sin(b) * cos(OBLIQUITY) + cos(b) * sin(OBLIQUITY) * sin(l)),
        distanceKm = distanceKm,
    )

    private fun horizontal(body: Body, ms: Long, lat: Double, lon: Double): HorizontalCoords {
        val h = siderealTime(days(ms), lon) - body.ra
        val p = RAD * lat
        val sinAlt = sin(p) * sin(body.dec) + cos(p) * cos(body.dec) * cos(h)
        return HorizontalCoords(
            altDeg = asin(sinAlt.coerceIn(-1.0, 1.0)) / RAD,
            azDeg = atan2(sin(h), cos(h) * sin(p) - tan(body.dec) * cos(p)) / RAD,
        )
    }

    /** The direction of the sun as seen from the moon; its sign tells a waxing moon from a waning one. */
    private fun limbAngle(s: Body, m: Body): Double = atan2(
        cos(s.dec) * sin(s.ra - m.ra),
        sin(s.dec) * cos(m.dec) - cos(s.dec) * sin(m.dec) * cos(s.ra - m.ra),
    )
}
