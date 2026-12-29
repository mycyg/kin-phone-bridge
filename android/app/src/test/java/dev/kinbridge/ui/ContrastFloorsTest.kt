package dev.kinbridge.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ContrastFloorsTest {

    /** The seven stops of the daylight table, and -10, where the floors begin to rise. */
    private val altitudes = doubleArrayOf(-14.0, -10.0, -7.0, -2.0, 2.0, 10.0, 28.0, 62.0)

    private class Case(val name: String, val base: UiPaletteRgb, val config: ColourConfig)

    private val cases: List<Case> =
        Season.entries.map { Case(it.slug, SeasonPalettes.of(it), ColourConfig()) } +
            OklchColorMath.SWATCHES.map { Case(it.id, SeasonPalettes.of(it.season), it.toConfig()) }

    // ---- The sweep -------------------------------------------------------------------------------

    @Test
    fun everyWordIsReadableUnderEverySky() {
        var checked = 0
        for (case in cases) {
            for (alt in altitudes) {
                for (slug in WeatherSlug.entries) {
                    val weather = WeatherCatalog.weatherOf(slug)
                    val ui = ContrastFloors.apply(lived(case, alt, weather), alt.toFloat(), weather)
                    val where = "${case.name}, sun at $alt, ${slug.slug}"
                    for (ground in listOf(UiRole.PLANE, UiRole.RAISED, UiRole.CANVAS)) {
                        requireContrast(ui, UiRole.INK, ground, 7.0, where)
                        requireContrast(ui, UiRole.INK2, ground, 4.5, where)
                        requireContrast(ui, UiRole.INK3, ground, 4.5, where)
                    }
                    requireContrast(ui, UiRole.ON_SOLID, UiRole.LUM, 4.5, where)
                    checked++
                }
            }
        }
        assertEquals(16 * 8 * 35, checked)
    }

    @Test
    fun theQuieterInksMeetTheirFloorsUnderEverySky() {
        for (case in cases) {
            for (alt in altitudes) {
                for (slug in WeatherSlug.entries) {
                    val weather = WeatherCatalog.weatherOf(slug)
                    val before = lived(case, alt, weather)
                    val after = ContrastFloors.apply(before, alt.toFloat(), weather)
                    val floors = ContrastFloors.floors(alt.toFloat(), weather)
                    val where = "${case.name}, sun at $alt, ${slug.slug}"
                    requireFloor(after.ink2, floors.ink2, "ink-2: $where")
                    requireFloor(after.ink3, floors.ink3, "ink-3: $where")
                    requireNoDarker(before.ink2, after.ink2, "ink-2: $where")
                    requireNoDarker(before.ink3, after.ink3, "ink-3: $where")
                }
            }
        }
    }

    // ---- The floors themselves -------------------------------------------------------------------

    @Test
    fun aClearNightHasTheLowestFloorsAndDayTheHighest() {
        val clear = WeatherCatalog.weatherOf("clear")
        assertFloors(0f, 0.74f, 0.56f, ContrastFloors.floors(-14f, clear))
        assertFloors(0f, 0.74f, 0.56f, ContrastFloors.floors(-10f, clear))
        // Halfway between -10 and +4 the smooth step is exactly one half.
        assertFloors(0.5f, 0.81f, 0.69f, ContrastFloors.floors(-3f, clear))
        assertFloors(1f, 0.88f, 0.82f, ContrastFloors.floors(4f, clear))
        assertFloors(1f, 0.88f, 0.82f, ContrastFloors.floors(62f, clear))
    }

    @Test
    fun brightWeatherRaisesTheFloorsAtNight() {
        assertEquals(0.80f, ContrastFloors.floors(-14f, WeatherCatalog.weatherOf("blizzard")).k, 1e-5f)
        assertEquals(0.70f, ContrastFloors.floors(-14f, WeatherCatalog.weatherOf("fog")).k, 1e-5f)
        assertEquals(0.80f, ContrastFloors.floors(-14f, WeatherCatalog.weatherOf("severe_sandstorm")).k, 1e-5f)
        assertEquals(0f, ContrastFloors.floors(-14f, WeatherCatalog.weatherOf("extreme_storm_rain")).k, 1e-5f)
    }

    // ---- Dressing --------------------------------------------------------------------------------

    @Test
    fun anInkFarBelowItsFloorIsStillLifted() {
        val dim = SeasonPalettes.Summer.copy(
            ink = Rgb255(40, 40, 40),
            ink2 = Rgb255(20, 20, 20),
            ink3 = Rgb255(0, 0, 0),
        )
        val weather = WeatherCatalog.weatherOf("blizzard")
        val ui = ContrastFloors.apply(dim, 62f, weather)
        val floors = ContrastFloors.floors(62f, weather)
        requireFloor(ui.ink2, floors.ink2, "ink-2")
        requireFloor(ui.ink3, floors.ink3, "ink-3")
        requireContrast(ui, UiRole.INK, UiRole.RAISED, 7.0, "dim summer")
    }

    @Test
    fun aSolidActionTooCloseToItsInkIsParted() {
        val summer = SeasonPalettes.Summer
        val clear = WeatherCatalog.weatherOf("clear")

        val paleInk = ContrastFloors.apply(summer.copy(onSolid = Rgb255(150, 170, 140)), 28f, clear)
        requireContrast(paleInk, UiRole.ON_SOLID, UiRole.LUM, 4.5, "pale ink on the solid action")
        assertEquals("the light need not give way", summer.lum, paleInk.lum)

        val dullLight = ContrastFloors.apply(summer.copy(lum = Rgb255(60, 70, 60)), 28f, clear)
        requireContrast(dullLight, UiRole.ON_SOLID, UiRole.LUM, 4.5, "a light too dull to write on")
    }

    @Test
    fun whatIsNotTextIsLeftAlone() {
        val winter = SeasonPalettes.Winter
        val ui = ContrastFloors.apply(winter, 28f, WeatherCatalog.weatherOf("snow"))
        for (role in UiRole.entries) {
            if (role != UiRole.INK2 && role != UiRole.INK3) {
                assertSame("${role.key} changed", winter[role], ui[role])
            }
        }
    }

    // ---- The weather table behind the sweep --------------------------------------------------------

    @Test
    fun thereAreThirtyFiveWeathersWithPlainNames() {
        val slugs = WeatherSlug.entries.map { it.slug }
        assertEquals(35, slugs.size)
        assertEquals(35, slugs.toSet().size)
        for (slug in slugs) {
            assertTrue(slug, slug.all { it in 'a'..'z' || it == '_' })
            assertEquals(slug, WeatherSlug.fromSlug(slug)?.slug)
        }
        assertEquals(WeatherVector(), WeatherCatalog.weatherOf("no_such_weather"))
    }

    // ---- Helpers ---------------------------------------------------------------------------------

    /** The colours as the app would have them: the place, then the hour, the weather, the person. */
    private fun lived(case: Case, alt: Double, weather: WeatherVector): UiPaletteRgb {
        val sky = DaylightSky(altDeg = alt, moonUp = alt < 0.0, moonLit = 0.8, moonAltDeg = 30.0)
        val lit = DaylightEngine.applyDaylight(DaylightLook(ui = case.base), sky)
        val full = WeatherCatalog.applyWeather(lit, weather).ui!!
        return OklchColorMath.makePalette(full, case.config)
    }

    private fun requireContrast(ui: UiPaletteRgb, ink: UiRole, ground: UiRole, least: Double, where: String) {
        val ratio = OklchColorMath.contrastRatio(ui[ink], ui[ground])
        if (ratio < least) {
            fail("${ink.key} on ${ground.key} is $ratio, less than $least ($where)")
        }
    }

    private fun requireFloor(ink: Rgb255, floor: Float, where: String) {
        val y = OklchColorMath.relativeLuminance(ink)
        if (y < floor.toDouble()) fail("luminance $y is below $floor ($where)")
    }

    private fun requireNoDarker(before: Rgb255, after: Rgb255, where: String) {
        if (after.r < before.r || after.g < before.g || after.b < before.b) {
            fail("${before.toHex()} was darkened to ${after.toHex()} ($where)")
        }
    }

    private fun assertFloors(k: Float, ink2: Float, ink3: Float, floors: ContrastFloors.InkFloors) {
        assertEquals(k, floors.k, 1e-5f)
        assertEquals(ink2, floors.ink2, 1e-5f)
        assertEquals(ink3, floors.ink3, 1e-5f)
    }
}
