package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import dev.kinbridge.ui.KinUiState
import dev.kinbridge.ui.art.DaySky
import dev.kinbridge.ui.art.SkyColumns
import dev.kinbridge.ui.art.daySkyOf
import dev.kinbridge.ui.art.mix
import dev.kinbridge.ui.glass.LocalPlaceNow
import dev.kinbridge.ui.scene.OfflineAstronomy
import dev.kinbridge.ui.scene.SceneId
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.absoluteValue

/** The sky of one certain night: its colours, and the moon as it stood, 0 new and .5 full. */
@Immutable
internal data class Night(val top: Color, val low: Color, val moon: Float) {
    /** Under a new moon there would be nothing to see; a picture needs one. */
    val shownMoon get() = if (minOf(moon, 1f - moon) > 0.04f) moon else 0.5f
}

/** Reckons out nights for the place one lives in, each day once. Not for the thread that draws. */
@Stable
internal class Nights(private val scene: SceneId, private val latitude: Double, private val longitude: Double, private val zone: ZoneId) {
    private class Known(val sky: DaySky, val moon: Float)

    private val known = ConcurrentHashMap<LocalDate, Known>()

    fun at(ms: Long): Night {
        val local = Instant.ofEpochMilli(ms).atZone(zone)
        val day = known.getOrPut(local.toLocalDate()) {
            val noon = local.toLocalDate().atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            val astronomy = OfflineAstronomy.computeAstronomy(latitude, longitude, zone, noon)
            Known(daySkyOf(scene, astronomy, zone, null), astronomy.moonPhase.phase.toFloat())
        }
        // In June the sky pales early, and a nap in the afternoon has no stars at all: a dream is dark.
        val column = if (local.hour < 12) minOf(local.hour * 2, 4) else maxOf(local.hour * 2, SkyColumns - 7)
        return Night(dim(Color(day.sky.top[column]), 0.17f), dim(Color(day.sky.low[column]), 0.27f), day.moon)
    }
}

/** A full moon makes snow and mist pale; white words must still stand on it. */
private fun dim(colour: Color, most: Float): Color {
    val light = 0.2126f * colour.red + 0.7152f * colour.green + 0.0722f * colour.blue
    return if (light > most) mix(Color.Black, colour, most / light) else colour
}

internal val LocalNights = staticCompositionLocalOf<Nights?> { null }

@Composable
internal fun rememberNights(state: KinUiState): Nights {
    val scene = LocalPlaceNow.current.scene
    val sky = state.now.sky
    val zone = remember { ZoneId.systemDefault() }
    return remember(scene, sky?.lat, sky?.lon, zone) {
        Nights(scene, sky?.lat ?: 35.0, longitudeFor(sky?.lon, zone.rules.getOffset(Instant.now()).totalSeconds), zone)
    }
}

/**
 * Where the clock of the phone and the sun agree. A place on the other side of the world, or none at
 * all, would put a dream of four in the morning into broad daylight; then the middle of the time zone
 * will do.
 */
internal fun longitudeFor(place: Double?, offsetSeconds: Int): Double {
    val meridian = (offsetSeconds / 240.0 + 180).mod(360.0) - 180
    val away = place?.let { ((it - meridian + 180).mod(360.0) - 180).absoluteValue }
    return if (away != null && away <= 40) place else meridian
}

/** The night of [ms]; a plain one until it has been reckoned out. */
@Composable
internal fun rememberNight(ms: Long?): Night {
    val nights = LocalNights.current
    val colors = LivingGlassTheme.colors
    var night by remember(nights, ms) { mutableStateOf<Night?>(null) }
    LaunchedEffect(nights, ms) { if (nights != null && ms != null) night = withContext(Dispatchers.Default) { nights.at(ms) } }
    return night ?: remember(colors) { anyNight(colors) }
}

private fun anyNight(colors: LivingGlassColors) = Night(dim(mix(colors.depth, colors.void, 0.45f), 0.17f), dim(mix(colors.depth, colors.void, 0.2f), 0.27f), 0.32f)
