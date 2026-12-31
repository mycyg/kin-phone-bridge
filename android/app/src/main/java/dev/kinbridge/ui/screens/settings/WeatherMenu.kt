package dev.kinbridge.ui.screens.settings

import androidx.compose.ui.graphics.vector.ImageVector
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.theme.WeatherSlug
import dev.kinbridge.ui.theme.WeatherSlug.*
import dev.kinbridge.ui.theme.slugToWeather35

/** The kinds of weather in the order one looks for them, each with its steps from little to much. */
internal enum class WeatherKind(val label: String, val sign: ImageVector, val steps: List<WeatherSlug>) {
    RAIN("雨", GlassIcons.Rain, listOf(
        WeatherSlug.RAIN, LIGHT_RAIN, LIGHT_TO_MODERATE_RAIN, MODERATE_RAIN, MODERATE_TO_HEAVY_RAIN, HEAVY_RAIN, HEAVY_TO_STORM_RAIN, STORM_RAIN, STORM_TO_SEVERE_RAIN,
        SEVERE_STORM_RAIN, SEVERE_TO_EXTREME_RAIN, EXTREME_STORM_RAIN,
    )),
    THUNDER("阵雨和雷", GlassIcons.Rain, listOf(SHOWERS, THUNDERSTORM, THUNDERSTORM_HAIL)),
    SNOW("雪", GlassIcons.Snow, listOf(
        WeatherSlug.SNOW, SNOW_SHOWERS, LIGHT_SNOW, LIGHT_TO_MODERATE_SNOW, MODERATE_SNOW, MODERATE_TO_HEAVY_SNOW, HEAVY_SNOW, HEAVY_TO_BLIZZARD, BLIZZARD,
    )),
    ICE("冰和冻雨", GlassIcons.Snow, listOf(SLEET, FREEZING_RAIN)),
    MIST("雾和霾", GlassIcons.Mist, listOf(FOG, HAZE)),
    DUST("扬尘和沙", GlassIcons.Mist, listOf(FLOATING_DUST, BLOWING_SAND, SANDSTORM, SEVERE_SANDSTORM)),
}

/** The ones without steps. */
internal val PlainWeather = listOf(CLEAR, PARTLY_CLOUDY, OVERCAST)

internal val WeatherSlug?.sign: ImageVector
    get() = when (this) {
        null, CLEAR -> GlassIcons.Sun
        PARTLY_CLOUDY, OVERCAST -> GlassIcons.Cloud
        else -> WeatherKind.entries.firstOrNull { this in it.steps }?.sign ?: GlassIcons.Cloud
    }

/** The menu of all weathers. It stays open: what one touches is tried at once in the place behind it. */
internal fun weatherLines(held: WeatherSlug?, outside: WeatherSlug?, hold: (WeatherSlug?) -> Unit): List<MenuItem> {
    fun one(weather: WeatherSlug) =
        MenuItem(slugToWeather35(weather), weather.sign, isChosen = weather == held, keepsOpen = true) { hold(weather) }
    val real = MenuItem("跟随实时天气", outside.sign, detail = outside?.let(::slugToWeather35), isChosen = held == null, keepsOpen = true) { hold(null) }
    val plain = PlainWeather.mapIndexed { at, weather -> one(weather).copy(opensGroup = at == 0) }
    val kinds = WeatherKind.entries.mapIndexed { at, kind ->
        MenuItem(kind.label, kind.sign, detail = held?.takeIf { it in kind.steps }?.let(::slugToWeather35), opensGroup = at == 0, within = kind.steps.map(::one))
    }
    return listOf(real) + plain + kinds
}
