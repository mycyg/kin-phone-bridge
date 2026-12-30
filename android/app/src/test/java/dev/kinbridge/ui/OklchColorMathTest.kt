package dev.kinbridge.ui.theme

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class OklchColorMathTest {

    // ---- Rgb255 ----------------------------------------------------------------------------------

    @Test
    fun hexAndArgbAgree() {
        val c = Rgb255.fromHex("#C1ECA6")
        assertEquals(Rgb255(193, 236, 166), c)
        assertEquals("#c1eca6", c.toHex())
        assertEquals(c, Rgb255.fromHex("c1eca6"))
        assertEquals(0xFFC1ECA6.toInt(), c.toArgbInt())
        assertEquals("#07100b", Rgb255(7, 16, 11).toHex())
    }

    @Test(expected = IllegalArgumentException::class)
    fun hexWithTooFewDigitsIsRefused() {
        Rgb255.fromHex("#fff")
    }

    @Test(expected = IllegalArgumentException::class)
    fun hexWithASignIsRefused() {
        Rgb255.fromHex("+12345")
    }

    // ---- Transfer, luminance, contrast -----------------------------------------------------------

    @Test
    fun transferCurvesAreInverse() {
        for (i in 0..255) {
            val v = i / 255.0
            assertEquals(v, OklchColorMath.linearToSrgb(OklchColorMath.srgbToLinear(v)), 1e-6)
        }
    }

    @Test
    fun contrastRunsFromOneToTwentyOne() {
        val black = Rgb255(0, 0, 0)
        assertEquals(1.0, OklchColorMath.relativeLuminance(Rgb255.White), 1e-9)
        assertEquals(0.0, OklchColorMath.relativeLuminance(black), 1e-9)
        assertEquals(21.0, OklchColorMath.contrastRatio(black, Rgb255.White), 1e-9)
        assertEquals(21.0, OklchColorMath.contrastRatio(Rgb255.White, black), 1e-9)
        assertEquals(1.0, OklchColorMath.contrastRatio(black, black), 1e-9)
    }

    // ---- sRGB and OKLCH --------------------------------------------------------------------------

    @Test
    fun primariesHaveTheirPublishedCoordinates() {
        assertOklch(Rgb255(255, 0, 0), 0.62796, 0.25768, 29.23)
        assertOklch(Rgb255(0, 255, 0), 0.86644, 0.29483, 142.50)
        assertOklch(Rgb255(0, 0, 255), 0.45201, 0.31321, 264.05)
    }

    @Test
    fun greysHaveNoChroma() {
        for (i in 0..255 step 15) {
            val o = OklchColorMath.rgbToOklch(Rgb255(i, i, i))
            assertTrue("chroma ${o.c} at grey $i", o.c < 1e-4)
        }
        assertEquals(1.0, OklchColorMath.rgbToOklch(Rgb255.White).l, 1e-6)
    }

    @Test
    fun everyColourSurvivesTheRoundTrip() {
        for (r in 0..255 step 17) {
            for (g in 0..255 step 17) {
                for (b in 0..255 step 17) {
                    val from = Rgb255(r, g, b)
                    val back = OklchColorMath.oklchToRgb(OklchColorMath.rgbToOklch(from))
                    val off = maxOf(abs(from.r - back.r), abs(from.g - back.g), abs(from.b - back.b))
                    assertTrue("${from.toHex()} came back as ${back.toHex()}", off <= 1)
                }
            }
        }
    }

    @Test
    fun tooMuchChromaIsGivenUpButLightnessIsKept() {
        for (step in 7..18) {
            val lightness = step * 0.05
            for (hue in 0..360 step 5) {
                val shown = OklchColorMath.rgbToOklch(OklchColorMath.oklchToRgb(lightness, 0.40, hue.toDouble()))
                assertEquals("lightness at hue $hue", lightness, shown.l, 0.006)
                assertTrue("chroma ${shown.c} at hue $hue", shown.c < 0.40)
            }
        }
    }

    @Test
    fun chromaThatFitsIsLeftAlone() {
        for (hue in 0 until 360 step 5) {
            val shown = OklchColorMath.rgbToOklch(OklchColorMath.oklchToRgb(0.70, 0.05, hue.toDouble()))
            assertEquals("chroma at hue $hue", 0.05, shown.c, 0.004)
            assertTrue("hue $hue came back as ${shown.h}", hueDistance(hue.toDouble(), shown.h) < 4.0)
        }
    }

    // ---- Seats and shades ------------------------------------------------------------------------

    @Test
    fun bestLightnessStaysInTheLight() {
        for (hue in 0..360) {
            val l = OklchColorMath.bestLightness(hue.toDouble())
            assertTrue("$l at hue $hue", l in 0.7399..0.9001)
            assertEquals(l, OklchColorMath.bestLightness(hue.toDouble()), 0.0)
        }
        assertEquals(OklchColorMath.bestLightness(0.0), OklchColorMath.bestLightness(360.0), 0.0)
    }

    @Test
    fun yellowIsBrightAndRoseIsDeep() {
        assertTrue(OklchColorMath.bestLightness(105.0) > 0.84)
        assertTrue(OklchColorMath.bestLightness(20.0) < 0.78)
    }

    @Test
    fun shadeLeansTowardsTheSkyTheShortWayRound() {
        // 12 to 278 is 94 degrees backwards, across zero.
        assertEquals(317.48, OklchColorMath.shadeOf(12.0, false, 300.0), 1e-6)
        // 100 to 278 is 178 degrees forwards.
        assertEquals(203.24, OklchColorMath.shadeOf(100.0, false, 300.0), 1e-6)
        assertEquals(278.0, OklchColorMath.shadeOf(278.0, false, 300.0), 1e-6)
        assertEquals(300.0, OklchColorMath.shadeOf(12.0, true, 300.0), 0.0)
    }

    // ---- Palettes --------------------------------------------------------------------------------

    @Test
    fun fullStrengthLeavesThePlaceAsItIs() {
        for (season in Season.entries) {
            val base = SeasonPalettes.of(season)
            assertSame(base, OklchColorMath.makePalette(base, ColourConfig()))
        }
    }

    @Test
    fun lowStrengthTakesColourAwayButNotLightness() {
        val base = SeasonPalettes.Summer
        val pale = OklchColorMath.makePalette(base, ColourConfig(strength = 30.0))
        for (role in UiRole.entries) {
            val before = OklchColorMath.rgbToOklch(base[role])
            val after = OklchColorMath.rgbToOklch(pale[role])
            assertEquals("lightness of ${role.key}", before.l, after.l, 0.01)
        }
        val before = OklchColorMath.rgbToOklch(base.lum).c
        val after = OklchColorMath.rgbToOklch(pale.lum).c
        assertEquals(before * 0.30, after, 0.006)
    }

    @Test
    fun aPersonsColourNeverMovesTheGrounds() {
        for (swatch in OklchColorMath.SWATCHES) {
            val base = SeasonPalettes.of(swatch.season)
            val ui = OklchColorMath.makePalette(base, swatch.toConfig())
            for (role in UiRole.entries.filter { it.isGround || it.isWord }) {
                val before = OklchColorMath.rgbToOklch(base[role]).l
                val after = OklchColorMath.rgbToOklch(ui[role]).l
                assertEquals("${swatch.id}: lightness of ${role.key}", before, after, 0.01)
            }
        }
    }

    @Test
    fun theConfigurationChoosesTheStageItStartsFrom() {
        val parts = PaletteParts(
            full = SeasonPalettes.Summer,
            place = SeasonPalettes.Spring,
            hour = SeasonPalettes.Autumn,
            still = SeasonPalettes.Winter,
        )
        val auto = ColourConfig()
        assertSame(parts.full, OklchColorMath.pickBase(parts, auto))
        assertSame(parts.hour, OklchColorMath.pickBase(parts, auto.copy(weather = false)))
        assertSame(parts.still, OklchColorMath.pickBase(parts, auto.copy(hour = false)))
        assertSame(parts.place, OklchColorMath.pickBase(parts, auto.copy(hour = false, weather = false)))

        val own = auto.copy(way = ColourWay.OWN)
        assertSame(parts.full, OklchColorMath.pickBase(parts, own))
        assertSame(parts.still, OklchColorMath.pickBase(parts, own.copy(light = false)))
        assertSame(parts.place, OklchColorMath.pickBase(parts.copy(still = null), own.copy(light = false)))

        val onlyFull = PaletteParts(full = SeasonPalettes.Summer)
        assertSame(onlyFull.full, OklchColorMath.pickBase(onlyFull, auto.copy(hour = false, weather = false)))
    }

    @Test
    fun resolvingRemembersOnlyTheSameQuestion() {
        val parts = PaletteParts(full = SeasonPalettes.Winter)
        val own = OklchColorMath.SWATCHES.first().toConfig()
        val first = OklchColorMath.resolvePalette(parts, own)
        assertEquals(OklchColorMath.makePalette(SeasonPalettes.Winter, own), first)
        assertSame(first, OklchColorMath.resolvePalette(parts, own))
        val summer = OklchColorMath.resolvePalette(PaletteParts(full = SeasonPalettes.Summer), own)
        assertNotEquals(first, summer)
        assertEquals(OklchColorMath.makePalette(SeasonPalettes.Summer, own), summer)
        assertEquals(first, OklchColorMath.resolvePalette(parts, own))
        assertNotEquals(first, OklchColorMath.resolvePalette(parts, own.copy(vivid = own.vivid / 2.0)))
    }

    // ---- From colours to settings, and the swatches ----------------------------------------------

    @Test
    fun twoColoursBecomeSettings() {
        // Worked out by hand from the matrices: L 0.834, C 0.069, H 252.7.
        val ice = OklchColorMath.fromColors(Rgb255.fromHex("#a9ccf5"), Rgb255.fromHex("#4d6fa9"))
        assertEquals(252.7, ice.hue, 2.0)
        assertEquals(31.0, ice.vivid, 2.0)
        assertEquals(SecondColour.OWN, ice.second)
        assertEquals(OklchColorMath.rgbToOklch(Rgb255.fromHex("#4d6fa9")).h, ice.hue2, 0.5)
    }

    @Test
    fun oneColourLeavesTheShadeToTheSky() {
        val current = ColourConfig(hue2 = 123.0, strength = 80.0)
        val config = OklchColorMath.fromColors(Rgb255.fromHex("#ffc94a"), current = current)
        assertEquals(SecondColour.SKY, config.second)
        assertEquals(123.0, config.hue2, 0.0)
        assertEquals(80.0, config.strength, 0.0)
        assertEquals(ColourWay.AUTO, config.way)
    }

    @Test
    fun aGreyHasNoVividness() {
        assertEquals(0.0, OklchColorMath.fromColors(Rgb255(128, 128, 128)).vivid, 0.0)
    }

    @Test
    fun thereAreTwelveSwatchesThreeToAPlace() {
        val swatches = OklchColorMath.SWATCHES
        val ids = listOf(
            "dawn", "grass", "dandelion", "leaf", "stream", "hydrangea",
            "ginkgo", "persimmon", "violet", "ice", "frost", "lamp",
        )
        assertEquals(ids, swatches.map { it.id })
        for (season in Season.entries) assertEquals(3, swatches.count { it.season == season })
    }

    @Test
    fun everySwatchCarriesTheSettingsOfItsOwnColours() {
        val expected = mapOf(
            "frost" to Triple(251.0, 0.0, 254.0),
            "dawn" to Triple(10.0, 43.0, 292.0),
            "ginkgo" to Triple(85.0, 82.0, 354.0),
        )
        for ((id, golden) in expected) {
            val swatch = OklchColorMath.SWATCHES.single { it.id == id }
            assertEquals(id, golden, Triple(swatch.hue, swatch.vivid, swatch.hue2))
        }
        for (swatch in OklchColorMath.SWATCHES) {
            val a = OklchColorMath.rgbToOklch(swatch.a)
            val b = OklchColorMath.rgbToOklch(swatch.b)
            assertTrue(swatch.id, hueDistance(a.h, swatch.hue) <= 0.5 + 1e-9)
            assertTrue(swatch.id, hueDistance(b.h, swatch.hue2) <= 0.5 + 1e-9)
            assertTrue(swatch.id, swatch.vivid in 0.0..100.0)

            val config = swatch.toConfig()
            assertEquals(ColourWay.OWN, config.way)
            assertEquals(SecondColour.OWN, config.second)
            val fromPair = OklchColorMath.fromColors(swatch.a, swatch.b)
            assertEquals(fromPair.copy(way = ColourWay.OWN), config)

            // The light of the interface really has the hue that was picked. The greyest swatch has a
            // chroma of only 0.02, where rounding to 8 bits can turn the hue by several degrees.
            val lum = OklchColorMath.rgbToOklch(
                OklchColorMath.makePalette(SeasonPalettes.of(swatch.season), config).lum,
            )
            assertTrue("${swatch.id}: ${lum.h}", hueDistance(swatch.hue, lum.h) < 8.0)
        }
    }

    // ---- Helpers ---------------------------------------------------------------------------------

    private fun assertOklch(c: Rgb255, l: Double, chroma: Double, hue: Double) {
        val o = OklchColorMath.rgbToOklch(c)
        assertEquals("L of ${c.toHex()}", l, o.l, 1e-3)
        assertEquals("C of ${c.toHex()}", chroma, o.c, 1e-3)
        assertEquals("H of ${c.toHex()}", hue, o.h, 0.1)
    }

    private fun hueDistance(a: Double, b: Double): Double {
        val d = abs(a - b) % 360.0
        return minOf(d, 360.0 - d)
    }
}
