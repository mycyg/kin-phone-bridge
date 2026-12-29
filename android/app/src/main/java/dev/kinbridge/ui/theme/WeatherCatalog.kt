package dev.kinbridge.ui.theme

import dev.kinbridge.ui.theme.DaylightEngine.bytes
import dev.kinbridge.ui.theme.DaylightEngine.towards
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/*
 * Every weather name is a point in the same small space. Nothing here is a separate picture.
 *
 * Port of ref/weather.js and ref/weather-table.json. Pure Kotlin: no Android, no Compose.
 */

enum class WeatherSlug(val slug: String) {
    CLEAR("clear"),
    PARTLY_CLOUDY("partly_cloudy"),
    OVERCAST("overcast"),
    SHOWERS("showers"),
    THUNDERSTORM("thunderstorm"),
    THUNDERSTORM_HAIL("thunderstorm_hail"),
    LIGHT_RAIN("light_rain"),
    LIGHT_TO_MODERATE_RAIN("light_to_moderate_rain"),
    MODERATE_RAIN("moderate_rain"),
    MODERATE_TO_HEAVY_RAIN("moderate_to_heavy_rain"),
    HEAVY_RAIN("heavy_rain"),
    HEAVY_TO_STORM_RAIN("heavy_to_storm_rain"),
    STORM_RAIN("storm_rain"),
    STORM_TO_SEVERE_RAIN("storm_to_severe_rain"),
    SEVERE_STORM_RAIN("severe_storm_rain"),
    SEVERE_TO_EXTREME_RAIN("severe_to_extreme_rain"),
    EXTREME_STORM_RAIN("extreme_storm_rain"),
    FREEZING_RAIN("freezing_rain"),
    SLEET("sleet"),
    SNOW_SHOWERS("snow_showers"),
    LIGHT_SNOW("light_snow"),
    LIGHT_TO_MODERATE_SNOW("light_to_moderate_snow"),
    MODERATE_SNOW("moderate_snow"),
    MODERATE_TO_HEAVY_SNOW("moderate_to_heavy_snow"),
    HEAVY_SNOW("heavy_snow"),
    HEAVY_TO_BLIZZARD("heavy_to_blizzard"),
    BLIZZARD("blizzard"),
    FOG("fog"),
    HAZE("haze"),
    FLOATING_DUST("floating_dust"),
    BLOWING_SAND("blowing_sand"),
    SANDSTORM("sandstorm"),
    SEVERE_SANDSTORM("severe_sandstorm"),
    RAIN("rain"),
    SNOW("snow"),
    ;

    companion object {
        private val bySlug: Map<String, WeatherSlug> = entries.associateBy { it.slug }

        fun fromSlug(slug: String): WeatherSlug? = bySlug[slug]
    }
}

/**
 * All fields run 0..1 except [vis], which is kilometres. [ice] is freezing rain, [burst] marks
 * weather that comes and goes. The defaults are calm, clear air.
 */
data class WeatherVector(
    val cloud: Float = 0f,
    val rain: Float = 0f,
    val snow: Float = 0f,
    val hail: Float = 0f,
    val ice: Float = 0f,
    val wind: Float = 0.2f,
    val bolt: Float = 0f,
    val dust: Float = 0f,
    val haze: Float = 0f,
    val fog: Float = 0f,
    val burst: Float = 0f,
    val vis: Float = 40f,
)

object WeatherCatalog {
    private val CALM = WeatherVector()

    /** The weather called [slug]. An unknown name is calm, clear air. */
    fun weatherOf(slug: String): WeatherVector {
        val known = WeatherSlug.fromSlug(slug) ?: return CALM
        return weatherOf(known)
    }

    fun weatherOf(slug: WeatherSlug): WeatherVector = when (slug) {
        WeatherSlug.CLEAR -> WeatherVector(cloud = 0.04f, vis = 40f)
        WeatherSlug.PARTLY_CLOUDY -> WeatherVector(cloud = 0.48f, vis = 30f)
        WeatherSlug.OVERCAST -> WeatherVector(cloud = 0.95f, vis = 18f)
        WeatherSlug.SHOWERS -> WeatherVector(cloud = 0.58f, rain = 0.42f, burst = 1f, vis = 14f, wind = 0.35f)
        WeatherSlug.THUNDERSTORM ->
            WeatherVector(cloud = 0.92f, rain = 0.62f, bolt = 0.8f, burst = 1f, wind = 0.6f, vis = 6f)
        WeatherSlug.THUNDERSTORM_HAIL -> WeatherVector(
            cloud = 0.96f, rain = 0.55f, hail = 0.9f, bolt = 0.9f, burst = 1f, wind = 0.65f, vis = 5f,
        )
        WeatherSlug.LIGHT_RAIN -> WeatherVector(cloud = 0.82f, rain = 0.20f, vis = 14f)
        WeatherSlug.LIGHT_TO_MODERATE_RAIN -> WeatherVector(cloud = 0.86f, rain = 0.32f, vis = 11f)
        WeatherSlug.MODERATE_RAIN -> WeatherVector(cloud = 0.90f, rain = 0.44f, vis = 8f)
        WeatherSlug.MODERATE_TO_HEAVY_RAIN -> WeatherVector(cloud = 0.93f, rain = 0.55f, vis = 6f)
        WeatherSlug.HEAVY_RAIN -> WeatherVector(cloud = 0.95f, rain = 0.65f, wind = 0.4f, vis = 4.5f)
        WeatherSlug.HEAVY_TO_STORM_RAIN -> WeatherVector(cloud = 0.97f, rain = 0.74f, wind = 0.5f, vis = 3.4f)
        WeatherSlug.STORM_RAIN -> WeatherVector(cloud = 1f, rain = 0.82f, wind = 0.58f, vis = 2.4f)
        WeatherSlug.STORM_TO_SEVERE_RAIN -> WeatherVector(cloud = 1f, rain = 0.87f, wind = 0.65f, vis = 1.8f)
        WeatherSlug.SEVERE_STORM_RAIN -> WeatherVector(cloud = 1f, rain = 0.91f, wind = 0.72f, vis = 1.4f)
        WeatherSlug.SEVERE_TO_EXTREME_RAIN -> WeatherVector(cloud = 1f, rain = 0.96f, wind = 0.82f, vis = 1.0f)
        WeatherSlug.EXTREME_STORM_RAIN -> WeatherVector(cloud = 1f, rain = 1f, wind = 0.95f, vis = 0.7f)
        WeatherSlug.FREEZING_RAIN -> WeatherVector(cloud = 0.95f, rain = 0.30f, ice = 1f, vis = 6f)
        WeatherSlug.SLEET -> WeatherVector(cloud = 0.94f, rain = 0.32f, snow = 0.40f, vis = 5f, wind = 0.35f)
        WeatherSlug.SNOW_SHOWERS -> WeatherVector(cloud = 0.55f, snow = 0.38f, burst = 1f, vis = 9f)
        WeatherSlug.LIGHT_SNOW -> WeatherVector(cloud = 0.85f, snow = 0.20f, vis = 10f)
        WeatherSlug.LIGHT_TO_MODERATE_SNOW -> WeatherVector(cloud = 0.88f, snow = 0.33f, vis = 7f)
        WeatherSlug.MODERATE_SNOW -> WeatherVector(cloud = 0.92f, snow = 0.46f, vis = 4.5f)
        WeatherSlug.MODERATE_TO_HEAVY_SNOW -> WeatherVector(cloud = 0.95f, snow = 0.58f, vis = 3f)
        WeatherSlug.HEAVY_SNOW -> WeatherVector(cloud = 0.97f, snow = 0.70f, wind = 0.35f, vis = 1.8f)
        WeatherSlug.HEAVY_TO_BLIZZARD -> WeatherVector(cloud = 1f, snow = 0.85f, wind = 0.6f, vis = 0.9f)
        WeatherSlug.BLIZZARD -> WeatherVector(cloud = 1f, snow = 1f, wind = 0.9f, vis = 0.4f)
        WeatherSlug.FOG -> WeatherVector(cloud = 0.55f, fog = 1f, vis = 0.35f)
        WeatherSlug.HAZE -> WeatherVector(cloud = 0.35f, haze = 1f, vis = 3f)
        WeatherSlug.FLOATING_DUST -> WeatherVector(cloud = 0.20f, dust = 0.50f, wind = 0.08f, vis = 6f)
        WeatherSlug.BLOWING_SAND -> WeatherVector(cloud = 0.25f, dust = 0.68f, wind = 0.65f, vis = 3f)
        WeatherSlug.SANDSTORM -> WeatherVector(cloud = 0.30f, dust = 0.85f, wind = 0.9f, vis = 0.8f)
        WeatherSlug.SEVERE_SANDSTORM -> WeatherVector(cloud = 0.40f, dust = 1f, wind = 1f, vis = 0.3f)
        WeatherSlug.RAIN -> WeatherVector(cloud = 0.90f, rain = 0.44f, vis = 8f)
        WeatherSlug.SNOW -> WeatherVector(cloud = 0.92f, snow = 0.46f, vis = 4.5f)
    }

    /** [look], already lit for the hour, as it is in weather [w]. */
    fun applyWeather(look: DaylightLook, w: WeatherVector): DaylightLook {
        val cloud = w.cloud.toDouble()
        val rain = w.rain.toDouble()
        val snow = w.snow.toDouble()
        val hail = w.hail.toDouble()
        val ice = w.ice.toDouble()
        val wind = w.wind.toDouble()
        val dust = w.dust.toDouble()
        val haze = w.haze.toDouble()
        val fog = w.fog.toDouble()
        val isNight = look.night > 0.7

        val g = luma(look.horizon.mixedWith(look.zenith, 0.45)) * (if (isNight) 1.0 else 0.80)
        val grey = Vec3(g * 0.90, g * 0.98, g * 1.10)

        // Cloud: the sun loses its edge, the sky becomes one soft grey light.
        val veil = cloud.pow(1.4)
        var sunColour = look.sunColour * (1.0 - 0.93 * veil)
        var glow = Vec3(
            look.glow.x * (1.0 - 0.75 * veil),
            look.glow.y * (1.0 - 0.60 * veil),
            look.glow.z * (1.0 - 0.45 * veil),
        )
        var zenith = look.zenith.mixedWith(grey * 0.82, cloud * 0.88)
        var horizon = look.horizon.mixedWith(grey * 1.22, cloud * 0.84)
        var ambient = look.ambient.mixedWith(Vec3(0.92, 1.0, 1.10) * (luma(look.ambient) * 1.22), cloud * 0.55)

        // A snowy night is never black: the clouds hand the town's light back.
        if (isNight && cloud > 0.5) {
            val k = (cloud - 0.5) * 2.0 * (if (snow > 0.0) 1.0 else 0.35)
            zenith = zenith.mixedWith(Vec3(0.046, 0.048, 0.068), 0.85 * k)
            horizon = horizon.mixedWith(Vec3(0.108, 0.101, 0.124), 0.85 * k)
            ambient = ambient.mixedWith(Vec3(0.062, 0.064, 0.088), 0.6 * k)
            glow = glow * (1.0 - 0.7 * k)
        }

        // Rain darkens what it falls through.
        val dim = 1.0 - 0.36 * rain - 0.10 * hail - 0.34 * clamp01((rain - 0.62) / 0.38)
        zenith = zenith * dim
        horizon = horizon * dim
        ambient = ambient * dim
        sunColour = sunColour * dim

        // The colour of the air.
        fun air(tint: Vec3, t: Double, gain: Double) {
            zenith = zenith.mixedWith(tint * (luma(zenith) * gain), t)
            horizon = horizon.mixedWith(tint * (luma(horizon) * gain), t)
            ambient = ambient.mixedWith(tint * (luma(ambient) * gain), t)
            sunColour = sunColour.mixedWith(tint * (luma(sunColour) * 0.6), t * 0.8)
        }
        if (dust > 0.0) {
            air(Vec3(1.55, 0.92, 0.38), clamp01(dust * 1.05), 1.30 - 0.35 * dust)
            val k = clamp01(dust * 1.9)
            glow = Vec3(glow.x * (1.0 - k * 0.98), glow.y * (1.0 - k * 0.86), glow.z * (1.0 - k * 0.5))
        }
        if (haze > 0.0) {
            air(Vec3(1.10, 1.0, 0.76), 0.92 * haze, 1.12)
            glow = Vec3(glow.x * (1.0 - haze * 0.8), glow.y * (1.0 - haze * 0.4), glow.z * (1.0 - haze * 0.1))
        }

        // How far you can see.
        val near = clamp01(1.0 - ln(w.vis.toDouble() / 0.3) / ln(40.0 / 0.3))
        val thick = near.pow(2.2)

        return look.copy(
            weather = w,
            zenith = zenith,
            horizon = horizon,
            sunColour = sunColour,
            ambient = ambient,
            glow = glow,
            fogK = look.fogK?.let { it * (1.0 + 5.5 * thick + 2.2 * haze + 3.2 * dust) },
            cloud = cloud,
            haze = max(
                max(look.haze, clamp01(thick * 1.25)),
                if (snow > 0.0) clamp01((snow - 0.20) * 1.75) else 0.0,
            ),
            stars = look.stars * (1.0 - clamp01(cloud * 1.25 + near * 0.4)),
            fireflies = look.fireflies * (1.0 - clamp01(rain * 3.0 + wind)),
            halo = look.halo * (1.0 - cloud),
            // What reaches the glass.
            raining = rain,
            drops = clamp01(rain * 1.35 + ice * 0.2) * (1.0 - 0.55 * clamp01((rain - 0.72) / 0.28)),
            mist = clamp01(rain * 0.62 + fog * look.fogSoft + ice * 0.2 + snow * 0.06),
            snowing = clamp01(snow * 1.05),
            cap = when {
                snow > 0.0 -> 0.28 + 0.95 * snow
                dust > 0.8 -> (dust - 0.68) * 1.5
                else -> 0.0
            },
            snowCover = max(look.snowCover, snow * 0.8),
            // Thick weather: whoever is at home lights the lamp by day.
            gloom = clamp01(
                maxOf(
                    maxOf(fog * 0.8, (snow - 0.35) * 1.7, (rain - 0.5) * 1.6),
                    (dust - 0.6) * 1.6,
                    haze * 0.45,
                ),
            ),
            hail = hail,
            glaze = ice,
            bolt = w.bolt.toDouble(),
            dust = dust,
            wind = (if (look.wind == 0.0) 1.0 else look.wind) * (0.55 + 1.7 * wind),
            rays = look.rays?.let {
                it.copy(strength = it.strength * (1.0 - 0.85 * veil) * (1.0 + 1.2 * fog * (1.0 - cloud)))
            },
            exposure = look.exposure * (1.0 + 0.16 * cloud + (if (snow > 0.0) 0.10 else 0.0)),
            saturation = look.saturation * (1.0 - 0.10 * cloud - 0.10 * fog - 0.34 * haze),
            ui = look.ui?.let { dressForWeather(it, cloud, dust, haze) },
            smoke = if (dust > 0.0) {
                look.smoke.mixedWith(Vec3(0.020, 0.0125, 0.0065), dust)
            } else {
                look.smoke.mixedWith(Vec3(0.9, 1.0, 1.15) * luma(look.smoke), cloud * 0.5)
            },
        )
    }

    /** The interface dresses for it: greyer under cloud, sandier in dust. */
    private fun dressForWeather(start: UiPaletteRgb, cloud: Double, dust: Double, haze: Double): UiPaletteRgb {
        var ui = start
        for (role in TONED) {
            val isDepth = role == UiRole.DEPTH
            var c = ui[role]
            val q = luma(bytes(c))
            c = towards(c, Vec3(q * 0.97, q, q * 1.05), 0.42 * cloud * (1.0 - dust))
            if (dust > 0.0) c = towards(c, if (isDepth) SAND_DEPTH else SAND_LIGHT, dust * 0.85)
            if (haze > 0.0) c = towards(c, if (isDepth) HAZE_DEPTH else HAZE_LIGHT, 0.6)
            ui = ui.replacing(role, c)
        }
        return ui
    }

    private val TONED = listOf(UiRole.LUM, UiRole.ACCENT, UiRole.DEPTH)
    private val SAND_DEPTH = Vec3(150.0, 104.0, 62.0)
    private val SAND_LIGHT = Vec3(246.0, 206.0, 142.0)
    private val HAZE_DEPTH = Vec3(128.0, 118.0, 92.0)
    private val HAZE_LIGHT = Vec3(232.0, 218.0, 178.0)

    private fun luma(c: Vec3): Double = 0.2126 * c.x + 0.7152 * c.y + 0.0722 * c.z

    private fun clamp01(v: Double): Double = v.coerceIn(0.0, 1.0)
}
