package dev.kinbridge.ui.theme

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * One tuned hour per scene, relit for every other hour. The ratios come from a small table keyed by
 * how high the sun stands.
 *
 * Port of ref/daylight.js. Pure Kotlin: no Android, no Compose.
 */

/** Linear light, or a position, as three numbers. */
data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun times(k: Double): Vec3 = Vec3(x * k, y * k, z * k)

    fun mixedWith(to: Vec3, t: Double): Vec3 =
        Vec3(x + (to.x - x) * t, y + (to.y - y) * t, z + (to.z - z) * t)
}

/** A place on the picture: 0,0 is the top left corner and 1,1 the bottom right. */
data class ScreenPos(val x: Double, val y: Double)

/** Light shafts: x, y, spread, and strength in [strength]. Only the strength follows the hour. */
data class LightRays(val x: Double, val y: Double, val spread: Double, val strength: Double) {
    fun mixedWith(to: LightRays, t: Double): LightRays = LightRays(
        x + (to.x - x) * t,
        y + (to.y - y) * t,
        spread + (to.spread - spread) * t,
        strength + (to.strength - strength) * t,
    )
}

/**
 * A scene may bring its own tuned night. Anything left null is taken from the relit day instead.
 * Counterpart of what `look.after()` returns in the reference.
 */
data class NightLook(
    val zenith: Vec3? = null,
    val horizon: Vec3? = null,
    val sunColour: Vec3? = null,
    val ambient: Vec3? = null,
    val glow: Vec3? = null,
    val smoke: Vec3? = null,
    val rays: LightRays? = null,
    val exposure: Double? = null,
    val saturation: Double? = null,
    val stars: Double? = null,
    val lamp: Double? = null,
    val fireflies: Double? = null,
    val halo: Double? = null,
    val moonlit: Double? = null,
    val shade: Double? = null,
    val haze: Double? = null,
    val fogK: Double? = null,
    val snowCover: Double? = null,
    val nightTint: Double? = null,
    val ui: UiPaletteRgb? = null,
)

/**
 * Everything the scene and the interface need to know about the light. The defaults are the tuned
 * hour itself: the sun ten degrees up, clear air. The reference's name for a field is given where
 * it differs.
 */
data class DaylightLook(
    /** uZen */
    val zenith: Vec3 = Vec3(0.0950, 0.1750, 0.4000),
    /** uHor */
    val horizon: Vec3 = Vec3(0.6800, 0.4700, 0.3700),
    /** uSunC */
    val sunColour: Vec3 = Vec3(3.30, 2.05, 1.20),
    /** uAmb */
    val ambient: Vec3 = Vec3(0.150, 0.185, 0.275),
    /** uGlow */
    val glow: Vec3 = Vec3(1.0, 1.0, 1.0),
    /** expo */
    val exposure: Double = 1.0,
    /** sat */
    val saturation: Double = 1.0,
    /** alt0: the solar altitude this look was tuned at, in degrees. */
    val tunedAltDeg: Double = 10.0,
    /** uNight: 0 by day, 1 after dark. */
    val night: Double = 0.0,
    /** sun: where the light comes from. After dark that is the moon. */
    val sunPos: ScreenPos = ScreenPos(0.5, 0.3),
    val stars: Double = 0.0,
    val lamp: Double = 0.2,
    /** fly */
    val fireflies: Double = 0.0,
    val halo: Double = 0.0,
    val moonlit: Double = 0.0,
    val shade: Double = 0.0,
    /** The tint inside smoked glass. */
    val smoke: Vec3 = Vec3(0.020, 0.030, 0.026),
    val nightTint: Double = 0.72,
    val rays: LightRays? = null,
    val haze: Double = 0.0,
    /** uFogK. Null when the scene has no fog of its own; weather then leaves it alone. */
    val fogK: Double? = null,
    /** How much a fog bank mists the glass. */
    val fogSoft: Double = 0.55,
    /** uCloud */
    val cloud: Double = 0.0,
    /** uWind */
    val wind: Double = 1.0,
    val raining: Double = 0.0,
    val drops: Double = 0.0,
    val mist: Double = 0.0,
    val snowing: Double = 0.0,
    /** Snow or sand lying along the top of the glass. */
    val cap: Double = 0.0,
    /** snow: how much of the ground is white. */
    val snowCover: Double = 0.0,
    val gloom: Double = 0.0,
    val hail: Double = 0.0,
    val glaze: Double = 0.0,
    val bolt: Double = 0.0,
    val dust: Double = 0.0,
    /** The interface colours that belong to this light. */
    val ui: UiPaletteRgb? = null,
    /** What the interface leans towards around noon: pollen, water, pale gold, snow light. */
    val noon: Map<UiRole, Rgb255> = emptyMap(),
    /** after_dark: what the interface becomes at night, over the usual cooling. */
    val afterDark: Map<UiRole, Rgb255> = emptyMap(),
    /** after: the scene's own tuned night. */
    val nightLook: NightLook? = null,
    val solarAltitude: Double? = null,
    val localHour: Double? = null,
    val weather: WeatherVector? = null,
)

/** When the sun rises and sets on the arc it is on, in epoch milliseconds. */
data class SunSpan(val riseMs: Long, val setMs: Long)

/** Where the sun and the moon stand. */
data class DaylightSky(
    /** Solar altitude in degrees. */
    val altDeg: Double,
    val sunPos: ScreenPos = ScreenPos(0.5, 0.3),
    val moonUp: Boolean = false,
    val moonPos: ScreenPos = ScreenPos(0.5, 0.2),
    /** Lit part of the moon, 0..1. */
    val moonLit: Double = 0.0,
    val moonAltDeg: Double = -90.0,
    /** Needed only for the noon lean. */
    val sun: SunSpan? = null,
    val nowMs: Long? = null,
)

object DaylightEngine {
    private class Stop(
        val altitude: Double,
        val zenith: Vec3,
        val horizon: Vec3,
        val sun: Vec3,
        val ambient: Vec3,
        val glow: Vec3,
        val exposure: Double,
    )

    /** Seven solar altitudes, from deep night to high noon. */
    private val STOPS: List<Stop> = listOf(
        Stop(
            -14.0, Vec3(0.0014, 0.0029, 0.0105), Vec3(0.0110, 0.0185, 0.0430), Vec3(0.030, 0.036, 0.055),
            Vec3(0.026, 0.041, 0.082), Vec3(0.10, 0.12, 0.14), 2.20,
        ),
        Stop(
            -7.0, Vec3(0.0080, 0.0180, 0.0600), Vec3(0.0600, 0.0620, 0.1180), Vec3(0.120, 0.100, 0.140),
            Vec3(0.045, 0.062, 0.122), Vec3(0.20, 0.60, 1.0), 1.85,
        ),
        Stop(
            -2.0, Vec3(0.0300, 0.0530, 0.1480), Vec3(0.3500, 0.1750, 0.1650), Vec3(1.00, 0.400, 0.230),
            Vec3(0.092, 0.098, 0.162), Vec3(0.70, 1.25, 1.75), 1.36,
        ),
        Stop(
            2.0, Vec3(0.0600, 0.0950, 0.2250), Vec3(0.6700, 0.3000, 0.1900), Vec3(2.40, 0.960, 0.400),
            Vec3(0.122, 0.126, 0.190), Vec3(1.15, 1.20, 1.35), 1.10,
        ),
        Stop(
            10.0, Vec3(0.0950, 0.1750, 0.4000), Vec3(0.6800, 0.4700, 0.3700), Vec3(3.30, 2.05, 1.20),
            Vec3(0.150, 0.185, 0.275), Vec3(1.0, 1.0, 1.0), 1.0,
        ),
        Stop(
            28.0, Vec3(0.1200, 0.2600, 0.5600), Vec3(0.6000, 0.6200, 0.6400), Vec3(3.60, 3.00, 2.30),
            Vec3(0.230, 0.290, 0.380), Vec3(0.90, 0.70, 0.60), 0.86,
        ),
        Stop(
            62.0, Vec3(0.1100, 0.2700, 0.6200), Vec3(0.5600, 0.6500, 0.7400), Vec3(3.80, 3.40, 2.90),
            Vec3(0.270, 0.330, 0.410), Vec3(0.90, 0.60, 0.50), 0.80,
        ),
    )

    private val BLUSH_LUM = Vec3(255.0, 178.0, 138.0)
    private val BLUSH_ACCENT = Vec3(255.0, 196.0, 164.0)
    private val BLUSH_DEPTH = Vec3(150.0, 96.0, 122.0)
    private val NIGHT_LUM = Vec3(172.0, 200.0, 240.0)
    private val NIGHT_ACCENT = Vec3(190.0, 214.0, 248.0)
    private val NIGHT_DEPTH = Vec3(74.0, 104.0, 158.0)

    /** [look], tuned at its own hour, as it is under [sky]. */
    fun applyDaylight(look: DaylightLook, sky: DaylightSky): DaylightLook {
        val alt = sky.altDeg
        val now = stopAt(alt)
        val tuned = stopAt(look.tunedAltDeg)
        val night = smoothstep(-4.0, -10.0, alt)

        var sunColour = relit(look.sunColour, now.sun, tuned.sun)
        var glow = relit(look.glow, now.glow, tuned.glow)
        var exposure = look.exposure * now.exposure / tuned.exposure
        var sunPos = sky.sunPos

        val moon = if (sky.moonUp) {
            min(1.0, 0.25 + sky.moonLit) * smoothstep(-2.0, 12.0, sky.moonAltDeg)
        } else {
            0.0
        }
        if (alt < -6.0) {
            sunPos = if (sky.moonUp) sky.moonPos else ScreenPos(0.5, 1.2)
            val g = mix(0.12, 1.05, moon) * night
            sunColour = sunColour.mixedWith(Vec3(0.62 * g, 0.74 * g, 1.02 * g), night)
            glow = glow.mixedWith(Vec3(0.10, 0.055 + 0.02 * moon, 0.012), night)
            exposure *= mix(1.0, 0.92, moon * night)
        }

        val relitLook = look.copy(
            solarAltitude = alt,
            zenith = relit(look.zenith, now.zenith, tuned.zenith),
            horizon = relit(look.horizon, now.horizon, tuned.horizon),
            sunColour = sunColour,
            ambient = relit(look.ambient, now.ambient, tuned.ambient),
            glow = glow,
            exposure = exposure,
            night = night,
            sunPos = sunPos,
            stars = 0.85 * night,
            lamp = 0.20 + 0.80 * smoothstep(6.0, -6.0, alt),
            fireflies = look.fireflies * smoothstep(-3.0, -9.0, alt),
            nightTint = if (look.nightLook != null) 0.0 else look.nightTint,
            rays = look.rays?.let { it.copy(strength = it.strength * mix(1.0, 0.55 * moon, night)) },
            shade = mix(look.shade, look.shade * 0.5, night),
            smoke = if (look.ui != null) {
                val s = look.smoke
                s.mixedWith(Vec3(s.x * 0.42, s.y * 0.55, s.z * 0.95), night)
            } else {
                look.smoke
            },
            ui = look.ui?.let { dressForHour(it, look, sky, night) },
        )
        val ownNight = look.nightLook ?: return relitLook
        return blendNight(relitLook, ownNight, smoothstep(-5.0, -11.0, alt))
    }

    /** The interface warms at sunset, cools after dark, and leans to its second colour at noon. */
    private fun dressForHour(
        start: UiPaletteRgb,
        look: DaylightLook,
        sky: DaylightSky,
        night: Double,
    ): UiPaletteRgb {
        var ui = start
        fun lean(role: UiRole, to: Vec3, t: Double) {
            ui = ui.replacing(role, towards(ui[role], to, t))
        }

        val sun = sky.sun
        val nowMs = sky.nowMs
        if (look.noon.isNotEmpty() && sun != null && nowMs != null && sun.setMs > sun.riseMs) {
            val f = (nowMs - sun.riseMs).toDouble() / (sun.setMs - sun.riseMs).toDouble()
            val t = if (f > 0.0 && f < 1.0) smoothstep(0.80, 1.0, sin(PI * f)) else 0.0
            for ((role, to) in look.noon) lean(role, bytes(to), 0.62 * t)
        }

        val fromSunset = (sky.altDeg - 1.0) / 5.0
        val dusk = exp(-(fromSunset * fromSunset))
        lean(UiRole.LUM, BLUSH_LUM, 0.50 * dusk)
        lean(UiRole.ACCENT, BLUSH_ACCENT, 0.45 * dusk)
        lean(UiRole.DEPTH, BLUSH_DEPTH, 0.40 * dusk)
        lean(UiRole.LUM, NIGHT_LUM, 0.42 * night)
        lean(UiRole.ACCENT, NIGHT_ACCENT, 0.40 * night)
        lean(UiRole.DEPTH, NIGHT_DEPTH, 0.45 * night)
        // Brown panes and a blue night would cancel each other to grey, so a place may say what it becomes.
        for ((role, to) in look.afterDark) lean(role, bytes(to), 0.9 * night)
        return ui
    }

    private fun blendNight(day: DaylightLook, night: NightLook, t: Double): DaylightLook = day.copy(
        zenith = fade(day.zenith, night.zenith, t),
        horizon = fade(day.horizon, night.horizon, t),
        sunColour = fade(day.sunColour, night.sunColour, t),
        ambient = fade(day.ambient, night.ambient, t),
        glow = fade(day.glow, night.glow, t),
        smoke = fade(day.smoke, night.smoke, t),
        rays = when {
            night.rays == null -> day.rays
            day.rays == null -> if (t > 0.5) night.rays else null
            else -> day.rays.mixedWith(night.rays, t)
        },
        exposure = fade(day.exposure, night.exposure, t),
        saturation = fade(day.saturation, night.saturation, t),
        stars = fade(day.stars, night.stars, t),
        lamp = fade(day.lamp, night.lamp, t),
        fireflies = fade(day.fireflies, night.fireflies, t),
        halo = fade(day.halo, night.halo, t),
        moonlit = fade(day.moonlit, night.moonlit, t),
        shade = fade(day.shade, night.shade, t),
        haze = fade(day.haze, night.haze, t),
        fogK = when {
            night.fogK == null -> day.fogK
            day.fogK == null -> if (t > 0.5) night.fogK else null
            else -> mix(day.fogK, night.fogK, t)
        },
        snowCover = fade(day.snowCover, night.snowCover, t),
        nightTint = fade(day.nightTint, night.nightTint, t),
        ui = when {
            night.ui == null -> day.ui
            day.ui == null -> night.ui
            else -> day.ui.mapRoles { role, rgb -> towards(rgb, bytes(night.ui[role]), t) }
        },
    )

    private fun fade(from: Double, to: Double?, t: Double): Double = if (to == null) from else mix(from, to, t)

    private fun fade(from: Vec3, to: Vec3?, t: Double): Vec3 = if (to == null) from else from.mixedWith(to, t)

    private fun relit(base: Vec3, now: Vec3, tuned: Vec3): Vec3 =
        Vec3(base.x * now.x / tuned.x, base.y * now.y / tuned.y, base.z * now.z / tuned.z)

    private fun stopAt(altitude: Double): Stop {
        if (altitude <= STOPS.first().altitude) return STOPS.first()
        for (i in 1 until STOPS.size) {
            val b = STOPS[i]
            if (altitude < b.altitude) {
                val a = STOPS[i - 1]
                val t = smoothstep(a.altitude, b.altitude, altitude)
                return Stop(
                    altitude = mix(a.altitude, b.altitude, t),
                    zenith = a.zenith.mixedWith(b.zenith, t),
                    horizon = a.horizon.mixedWith(b.horizon, t),
                    sun = a.sun.mixedWith(b.sun, t),
                    ambient = a.ambient.mixedWith(b.ambient, t),
                    glow = a.glow.mixedWith(b.glow, t),
                    exposure = mix(a.exposure, b.exposure, t),
                )
            }
        }
        return STOPS.last()
    }

    // ---- Shared with WeatherCatalog ----------------------------------------------------------------

    internal fun bytes(c: Rgb255): Vec3 = Vec3(c.r.toDouble(), c.g.toDouble(), c.b.toDouble())

    /** [from] moved towards [to], which is in 0..255 per channel. */
    internal fun towards(from: Rgb255, to: Vec3, t: Double): Rgb255 {
        val v = bytes(from).mixedWith(to, t)
        return Rgb255.ofRounded(v.x, v.y, v.z)
    }

    internal fun mix(a: Double, b: Double, t: Double): Double = a + (b - a) * t

    /** Works with the edges in either order, as the reference relies on. */
    internal fun smoothstep(edge0: Double, edge1: Double, x: Double): Double {
        val t = max(0.0, min(1.0, (x - edge0) / (edge1 - edge0)))
        return t * t * (3.0 - 2.0 * t)
    }
}
