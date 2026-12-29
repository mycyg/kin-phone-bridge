package dev.kinbridge.ui.theme

import dev.kinbridge.ui.theme.OklchColorMath.contrastRatio
import dev.kinbridge.ui.theme.OklchColorMath.relativeLuminance

/**
 * Keeps the words readable whatever the light does. Behind clear glass a bright noon, a white
 * snowfield, a fog bank and a dust storm all lift the ground under the text, so the quieter inks
 * have to be lighter then than they are at night.
 *
 * The grounds must be dark, as every seasonal set and every [OklchColorMath.makePalette] result is:
 * ink is only ever lifted towards white, so a light ground would leave it nowhere to go.
 *
 * Pure Kotlin: no Android, no Compose.
 */
object ContrastFloors {
    /** WCAG AA for body text. */
    const val MIN_TEXT_CONTRAST: Double = 4.5

    /** WCAG AAA for body text; the first ink always meets it. */
    const val MIN_INK_CONTRAST: Double = 7.0

    private const val LIFT: Double = 0.06
    private const val MAX_STEPS: Int = 40

    /**
     * The least relative luminance the quieter inks may have.
     *
     * @property k how bright it is behind the glass, 0..1.
     */
    data class InkFloors(val k: Float, val ink2: Float, val ink3: Float)

    fun floors(solarAltDeg: Float, weather: WeatherVector): InkFloors {
        val k = maxOf(
            maxOf(smoothstep(-10f, 4f, solarAltDeg), 0.80f * weather.snow),
            maxOf(0.70f * weather.fog, 0.80f * weather.dust),
        )
        return InkFloors(k = k, ink2 = 0.74f + 0.14f * k, ink3 = 0.56f + 0.26f * k)
    }

    /** [ui] with every ink lifted to its floor and to its contrast on plane, raised and canvas. */
    fun dress(ui: UiPaletteRgb, floors: InkFloors): UiPaletteRgb {
        val grounds = listOf(ui.plane, ui.raised, ui.canvas)
        val lum = ui.lum
        val onSolid = moved(ui.onSolid, ui.void) { contrastRatio(it, lum) >= MIN_TEXT_CONTRAST }
        return ui.copy(
            ink = lifted(ui.ink, 0.0, grounds, MIN_INK_CONTRAST),
            ink2 = lifted(ui.ink2, floors.ink2.toDouble(), grounds, MIN_TEXT_CONTRAST),
            ink3 = lifted(ui.ink3, floors.ink3.toDouble(), grounds, MIN_TEXT_CONTRAST),
            onSolid = onSolid,
            // Only when the deepest shade was still not dark enough does the light itself give way.
            lum = moved(lum, Rgb255.White) { contrastRatio(onSolid, it) >= MIN_TEXT_CONTRAST },
        )
    }

    fun apply(ui: UiPaletteRgb, solarAltDeg: Float, weather: WeatherVector): UiPaletteRgb =
        dress(ui, floors(solarAltDeg, weather))

    private fun lifted(ink: Rgb255, floor: Double, grounds: List<Rgb255>, contrast: Double): Rgb255 =
        moved(ink, Rgb255.White) { c ->
            relativeLuminance(c) >= floor && grounds.all { contrastRatio(c, it) >= contrast }
        }

    /**
     * Steps [from] towards [to] until it is [enough], judging the rounded colour that will really be
     * shown. If forty steps do not get there, the answer is [to] itself.
     */
    private inline fun moved(from: Rgb255, to: Rgb255, enough: (Rgb255) -> Boolean): Rgb255 {
        var r = from.r.toDouble()
        var g = from.g.toDouble()
        var b = from.b.toDouble()
        var shown = from
        for (step in 0 until MAX_STEPS) {
            if (enough(shown)) return shown
            r += (to.r - r) * LIFT
            g += (to.g - g) * LIFT
            b += (to.b - b) * LIFT
            shown = Rgb255.ofRounded(r, g, b)
        }
        return if (enough(shown)) shown else to
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
