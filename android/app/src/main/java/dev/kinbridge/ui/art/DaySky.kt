package dev.kinbridge.ui.art

import dev.kinbridge.ui.scene.AstronomySnapshot
import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.scene.SeasonLight
import dev.kinbridge.ui.scene.litBy
import dev.kinbridge.ui.scene.sunHours
import dev.kinbridge.ui.theme.DaylightEngine
import dev.kinbridge.ui.theme.DaylightLook
import dev.kinbridge.ui.theme.Season
import dev.kinbridge.ui.theme.Vec3
import dev.kinbridge.ui.theme.WeatherCatalog
import dev.kinbridge.ui.theme.WeatherVector
import dev.kinbridge.ui.theme.buildSkyAndMoon
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** One column for every half hour, both midnights included. */
internal const val SkyColumns = 49

/**
 * The colours of the sky through one day, from midnight to midnight: [top] overhead, [low] at the
 * horizon, as opaque ARGB. [starlight] says how clearly stars show in each column.
 */
internal class DaySky(val top: IntArray, val low: IntArray, val starlight: FloatArray) {
    fun starlightAt(share: Float): Float =
        starlight[(share * (starlight.size - 1)).roundToInt().coerceIn(0, starlight.size - 1)]
}

/**
 * The open sky of each season. The places themselves are set brighter, as a camera is in a wood; a
 * band of nothing but sky would burn out with that.
 */
private fun openSkyOf(scene: SceneId): DaylightLook = when (scene.season) {
    Season.SPRING -> scene.base.copy(
        zenith = Vec3(0.085, 0.195, 0.440), horizon = Vec3(0.600, 0.405, 0.405), sunColour = Vec3(3.3, 2.10, 1.28),
        ambient = Vec3(0.150, 0.195, 0.285), glow = Vec3(1.25, 0.50, 0.150), exposure = 0.74, tunedAltDeg = 13.0,
    )
    Season.SUMMER -> scene.base.copy(
        zenith = Vec3(0.34, 0.60, 0.40), horizon = Vec3(0.098, 0.205, 0.142), sunColour = Vec3(3.1, 2.85, 1.70),
        ambient = Vec3(0.088, 0.168, 0.122), glow = Vec3(2.6, 1.05, 0.30), exposure = 0.86, tunedAltDeg = 51.0,
    )
    Season.AUTUMN, Season.WINTER -> scene.base
}

private class SkyMoment(val look: DaylightLook) {
    private val glow = look.glow.y * 0.035
    val top: Vec3 = film(look.zenith, look.exposure)
    val low: Vec3 = film(
        Vec3(
            look.horizon.x + look.sunColour.x * glow,
            look.horizon.y + look.sunColour.y * glow * 0.9,
            look.horizon.z + look.sunColour.z * glow * 0.8,
        ),
        look.exposure,
    )
}

/** Light as film would show it: 0..255 per channel. */
internal fun film(light: Vec3, exposure: Double): Vec3 {
    fun channel(value: Double): Double {
        val x = max(0.0, value * exposure * 1.35)
        val y = x * (2.51 * x + 0.03) / (x * (2.43 * x + 0.59) + 0.14)
        return 255.0 * min(1.0, y).pow(1.0 / 2.2)
    }
    return Vec3(channel(light.x), channel(light.y), channel(light.z))
}

private fun brightness(c: Vec3): Double = 0.21 * c.x + 0.72 * c.y + 0.07 * c.z

/** In the wood the night is blue-green. */
private val WoodNightTop = Vec3(22.0, 44.0, 68.0)
private val WoodNightLow = Vec3(36.0, 72.0, 98.0)

/**
 * The sky over [scene] on the day of [astronomy], in [weather]. Costs about a hundred skies: work it
 * out once for a day and a weather, not in a frame.
 */
internal fun daySkyOf(scene: SceneId, astronomy: AstronomySnapshot, zone: ZoneId, weather: WeatherVector?): DaySky {
    val open = openSkyOf(scene)
    val season = SeasonLight.of(scene.season, astronomy, zone)

    fun at(hour: Double): SkyMoment {
        val clamped = hour.coerceIn(0.0, 23.98)
        val sky = buildSkyAndMoon(astronomy, zone, clamped.toFloat()).litBy(season).sky
        val look = if (scene.season == Season.WINTER) {
            scene.lookAt(sky, clamped)
        } else {
            DaylightEngine.applyDaylight(open.copy(localHour = clamped), sky)
        }
        return SkyMoment(if (weather == null) look else WeatherCatalog.applyWeather(look, weather))
    }

    // Under snow clouds a lit town keeps the night pale. Here night has to stay the darker end of the
    // day, so it may be about half as bright as the brighter dusk and no more.
    val sun = astronomy.sunHours(zone)
    val dusk = if (sun == null) 24.0 else {
        maxOf(24.0, brightness(at(sun.rise - 0.6).low), brightness(at(sun.set + 0.6).low))
    }
    val isOvercast = weather != null && weather.cloud > 0.6

    fun settle(colour: Vec3, most: Double, woodNight: Vec3, look: DaylightLook): Int {
        var c = colour
        val night = look.night
        val over = brightness(c) / most
        if (night > 0.7 && over > 1.0) c *= 1.0 / over
        val plane = look.ui?.plane
        if (isOvercast && night > 0.15 && plane != null) {
            // The clouds take the colour of the place, not that of the street lamps.
            val tint = Vec3(plane.r.toDouble(), plane.g.toDouble(), plane.b.toDouble())
            c = c.mixedWith(tint * (brightness(c) / max(1.0, brightness(tint))), 0.62 * night)
        }
        if (scene.season == Season.SUMMER) c = c.mixedWith(woodNight, 0.8 * night)
        return argb(c)
    }

    val top = IntArray(SkyColumns)
    val low = IntArray(SkyColumns)
    val stars = FloatArray(SkyColumns)
    for (i in 0 until SkyColumns) {
        val moment = at(i / 2.0)
        top[i] = settle(moment.top, dusk * 0.46, WoodNightTop, moment.look)
        low[i] = settle(moment.low, dusk * 0.62, WoodNightLow, moment.look)
        stars[i] = (moment.look.night * min(1.0, moment.look.stars * 1.2)).toFloat()
    }
    return DaySky(top, low, stars)
}

private fun argb(c: Vec3): Int {
    fun channel(value: Double) = value.roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (channel(c.x) shl 16) or (channel(c.y) shl 8) or channel(c.z)
}
