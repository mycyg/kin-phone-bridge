package dev.kinbridge.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.*
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.scene.*
import dev.kinbridge.ui.theme.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.geometry.*
import androidx.compose.ui.input.pointer.pointerInput
import java.time.ZoneId
import kotlin.math.*

@Composable internal fun DaylightBandCanvas(a: AstronomySnapshot, hourly: List<HourlyUi>, timeline: DayTimelineState,
    hour: Float, scrub: (Float?) -> Unit) {
    val c = glassColors
    val zone = ZoneId.systemDefault()
    val m = DaylightBandMath
    fun local(ms: Long) = m.hour(ms, zone)
    val rise = a.sunriseMs?.let(::local)
    val set = a.sunsetMs?.let(::local)
    val sun = m.spans(rise, set, a.isPolarDay)
    val moon = m.spans(a.moonriseMs?.let(::local), a.moonsetMs?.let(::local), a.isMoonUp)
    val forecasts = remember(hourly, a.date, zone) {
        hourly.mapNotNull { w -> m.hourAt(w.at, a.date, zone)?.let { it to w } }.sortedBy { it.first }
    }
    val events = remember(timeline.events, a.date, zone) {
        timeline.events.mapNotNull { m.hourAt(it.at, a.date, zone) }
    }
    var width by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val clusters = remember(events, width, density) {
        m.cluster(events, with(density) { 12.dp.toPx() } / width.coerceAtLeast(1))
    }
    val altitudes = remember(a.date, a.latitude, a.longitude, zone) {
        (0..48).map { half ->
            val ms = a.date.atStartOfDay().plusMinutes(half * 30L).atZone(zone).toInstant().toEpochMilli()
            OfflineAstronomy.sunAt(ms, a.latitude, a.longitude).altDeg.toFloat()
        }
    }
    val sky = remember(altitudes, c.void, c.warn, c.info) {
        Brush.horizontalGradient(altitudes.map { alt ->
            val horizon = lerp(c.void, c.warn, ((alt + 12f) / 12f).coerceIn(0f, 1f))
            lerp(horizon, c.info, (alt / 12f).coerceIn(0f, 1f))
        })
    }
    val shade = remember(c.void) { Brush.verticalGradient(listOf(c.void.copy(.12f), c.void.copy(.85f))) }
    val golden = listOfNotNull(a.goldenMorning, a.goldenEvening).flatMap {
        m.spans(local(it.startMs), local(it.endMs))
    }
    val orbit = moon.maxByOrNull { it.right - it.left }
    val temps = remember(forecasts) { forecasts.mapNotNull { it.second.tempC } }
    val low = temps.minOrNull() ?: 0.0
    val range = max(1.0, (temps.maxOrNull() ?: 0.0) - low)
    val labels = remember(forecasts) { forecasts.map { point -> point.second.tempC?.let { "${it.roundToInt()}°" } } }
    val paint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    val current = forecasts.lastOrNull { it.first <= hour }?.second
    val latest by rememberUpdatedState(scrub)
    DisposableEffect(a.date) { onDispose { latest(null) } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Words(timeLabel(hour), Modifier.weight(1f), type.title3.withNumerals())
        Hint(current?.let { slugToWeather35(it.weather) + (it.tempC?.let { t -> " ${t.roundToInt()}°" } ?: "") }.orEmpty())
        Hint("  ·  " + a.moonPhase.slug.labelZh)
    }
    Canvas(Modifier.fillMaxWidth().height(132.dp).onSizeChanged { width = it.width }.clip(RoundedCornerShape(18.dp)).pointerInput(a.date) {
        detectHorizontalDragGestures(onDragStart = { latest(m.scrub(it.x, size.width.toFloat())) },
            onDragEnd = { latest(null) }, onDragCancel = { latest(null) }) { change, _ ->
            change.consume()
            latest(m.scrub(change.position.x, size.width.toFloat()))
        }
    }) {
        val w = size.width
        val h = size.height
        fun x(at: Float) = m.fraction(at) * w
        drawRect(sky)
        drawRect(shade)
        fun track(span: DaylightBandMath.Span, y: Float, color: Color) =
            drawLine(color, Offset(span.left * w, h * y), Offset(span.right * w, h * y), 3.dp.toPx())
        sun.fastForEach { track(it, .46f, c.warn) }
        moon.fastForEach { track(it, .15f, c.spec.copy(.75f)) }
        golden.fastForEach {
            drawRect(c.warn.copy(.38f), Offset(it.left * w, 0f), Size((it.right - it.left) * w, h))
        }
        fun edge(at: Float) = drawLine(c.warn, Offset(x(at), 0f), Offset(x(at), h * .56f), 1.5.dp.toPx())
        rise?.let { edge(it) }
        set?.let { edge(it) }
        val radius = 11.dp.toPx()
        val center = Offset(((orbit?.let { (it.left + it.right) / 2 } ?: .09f) * w).coerceIn(radius, max(radius, w - radius)), h * .15f)
        drawCircle(c.void, radius, center)
        val phase = a.moonPhase.slug.ordinal
        val terminator = cos(phase * PI / 4).toFloat()
        for (dy in -radius.toInt()..radius.toInt()) {
            val dx = sqrt(max(0f, radius * radius - dy * dy))
            val left = if (phase <= 4) dx * terminator else -dx
            val right = if (phase <= 4) dx else -dx * terminator
            if (right > left) drawLine(c.spec, center + Offset(left, dy.toFloat()), center + Offset(right, dy.toFloat()), 1.3f)
        }
        paint.textSize = 10.sp.toPx()
        paint.color = c.ink.toArgb()
        forecasts.fastForEachIndexed { i, (at, forecast) ->
            val y = h * (.75f - .16f * (((forecast.tempC ?: low) - low) / range).toFloat())
            val change = forecasts.getOrNull(i - 1)?.second?.weather != forecast.weather
            drawCircle(if (change) c.warn else c.lum, (if (change) 3 else 2).dp.toPx(), Offset(x(at), y))
            if (i % 4 == 0) labels[i]?.let {
                drawContext.canvas.nativeCanvas.drawText(it, x(at).coerceIn(w * .05f, w * .95f), y - 6.dp.toPx(), paint)
            }
        }
        clusters.fastForEach {
            drawCircle(c.lum, (3 + min(it.count, 4)).dp.toPx(), Offset(it.center * w, .89f * h))
        }
        drawLine(c.spec, Offset(x(hour), 0f), Offset(x(hour), h), 1.5.dp.toPx())
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        listOf("00:00", "06", "12", "18", "24:00").forEach { Hint(it) }
    }
    Hint(listOfNotNull(rise?.let { "日出 " + timeLabel(it) }, set?.let { "日落 " + timeLabel(it) },
        if (a.isPolarDay) "极昼" else if (a.isPolarNight) "极夜" else null).joinToString("   "))
    timeline.near(hour)?.let { Words(it.headline) }
    if (forecasts.isNotEmpty()) Strip {
        forecasts.forEach { (at, item) ->
            Hint(timeLabel(at) + "  " + slugToWeather35(item.weather) + (item.tempC?.let { " ${it.roundToInt()}°" } ?: ""),
                Modifier.glassWell(c, 14.dp).padding(9.dp))
        }
    }
}
