package dev.kinbridge.ui.screens.settings

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import dev.kinbridge.ui.art.smoothBetween
import dev.kinbridge.ui.scene.AstronomySnapshot
import dev.kinbridge.ui.scene.OfflineAstronomy
import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.scene.SeasonLight
import dev.kinbridge.ui.scene.litBy
import dev.kinbridge.ui.theme.ColourConfig
import dev.kinbridge.ui.theme.ColourWay
import dev.kinbridge.ui.theme.OklchColorMath
import dev.kinbridge.ui.theme.Rgb255
import dev.kinbridge.ui.theme.Season
import dev.kinbridge.ui.theme.SeasonPalettes
import dev.kinbridge.ui.theme.buildSkyAndMoon
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

private const val LatestHour = 23.98f

/** The place that stands for a season, the month it begins with north of the equator, and how long it lasts. */
internal enum class YearSeason(val scene: SceneId, val month: Int, val days: Int) {
    SPRING(SceneId.SPRING_1, 3, 92), SUMMER(SceneId.SUMMER_1, 6, 92), AUTUMN(SceneId.AUTUMN_1, 9, 91), WINTER(SceneId.WINTER_1, 12, 90);

    val season: Season get() = scene.season
}

/** Where and in which year all this is. */
@Immutable
internal data class YearPlace(val lat: Double, val lon: Double, val zone: ZoneId, val year: Int)

/** A moment of the year: a season, how many days into it, and the hour. */
@Immutable
internal data class YearMoment(val season: YearSeason, val day: Float, val hour: Float) {
    companion object {
        /** Where a day of the calendar lies; a place held out of its season stands in the middle of it. */
        fun of(date: LocalDate, hour: Float, season: Season): YearMoment {
            val one = YearSeason.entries.first { it.season == season }
            val from = LocalDate.of(if (one.month > date.monthValue) date.year - 1 else date.year, one.month, 1)
            val passed = ChronoUnit.DAYS.between(from, date).toInt()
            return YearMoment(one, if (passed in 0..one.days) passed.toFloat() else one.days / 2f, hour)
        }
    }
}

/** The light and the shade the app wears at a moment, and how much light stands behind its glass: by day the one shows, by night the other. */
internal class YearColour(val light: Rgb255, val shade: Rgb255, val lamp: Float)

/** One day of a season, with what has to be known of its sky only once. */
private class YearDay(private val season: YearSeason, day: Float, private val place: YearPlace) {
    private val sky: AstronomySnapshot = LocalDate.of(place.year, season.month, 1).plusDays(day.toLong()).let { date ->
        OfflineAstronomy.computeAstronomy(place.lat, place.lon, place.zone, date.atTime(12, 0).atZone(place.zone).toInstant().toEpochMilli())
    }
    private val light = SeasonLight.of(season.season, sky, place.zone)

    fun at(hour: Float): YearColour {
        val then = hour.coerceAtMost(LatestHour)
        val above = buildSkyAndMoon(sky, place.zone, then).litBy(light).sky
        val ui = season.scene.lookAt(above, then.toDouble()).ui ?: SeasonPalettes.of(season.season)
        return YearColour(ui.lum, ui.depth, 0.16f + 0.84f * smoothBetween(-9f, 12f, above.altDeg.toFloat()))
    }
}

/** What the app would wear at [moment], as a colour of one's own. */
internal fun wornAt(moment: YearMoment, place: YearPlace, kept: ColourConfig): ColourConfig {
    val colour = YearDay(moment.season, moment.day, place).at(moment.hour)
    return OklchColorMath.fromColors(colour.light, colour.shade, kept).copy(way = ColourWay.OWN, light = true)
}

/** The colours of a whole year: four seasons, day after day down, midnight to midnight across. */
internal class YearColours private constructor(private val rows: List<List<List<YearColour>>>) {
    /**
     * Each season as a small picture that is stretched over its field.
     *
     * @param hours false: the hour is not to change the colour, so each season has just one.
     * @param strength how much colour there is, in percent.
     */
    fun pictures(hours: Boolean, strength: Double): List<Bitmap> {
        val known = HashMap<Rgb255, Rgb255>()
        fun tinted(colour: Rgb255) = if (strength == 100.0) colour else known.getOrPut(colour) {
            OklchColorMath.rgbToOklch(colour).let { OklchColorMath.oklchToRgb(it.l, it.c * strength / 100.0, it.h) }
        }
        return rows.mapIndexed { index, days ->
            val flat = SeasonPalettes.of(YearSeason.entries[index].season).let { YearColour(it.lum, it.depth, 1f) }
            val columns = if (hours) days.first().size else 2
            val lines = if (hours) days else listOf(listOf(flat, flat))
            val pixels = IntArray(columns * lines.size)
            lines.forEachIndexed { y, line ->
                line.forEachIndexed { x, one ->
                    val a = tinted(one.light)
                    val b = tinted(one.shade)
                    fun channel(light: Int, shade: Int) = (shade + (light - shade) * one.lamp).roundToInt().coerceIn(0, 255)
                    pixels[y * columns + x] = (0xFF shl 24) or (channel(a.r, b.r) shl 16) or (channel(a.g, b.g) shl 8) or channel(a.b, b.b)
                }
            }
            Bitmap.createBitmap(pixels, columns, lines.size, Bitmap.Config.ARGB_8888)
        }
    }

    companion object {
        /** Costs a few thousand skies when it is [fine]: never in a frame. */
        fun of(place: YearPlace, fine: Boolean): YearColours {
            val days = if (fine) 6 else 1
            val columns = if (fine) 65 else 25
            return YearColours(
                YearSeason.entries.map { season ->
                    List(days) { row ->
                        val day = YearDay(season, (row + 0.5f) / days * season.days, place)
                        List(columns) { day.at(it * 24f / (columns - 1)) }
                    }
                },
            )
        }
    }
}
