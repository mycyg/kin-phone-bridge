package dev.kinbridge.ui.screens.presence

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.SkyHour
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.DaySky
import dev.kinbridge.ui.art.daySkyOf
import dev.kinbridge.ui.art.readAlong
import dev.kinbridge.ui.glass.LocalRimAngle
import dev.kinbridge.ui.glass.livingGlassRim
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.scene.AstronomySnapshot
import dev.kinbridge.ui.scene.OfflineAstronomy
import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val BandHeight = 104.dp
private const val LingerMs = 1500L

/** The sky of the coming day and night, from this half hour to the same one tomorrow. */
internal fun skyAhead(scene: SceneId, astronomy: AstronomySnapshot, now: Long, zone: ZoneId): DaySky {
    val clock = Instant.ofEpochMilli(now).atZone(zone).toLocalTime()
    val from = ((clock.hour + clock.minute / 60f) * 2).roundToInt()
    val today = daySkyOf(scene, astronomy, zone, null)
    val tomorrow = daySkyOf(scene, OfflineAstronomy.computeAstronomy(astronomy.latitude, astronomy.longitude, zone, now + DayMs), zone, null)
    val last = today.top.size - 1
    fun joined(a: IntArray, b: IntArray) = a.copyOfRange(from, last) + b.copyOfRange(0, from + 1)
    return DaySky(joined(today.top, tomorrow.top), joined(today.low, tomorrow.low), today.starlight.copyOfRange(from, last) + tomorrow.starlight.copyOfRange(0, from + 1))
}

/** The next twenty-four hours as one band of light: the sky as it will be, clouds and rain in it, and the warmth as a line. A finger reads an hour. */
@Composable
internal fun SkyAhead(hours: List<SkyHour>, astronomy: AstronomySnapshot, scene: SceneId, now: Long, zone: ZoneId, modifier: Modifier = Modifier) {
    val points = remember(hours, now) { pointsAhead(hours, now) }
    if (points.size < 2) return
    val sky by produceState<DaySky?>(null, scene, astronomy.date, astronomy.latitude, astronomy.longitude, now / (HourMs / 2)) {
        value = withContext(Dispatchers.Default) { skyAhead(scene, astronomy, now, zone) }
    }
    val haptics = rememberLivingGlassHaptics()
    var read by remember(points) { mutableIntStateOf(-1) }
    var isHeld by remember { mutableStateOf(false) }
    LaunchedEffect(isHeld, read) {
        if (isHeld || read < 0) return@LaunchedEffect
        delay(LingerMs)
        read = -1
    }
    fun look(share: Float) {
        val near = points.indices.minBy { abs(points[it].x - share) }
        if (near != read) haptics.lowTick()
        read = near
    }
    val said = points.getOrNull(read)
    Column(
        modifier
            .fillMaxWidth()
            .pointerInput(points) {
                awaitEachGesture {
                    isHeld = true
                    val stays = readAlong(awaitFirstDown()) { look(it / size.width) }
                    isHeld = false
                    if (!stays) read = -1
                }
            }
            .clearAndSetSemantics {
                contentDescription = "未来 24 小时天气"
                stateDescription = (said ?: points.first()).let { listOfNotNull(Words.sayTime(it.at, zone), it.says, it.more).joinToString("，") }
            },
    ) {
        Band(sky, points, said)
        HoursBelow(points, said, now, zone)
    }
}

@Composable
private fun Band(sky: DaySky?, points: List<SkyPoint>, said: SkyPoint?) {
    val colors = glassColors
    val measurer = rememberTextMeasurer()
    val figures = type.title3.withNumerals().copy(fontSize = 18.sp, lineHeight = 21.sp)
    val shown = remember(points, said) { if (said == null) worthSaying(points) else listOf(said) }
    val eye = colors.spec
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(BandHeight)
            .livingGlassRim(colors, LocalRimAngle.current, 18.dp)
            .clip(BandShape)
            .drawWithCache {
                val painter = sky?.let { BandPainter(it, points, colors, size.width / density, size.height / density) }
                onDrawBehind { painter?.paint(this) }
            }
            .drawBehind {
                if (said != null) drawLine(eye, Offset(said.x * size.width, said.y * size.height), Offset(said.x * size.width, size.height), 1.25.dp.toPx(), alpha = 0.8f)
            }
            .drawWithCache {
                val words = shown.map { point ->
                    val isBright = sky != null && isBrightAt(sky, point)
                    val ink = figures.copy(color = if (isBright) colors.void else colors.spec)
                    point to measurer.measure(Words.sayDegrees(point.temp).orEmpty(), ink)
                }
                onDrawBehind {
                    for ((point, word) in words) drawText(word, topLeft = above(point, word, size.width, size.height, 7.dp.toPx()))
                }
            },
    )
}

/** Over its point on the line, but never over the edge of the band. */
private fun above(point: SkyPoint, word: TextLayoutResult, width: Float, height: Float, gap: Float): Offset {
    val x = (point.x * width - word.size.width / 2f).coerceIn(gap * 1.6f, width - word.size.width - gap * 1.6f)
    return Offset(x, (point.y * height - word.size.height - gap).coerceAtLeast(2f))
}

/** The number already stands on the line. */
private val degrees = Regex("""\s*-?\d+°$""")

/** 现在, and the quarters of the day; under a finger the hour it reads. */
@Composable
private fun HoursBelow(points: List<SkyPoint>, said: SkyPoint?, now: Long, zone: ZoneId) {
    val measurer = rememberTextMeasurer()
    val style = type.small.withNumerals().copy(color = if (said == null) glassColors.ink2 else glassColors.ink)
    val words = remember(points, said, now) {
        if (said != null) listOf(said.x to "${Words.sayTime(said.at, zone)}  ${listOfNotNull(said.says?.replace(degrees, "")?.ifEmpty { null }, said.more).joinToString("，")}")
        else quartersAhead(now, zone).map { (x, at) -> x to if (at == null) "现在" else Words.sayTime(at, zone) }
    }
    val tall = with(LocalDensity.current) { 22.sp.toDp() }
    Spacer(
        Modifier.fillMaxWidth().height(tall).drawWithCache {
            val set = words.map { (x, text) ->
                val word = measurer.measure(text, style)
                Offset((x * size.width - word.size.width / 2f).coerceIn(0f, size.width - word.size.width), size.height - word.size.height) to word
            }
            onDrawBehind { for ((place, word) in set) drawText(word, topLeft = place) }
        },
    )
}
