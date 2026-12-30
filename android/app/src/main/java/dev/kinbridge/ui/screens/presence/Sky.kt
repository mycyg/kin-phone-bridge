package dev.kinbridge.ui.screens.presence

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import dev.kinbridge.ui.SettingsState
import dev.kinbridge.ui.SkyWarning
import dev.kinbridge.ui.WarningColour
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.theme.LivingGlassColors
import dev.kinbridge.ui.theme.slugToWeather35

/** Something in the settings that stands still because somebody wanted it so. */
internal enum class HeldThing { HOUR, WEATHER }

@Immutable
internal data class Held(val hour: Float?, val weather: String?) {
    /** 停在 18:30 的大雪天, or null when everything follows the real sky. */
    val line: String? get() = Words.sayHeld(hour = hour, weather = weather)

    /** Each of them alone. */
    val lines: List<Pair<HeldThing, String>> get() = listOfNotNull(
        Words.sayHeld(hour = hour)?.let { HeldThing.HOUR to it },
        Words.sayHeld(weather = weather)?.let { HeldThing.WEATHER to it },
    )
}

internal fun SettingsState.held() = Held(manualHour, if (followWeather) null else slugToWeather35(manualWeatherSlug))

internal fun SettingsState.without(things: Set<HeldThing>): SettingsState = copy(
    manualHour = if (HeldThing.HOUR in things) null else manualHour,
    followWeather = followWeather || HeldThing.WEATHER in things,
)

/** A colour for the level of a warning, quiet enough to stand beside its words. */
internal fun SkyWarning.light(colors: LivingGlassColors): Color = when (colour) {
    WarningColour.RED -> colors.danger
    WarningColour.ORANGE, WarningColour.YELLOW -> colors.warn
    WarningColour.BLUE, null -> colors.info
}
