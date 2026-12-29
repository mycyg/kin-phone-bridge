package dev.kinbridge.ui.scene

import dev.kinbridge.ui.theme.*
import kotlin.math.max
import kotlin.math.pow

enum class PlateLayer(val fileName: String, val uniform: String, val isData: Boolean, val required: Boolean) {
    SUN_RIGHT("A.webp", "uPA", false, true),
    SUN_OVERHEAD("B.webp", "uPB", false, true),
    SUN_LEFT("C.webp", "uPC", false, true),
    SKY_AMBIENT("S.webp", "uPS", false, true),
    DATA("D.webp", "uPD", true, true),
    MIRROR("M.webp", "uPM", true, false),
    LAMP("L.webp", "uPL", false, false),
}

internal object PlateMath {
    fun aim(offset: Float, aspect: Float) = offset * ((1.25f - aspect) / .55f).coerceIn(0f, 1f)
    fun weights(x: Float, out: FloatArray) {
        out[0] = ((x - .5f) / .2f).coerceIn(0f, 1f)
        out[2] = ((.5f - x) / .2f).coerceIn(0f, 1f)
        out[1] = 1f - out[0] - out[2]
    }

    // D is three top-down grey images, each exactly the size of A.
    fun distance(rp: Float, coverage: Float) = 2f.pow(8f * (rp / max(coverage, .02f)).coerceAtMost(1f))
    fun inverseAlpha(coverage: Float) = 1f / max(coverage, .06f)
    fun bandV(topDown: Float, band: Int) = (topDown + band) / 3f
}

// Mobile manifest values with the seasonal defaults already applied.
enum class SceneId(
    val slug: String, val aimX: Float, val season: Season, val fov: Float, val pitch: Float,
    val sun: Float, val sky: Float, val clear: Float, val grad: Float,
    val focus: Float, val aperture: Float, val bloom: Float, val vignette: Float,
    internal val mist: FloatArray, val base: DaylightLook,
    val gain: Vec3 = Vec3(1.0, 1.0, 1.0), val lift: Vec3 = Vec3(0.0, 0.0, 0.0),
) {
    SPRING_1(
        "spring-1", 0.18f, Season.SPRING, 42.0f, -4.4f,
        2.25f, 4.5f, 3.0f, 4.8f, 0.8f, 0.0015f, 0.085f, 0.4f,
        floatArrayOf(4.4f, 1.5f, 0.46f, 8.5f),
        DaylightLook(
            zenith = Vec3(0.2, 0.43, 0.88), horizon = Vec3(1.18, 0.78, 0.57),
            sunColour = Vec3(6.0, 3.75, 2.38), ambient = Vec3(0.2, 0.205, 0.29),
            glow = Vec3(1.5, 0.27, 0.038), fogK = 0.0013, fogSoft = 0.24,
            exposure = 0.64, saturation = 1.26, tunedAltDeg = 13.0,
            wind = 0.75, shade = 0.3, nightTint = 0.72,
            smoke = Vec3(0.016, 0.0125, 0.019),
            ui = SeasonPalettes.Spring,
            rays = LightRays(0.85, 0.975, 0.32, 0.12),
            noon = mapOf(UiRole.LUM to Rgb255.fromHex("dfeeb0"), UiRole.ACCENT to Rgb255.fromHex("e6f2c2"), UiRole.DEPTH to Rgb255.fromHex("7f9a8c")),
        ),
    ),
    SPRING_2(
        "spring-2", 0.24f, Season.SPRING, 40.0f, 0.6f,
        2.55f, 4.7f, 9.0f, 5.0f, 0.46f, 0.0062f, 0.16f, 0.62f,
        floatArrayOf(0.0f, 1.0f, 1.0f, 0.0f),
        DaylightLook(
            zenith = Vec3(0.085, 0.34, 0.87), horizon = Vec3(0.93, 0.66, 0.56),
            sunColour = Vec3(3.44, 2.13, 1.33), ambient = Vec3(0.15, 0.195, 0.285),
            glow = Vec3(0.8, 0.51, 0.215), fogK = 0.0026, fogSoft = 0.24,
            exposure = 0.8, saturation = 1.42, tunedAltDeg = 13.0,
            wind = 0.75, shade = 0.3, nightTint = 0.72,
            smoke = Vec3(0.016, 0.0125, 0.019),
            ui = SeasonPalettes.Spring,
            rays = LightRays(0.88, 0.98, 0.38, 0.28),
            noon = mapOf(UiRole.LUM to Rgb255.fromHex("dfeeb0"), UiRole.ACCENT to Rgb255.fromHex("e6f2c2"), UiRole.DEPTH to Rgb255.fromHex("7f9a8c")),
        ),
    ),
    SUMMER_1(
        "summer-1", -0.14f, Season.SUMMER, 52.0f, 4.0f,
        3.2f, 3.0f, 7.0f, 1.7f, 5.2f, 0.03f, 0.12f, 0.36f,
        floatArrayOf(1.6f, 1.15f, 0.6f, 3.0f),
        DaylightLook(
            zenith = Vec3(1.18, 1.52, 1.86), horizon = Vec3(2.0, 1.72, 1.06),
            sunColour = Vec3(4.15, 3.55, 2.25), ambient = Vec3(0.282, 0.316, 0.292),
            glow = Vec3(2.2, 0.9, 0.14), fogK = 0.0022, fogSoft = 0.24,
            exposure = 0.75, saturation = 1.14, tunedAltDeg = 51.0,
            wind = 0.6, shade = 0.34, nightTint = 0.5,
            smoke = Vec3(0.005, 0.0125, 0.009),
            ui = SeasonPalettes.Summer,
            rays = LightRays(1.0, 0.988, 0.3, 0.3),
            noon = mapOf(UiRole.LUM to Rgb255.fromHex("93e4de"), UiRole.ACCENT to Rgb255.fromHex("b4efe8"), UiRole.DEPTH to Rgb255.fromHex("3f86a0")),
            fireflies = 1.0,
        ),
        gain = Vec3(1.08, 1.075, 1.06), lift = Vec3(-0.04, -0.036, -0.028),
    ),
    SUMMER_2(
        "summer-2", -0.08f, Season.SUMMER, 52.0f, 5.0f,
        3.6f, 4.2f, 14.0f, 1.7f, 5.2f, 0.03f, 0.07f, 0.42f,
        floatArrayOf(1.5f, 1.45f, 0.55f, 4.5f),
        DaylightLook(
            zenith = Vec3(0.6, 0.9, 1.2), horizon = Vec3(1.05, 1.22, 1.1),
            sunColour = Vec3(4.15, 3.65, 2.5), ambient = Vec3(0.18, 0.238, 0.268),
            glow = Vec3(2.0, 0.55, 0.16), fogK = 0.0048, fogSoft = 0.24,
            exposure = 0.94, saturation = 1.1, tunedAltDeg = 51.0,
            wind = 0.6, shade = 0.34, nightTint = 0.84,
            smoke = Vec3(0.005, 0.0125, 0.009),
            ui = SeasonPalettes.Summer,
            rays = LightRays(0.96, 0.988, 0.62, 0.22),
            noon = mapOf(UiRole.LUM to Rgb255.fromHex("93e4de"), UiRole.ACCENT to Rgb255.fromHex("b4efe8"), UiRole.DEPTH to Rgb255.fromHex("3f86a0")),
            fireflies = 1.0,
        ),
        gain = Vec3(1.06, 1.055, 1.05), lift = Vec3(-0.028, -0.026, -0.018),
    ),
    AUTUMN_1(
        "autumn-1", 0.0f, Season.AUTUMN, 52.0f, 4.0f,
        1.3f, 3.0f, 7.0f, 5.2f, 4.6f, 0.026f, 0.17f, 0.62f,
        floatArrayOf(0.0f, 1.0f, 1.0f, 0.0f),
        DaylightLook(
            zenith = Vec3(0.165, 0.35, 0.69), horizon = Vec3(0.64, 0.5, 0.37),
            sunColour = Vec3(3.7, 2.45, 1.18), ambient = Vec3(0.16, 0.185, 0.235),
            glow = Vec3(1.25, 0.46, 0.15), fogK = 0.0115, fogSoft = 0.55,
            exposure = 0.72, saturation = 1.28, tunedAltDeg = 10.5,
            wind = 0.7, shade = 0.42, nightTint = 0.74,
            smoke = Vec3(0.017, 0.0098, 0.005),
            ui = SeasonPalettes.Autumn,
            rays = LightRays(0.92, 0.982, 0.5, 0.52),
            noon = mapOf(UiRole.LUM to Rgb255.fromHex("ffe6ab"), UiRole.ACCENT to Rgb255.fromHex("ffeabb"), UiRole.DEPTH to Rgb255.fromHex("8c8468")),
            afterDark = mapOf(
                UiRole.PLANE to Rgb255.fromHex("3f2a12"), UiRole.RAISED to Rgb255.fromHex("4c3417"),
                UiRole.LIFTED to Rgb255.fromHex("5d4220"), UiRole.CANVAS to Rgb255.fromHex("2f1f0d"),
            ),
        ),
    ),
    WINTER_1(
        "winter-1", 0.094f, Season.WINTER, 50.0f, -1.2f,
        1.3f, 3.0f, 9.0f, 7.6f, 1.0f, 0.0f, 0.16f, 0.5f,
        floatArrayOf(1.25f, 0.66f, 0.55f, 16.0f),
        DaylightLook(
            zenith = Vec3(0.044, 0.142, 0.4), horizon = Vec3(0.45, 0.375, 0.4),
            sunColour = Vec3(0.875, 0.55, 0.38), ambient = Vec3(0.08, 0.128, 0.218),
            glow = Vec3(0.9, 0.85, 0.3), fogK = 0.0012, fogSoft = 0.24,
            exposure = 1.05, saturation = 1.2, tunedAltDeg = 4.0,
            wind = 0.55, shade = 0.12, nightTint = 0.0,
            smoke = Vec3(0.0075, 0.0125, 0.024),
            ui = SeasonPalettes.Winter,
            noon = mapOf(UiRole.LUM to Rgb255.fromHex("e4effb"), UiRole.ACCENT to Rgb255.fromHex("eaf3fd"), UiRole.DEPTH to Rgb255.fromHex("6f96c4")),
            halo = .17, snowCover = .12,
            nightLook = NightLook(
                zenith = Vec3(.0011, .0024, .0098), horizon = Vec3(.012, .0215, .051),
                sunColour = Vec3(.144, .2376, .3816), ambient = Vec3(.0175, .0305, .061),
                glow = Vec3(.30, .16, .034), fogK = .0011, halo = .085, exposure = 1.95,
                saturation = 1.22, smoke = Vec3(.0052, .009, .0195), shade = 0.0,
                stars = .85, snowCover = .05, ui = SeasonPalettes.Winter,
            ),
        ),
    ),
    ;

    internal val defaultLook = if (base.fireflies > 0.0) base.copy(fireflies = 0.0) else base

    /** Resolve once when the sky, weather or place changes, outside the frame loop. */
    fun lookAt(sky: DaylightSky, localHour: Double, weather: WeatherVector? = null): DaylightLook {
        var look = base.copy(localHour = localHour)
        if (this == WINTER_1) {
            val high = DaylightEngine.smoothstep(7.6, 10.0, localHour) *
                (1 - DaylightEngine.smoothstep(13.6, 15.4, localHour))
            look = look.copy(
                sunColour = Vec3(.875 * (1 + .95 * high), .55 * (1 + .92 * high), .38 * (1 + .72 * high)),
                ambient = Vec3(.08 * (1 - .20 * high), .128 * (1 - .14 * high), .218 * (1 - .06 * high)),
            )
        }
        val day = DaylightEngine.applyDaylight(look, sky)
        return if (weather == null) day else WeatherCatalog.applyWeather(day, weather)
    }
}
