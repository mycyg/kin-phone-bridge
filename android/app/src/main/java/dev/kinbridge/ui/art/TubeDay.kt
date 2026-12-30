package dev.kinbridge.ui.art

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import dev.kinbridge.ui.scene.AstronomySnapshot
import dev.kinbridge.ui.scene.OfflineAstronomy
import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.scene.hourOf
import dev.kinbridge.ui.theme.WeatherVector
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private const val DayMinutes = 1440
private const val MinutesPerSample = 20
internal const val HeightSamples = DayMinutes / MinutesPerSample + 1

/** One day as light: the colours of its sky, the ways of sun and moon across it, and when they come and go. */
@Immutable
class TubeDay internal constructor(
    internal val sky: DaySky,
    /** Degrees above the horizon, every twenty minutes, both midnights included. */
    internal val sunHeights: FloatArray,
    internal val moonHeights: FloatArray,
    /** Hours of the day, or null where it does not happen on this day. */
    val sunrise: Float?,
    val sunset: Float?,
    val moonrise: Float?,
    val moonset: Float?,
    val moonPhase: Float,
) {
    internal fun sunHeightAt(minute: Float): Float {
        val i = (minute / MinutesPerSample).coerceIn(0f, HeightSamples - 1.001f)
        val k = i.toInt()
        return sunHeights[k] + (sunHeights[k + 1] - sunHeights[k]) * (i - k)
    }
}

/** The day of [astronomy] over [scene]. Worked out anew only for another day, place, season or weather. */
@Composable
fun rememberTubeDay(
    astronomy: AstronomySnapshot, scene: SceneId, weather: WeatherVector?, zone: ZoneId = ZoneId.systemDefault(),
): TubeDay = remember(astronomy.date, astronomy.latitude, astronomy.longitude, scene, weather, zone) {
    tubeDayOf(astronomy, scene, weather, zone)
}

internal fun tubeDayOf(a: AstronomySnapshot, scene: SceneId, weather: WeatherVector?, zone: ZoneId): TubeDay {
    val start = a.date.atStartOfDay(zone).toInstant().toEpochMilli()
    fun heights(at: (Long) -> Double) = FloatArray(HeightSamples) { at(start + it * MinutesPerSample * 60_000L).toFloat() }
    fun hour(ms: Long?): Float? = ms?.let { hourOf(it, zone).toFloat() }
    return TubeDay(
        sky = daySkyOf(scene, a, zone, weather),
        sunHeights = heights { OfflineAstronomy.sunAt(it, a.latitude, a.longitude).altDeg },
        moonHeights = heights { OfflineAstronomy.moonAt(it, a.latitude, a.longitude).altDeg },
        sunrise = hour(a.sunriseMs), sunset = hour(a.sunsetMs), moonrise = hour(a.moonriseMs), moonset = hour(a.moonsetMs),
        moonPhase = a.moonPhase.phase.toFloat(),
    )
}

/** What the sky does at [minute], in words, when nobody has anything better to say about that hour. */
fun skyWords(minute: Int, day: TubeDay): String {
    val hour = minute / 60f
    fun near(at: Float?) = at != null && abs(hour - at) < 0.15f
    val rise = day.sunrise
    val set = day.sunset
    return when {
        near(rise) -> "太阳出来了"
        near(set) -> "太阳落下去了"
        near(day.moonrise) -> "月亮升起来了"
        near(day.moonset) -> "月亮落下去了"
        rise == null || set == null -> ""
        hour < rise -> "离天亮还有 " + spanWords(rise - hour)
        hour < set -> "离天黑还有 " + spanWords(set - hour)
        else -> "天黑了 " + spanWords(hour - set)
    }
}

/** A stretch of time with one unit. */
internal fun spanWords(hours: Float): String {
    val minutes = max(1, (hours * 60f).roundToInt())
    return if (minutes < 60) "$minutes 分钟" else "${(minutes / 60f).roundToInt()} 小时"
}

/** Where things stand in and on the tube, in dp. */
internal class TubePlan(val width: Float, val height: Float) {
    /** The light keeps this far from both ends, where the glass curves. */
    val pad: Float = (height * 0.21f).roundToInt().toFloat()
    val ground: Float = height * 0.765f

    fun x(minute: Float): Float = pad + minute / DayMinutes * (width - 2f * pad)

    fun minuteAt(x: Float): Float = ((x - pad) / (width - 2f * pad) * DayMinutes).coerceIn(0f, DayMinutes - 1f)

    fun y(degrees: Float): Float = ground - degrees * (ground - height * 0.1f) / 73f
}

/** Drops that would touch take the next line up; there are three. [xs] in the order of the day. */
internal fun lanesFor(xs: FloatArray, room: Float): IntArray {
    val last = FloatArray(3) { -999f }
    return IntArray(xs.size) { i ->
        var lane = last.indexOfFirst { xs[i] - it >= room }
        if (lane < 0) lane = last.indices.minBy { last[it] }
        last[lane] = xs[i]
        lane
    }
}

/** Which of the marks under the tube have room, in the order of their importance. */
internal fun marksWithRoom(xs: List<Float?>, room: Float): BooleanArray {
    val taken = ArrayList<Float>(xs.size)
    return BooleanArray(xs.size) { i ->
        val x = xs[i]
        val fits = x != null && taken.none { abs(it - x) < room }
        if (fits) taken.add(x!!)
        fits
    }
}
