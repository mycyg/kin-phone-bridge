package dev.kinbridge.widget

import androidx.compose.ui.graphics.Color
import dev.kinbridge.ui.theme.ContrastFloors
import dev.kinbridge.ui.theme.DaylightLook
import dev.kinbridge.ui.theme.DaylightSky
import dev.kinbridge.ui.theme.Rgb255
import dev.kinbridge.ui.theme.ScreenPos
import dev.kinbridge.ui.theme.SeasonPalettes
import dev.kinbridge.ui.theme.UiPaletteRgb
import dev.kinbridge.ui.theme.WeatherCatalog
import dev.kinbridge.ui.theme.sceneFromSlug

/** The light and the colours of the place at this hour, for everything a window is painted with. */
internal class WidgetLook(snapshot: WidgetSnapshot) {
    val scene = sceneFromSlug(snapshot.sceneSlug)
    private val sky = DaylightSky(snapshot.solarAltitude, ScreenPos(snapshot.solarX.toDouble(), snapshot.solarY.toDouble()))
    private val weather = WeatherCatalog.weatherOf(snapshot.weatherSlug)
    val light: DaylightLook = scene.lookAt(sky, snapshot.hourBucket.toDouble(), weather)
    val palette: UiPaletteRgb = ContrastFloors.apply(light.ui ?: SeasonPalettes.of(scene.season), snapshot.solarAltitude.toFloat(), weather)
    val ink = palette.ink.asColor()
    val ink2 = palette.ink2.asColor()
    val lum = palette.lum.asColor()
    val warm = Color(0xFFF3B27A)

    /** Whatever is painted for one of these need not be painted again for another that has the same. */
    val key = "${snapshot.sceneSlug}-${snapshot.hourBucket}-${snapshot.weatherSlug.slug}"
}

private fun Rgb255.asColor() = Color(toArgbInt())
