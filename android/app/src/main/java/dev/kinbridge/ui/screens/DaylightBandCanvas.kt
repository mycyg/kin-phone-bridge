package dev.kinbridge.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import dev.kinbridge.ui.DayTimelineState
import dev.kinbridge.ui.DaylightBandMath
import dev.kinbridge.ui.HourlyUi
import dev.kinbridge.ui.art.DropKind
import dev.kinbridge.ui.art.LightTube
import dev.kinbridge.ui.art.TubeDrop
import dev.kinbridge.ui.art.rememberTubeDay
import dev.kinbridge.ui.art.skyWords
import dev.kinbridge.ui.glass.LocalPlaceNow
import dev.kinbridge.ui.scene.AstronomySnapshot
import dev.kinbridge.ui.theme.slugToWeather35
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** What of a day comes from her. Everything else on it is yours. */
private val FromHer = setOf("diary", "dream", "letter", "note", "explore", "creation", "sticker")

/** The day of the calendar as light: its sky, its hours under a finger, and what it holds as drops on it. */
@Composable
internal fun DaylightBandCanvas(
    a: AstronomySnapshot, hourly: List<HourlyUi>, timeline: DayTimelineState, scrub: (Float?) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val place = LocalPlaceNow.current
    val day = rememberTubeDay(a, place.scene, place.weather, zone)
    val latest by rememberUpdatedState(scrub)
    DisposableEffect(a.date) { onDispose { latest(null) } }
    val drops = remember(timeline.events, a.date, zone) {
        timeline.events.mapNotNull { event ->
            val hour = DaylightBandMath.hourAt(event.at, a.date, zone) ?: return@mapNotNull null
            TubeDrop(event.id, (hour * 60f).roundToInt().coerceIn(0, 1439), event.headline, if (event.kind in FromHer) DropKind.HERS else DropKind.YOURS, isFixed = true)
        }
    }
    val weather = remember(hourly, a.date, zone) {
        hourly.mapNotNull { w -> DaylightBandMath.hourAt(w.at, a.date, zone)?.let { it to w } }
    }
    LightTube(
        day, minuteNow(a.date, zone), drops = drops, onRead = { latest(it) },
        words = { minute, drop -> drop?.label ?: weatherWords(minute / 60f, weather) ?: skyWords(minute, day) },
    )
}

private fun weatherWords(hour: Float, weather: List<Pair<Float, HourlyUi>>): String? {
    val (at, near) = weather.minByOrNull { abs(it.first - hour) } ?: return null
    if (abs(at - hour) > 1.6f) return null
    return slugToWeather35(near.weather) + near.tempC?.let { " ${it.roundToInt()}°" }.orEmpty()
}

/** The minute of the clock, when [date] is today. */
@Composable
private fun minuteNow(date: LocalDate, zone: ZoneId): Int? {
    fun read() = if (LocalDate.now(zone) == date) LocalTime.now(zone).let { it.hour * 60 + it.minute } else null
    val minute by produceState(read(), date, zone) {
        while (true) {
            value = read()
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    return minute
}
