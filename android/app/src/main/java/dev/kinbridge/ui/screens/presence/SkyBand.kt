package dev.kinbridge.ui.screens.presence

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.SkyHour
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.DaySky
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.art.inDp
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.WeatherCatalog
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

internal enum class Falls { RAIN, SNOW }

/** One hour ahead: [x] is 0 now and 1 in a day, [y] where its warmth stands on the band, 0 at the top. */
@Immutable
internal data class SkyPoint(val x: Float, val y: Float, val at: Long, val temp: Double, val cloud: Float, val falls: Falls?, val says: String,
    /** The chance of rain, and the wind. */
    val more: String? = null,
)

internal val BandShape = RoundedCornerShape(18.dp)

/** Where the line of warmth may run, as shares of the height. */
private const val LineTop = 0.42f
private const val LineFoot = 0.80f

internal fun pointsAhead(hours: List<SkyHour>, now: Long): List<SkyPoint> {
    val ahead = hours.filter { it.temp != null && it.at >= now - HourMs && it.at <= now + DayMs }
    if (ahead.isEmpty()) return emptyList()
    // Whole degrees come in steps; the air does not.
    val warmth = ahead.indices.map { i -> ahead.subList(max(0, i - 2), minOf(ahead.size, i + 3)).mapNotNull { it.temp }.average() }
    val low = warmth.min()
    val high = warmth.max()
    // A still day is a still line, not a mountain range of half degrees.
    val span = max(6.0, high - low)
    return ahead.mapIndexed { i, hour ->
        val weather = hour.weather?.let(WeatherCatalog::weatherOf)
        val falls = if (weather == null) null else if (weather.snow > 0f) Falls.SNOW else if (weather.rain > 0f || weather.hail > 0f) Falls.RAIN else null
        val share = 0.5 + (warmth[i] - (low + high) / 2) / span
        SkyPoint(
            max(0f, (hour.at - now).toFloat() / DayMs), (LineFoot - (LineFoot - LineTop) * share).toFloat(), hour.at, hour.temp ?: 0.0, weather?.cloud ?: 0f, falls,
            Words.saySky(hour.weatherName, hour.temp).orEmpty(), Words.rainAndWind(hour),
        )
    }
}

/** The present, the warmest and the coldest hour, as far as they keep their distance. */
internal fun worthSaying(points: List<SkyPoint>): List<SkyPoint> {
    val said = mutableListOf(points.first())
    for (point in listOf(points.maxBy { it.temp }, points.minBy { it.temp })) if (point.x < 0.94f && said.all { abs(it.x - point.x) > 0.14f }) said += point
    return said
}

/** 现在 and the next midnight, morning, noon and evening; one that would touch 现在 or the end is left out. */
internal fun quartersAhead(now: Long, zone: ZoneId): List<Pair<Float, Long?>> {
    val clock = Instant.ofEpochMilli(now).atZone(zone)
    val hour = clock.hour + clock.minute / 60f
    return listOf(0f to null) + (1..4).map { (floor(hour / 6f) + it) * 6f - hour }.filter { it > 4f && it < 22.4f }
        .map { away -> away / 24f to clock.withMinute(0).withSecond(0).withNano(0).plusHours(((hour + away) - clock.hour).toLong()).toInstant().toEpochMilli() }
}

/** Above this a dark word is easier to read on the sky than a light one. */
private const val Bright = 0.24f

private fun colourAt(row: IntArray, x: Float): Color {
    val place = x.coerceIn(0f, 1f) * (row.size - 1)
    val i = place.toInt().coerceAtMost(row.size - 2)
    return mix(Color(row[i]), Color(row[i + 1]), place - i)
}

internal fun isBrightAt(sky: DaySky, point: SkyPoint): Boolean =
    mix(colourAt(sky.top, point.x), colourAt(sky.low, point.x), (point.y - 0.18f).coerceIn(0f, 1f)).luminance() > Bright

/** Drops fall where they always fell: a picture that is painted twice must not flicker. */
private fun scatter(seed: Float): Float = (sin(seed * 127.1f) * 43758.547f).let { it - floor(it) }

/** The two rows of colours stretched over the band: soft in both directions. */
private class BandBrush(sky: DaySky, width: Float, height: Float) : ShaderBrush() {
    private val shader: Shader = run {
        val picture = Bitmap.createBitmap(sky.top + sky.low, sky.top.size, 2, Bitmap.Config.ARGB_8888)
        ImageShader(picture.asImageBitmap()).apply {
            setLocalMatrix(
                Matrix().apply {
                    setTranslate(-0.5f, -0.3f)
                    postScale(width / (sky.top.size - 1), height / 1.4f)
                },
            )
        }
    }

    override fun createShader(size: Size): Shader = shader
}

/** Paints the band once; nothing on it moves. Measures in dp. */
internal class BandPainter(
    private val sky: DaySky, private val points: List<SkyPoint>, private val colors: LivingGlassColors, private val width: Float, private val height: Float,
) {
    private val ground = BandBrush(sky, width, height)
    private val clouds = Glow(CloudLight)
    private val nightClouds = Glow(CloudAtNight)
    private val line = Path().apply {
        moveTo(0f, points.first().y * height)
        points.forEachIndexed { i, point ->
            val x = points.getOrNull(i + 1)?.x ?: 1f
            val y = points.getOrNull(i + 1)?.y ?: point.y
            quadraticTo(point.x * width, point.y * height, (point.x + x) / 2f * width, (point.y + y) / 2f * height)
        }
        lineTo(width, points.last().y * height)
    }
    private val fall = Stroke(0.8f, cap = StrokeCap.Round)
    private val shade = Stroke(5f, cap = StrokeCap.Round)
    private val strokes = listOf(Stroke(9f, cap = StrokeCap.Round) to 0.16f, Stroke(4f, cap = StrokeCap.Round) to 0.30f)
    private val core = Stroke(1.8f, cap = StrokeCap.Round)

    fun paint(scope: DrawScope) = with(scope) {
        inDp { _, _ ->
            drawRect(ground, size = Size(width, height))
            stars()
            for (point in points) weather(point)
            translate(top = 1.5f) { drawPath(line, colors.void, 0.22f, shade) }
            for ((stroke, light) in strokes) drawPath(line, colors.lum, light, stroke)
            drawPath(line, colors.spec, 0.95f, core)
        }
    }

    private fun DrawScope.stars() {
        for (i in 0 until 46) {
            val x = scatter(i + 1f)
            val night = sky.starlightAt(x)
            if (night < 0.45f) continue
            drawCircle(colors.spec, 0.5f + 0.6f * scatter(i + 7f), Offset(x * width, scatter(i + 51f) * height * 0.5f), night * (0.25f + 0.6f * scatter(i + 99f)))
        }
    }

    private fun DrawScope.weather(point: SkyPoint) {
        val x = point.x * width
        val wide = width / 24f
        if (point.cloud > 0.25f) drawGlow(if (sky.starlightAt(point.x) > 0.4f) nightClouds else clouds, x, height * 0.10f, wide * 1.7f, point.cloud * 0.55f)
        if (point.falls == null) return
        val seed = (point.at / HourMs % 1000).toFloat()
        for (i in 0 until 6) {
            val at = Offset(x + (scatter(seed + i * 3.7f) - 0.5f) * wide, height * (0.16f + scatter(seed + i * 9.1f) * 0.7f))
            if (point.falls == Falls.SNOW) drawCircle(colors.spec, 1f, at, 0.6f)
            else drawLine(colors.spec, at, at + Offset(-1.6f, 6f), fall.width, StrokeCap.Round, alpha = 0.5f)
        }
    }

    private companion object {
        val CloudLight = Color(196, 204, 212)
        val CloudAtNight = Color(82, 92, 112)
    }
}
