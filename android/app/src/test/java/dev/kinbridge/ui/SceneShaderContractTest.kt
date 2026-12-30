package dev.kinbridge.ui.scene

import dev.kinbridge.ui.scene.shaders.GlassCompositeAgsl
import dev.kinbridge.ui.scene.shaders.LivingSceneGlShaders as Gl
import dev.kinbridge.ui.scene.shaders.ScenePlateAgsl
import dev.kinbridge.ui.theme.DaylightSky
import dev.kinbridge.ui.theme.Season
import dev.kinbridge.ui.theme.WeatherCatalog
import dev.kinbridge.ui.theme.WeatherSlug
import org.junit.Assert.*
import org.junit.Test

class SceneShaderContractTest {
    @Test fun mobileManifest() {
        assertEquals(listOf("spring-1", "spring-2", "summer-1", "summer-2", "autumn-1", "winter-1"),
            SceneId.entries.map { it.slug })
        assertEquals(listOf(.18f, .24f, -.14f, -.08f, 0f, .094f), SceneId.entries.map { it.aimX })
        assertEquals(listOf(42f, 40f, 52f, 52f, 52f, 50f), SceneId.entries.map { it.fov })
        assertEquals(listOf(-4.4f, .6f, 4f, 5f, 4f, -1.2f), SceneId.entries.map { it.pitch })
        assertEquals("ABCSDML".map { "$it.webp" }, PlateLayer.entries.map { it.fileName })
        assertEquals("ABCSDML".map { "uP$it" }, PlateLayer.entries.map { it.uniform })
        assertEquals(listOf(PlateLayer.DATA, PlateLayer.MIRROR), PlateLayer.entries.filter { it.isData })
        assertEquals(listOf(PlateLayer.MIRROR, PlateLayer.LAMP), PlateLayer.entries.filterNot { it.required })
        assertEquals(0f, PlateMath.aim(.18f, 1.6f), 0f)
        assertEquals(.18f, PlateMath.aim(.18f, .55f), 0f)
    }

    @Test fun topDownBandCentresAndCoverage() {
        for (scene in SceneId.entries) {
            source(Gl.plate(scene), "p=vec2(q.x,clamp(1.-q.y,halfRow,1.-halfRow)/3.)",
                "rp=textureLod(uPD,p,0.).r", "swayMask=textureLod(uPD,p+vec2(0.,1./3.),0.).r",
                "al=textureLod(uPD,p+vec2(0.,2./3.),0.).r")
        }
        source(ScenePlateAgsl.SOURCE, "at=plateCoord(fragCoord)", "band=float2(0.0,uPlate.y)",
            "rp=float(uPD.eval(at).r)", "sway=float(uPD.eval(at+band).r)", "al=float(uPD.eval(at+2.0*band).r)")
        for ((band, offset) in listOf(0f, 1f / 3f, 2f / 3f).withIndex()) {
            assertEquals(.5f / 3f + offset, PlateMath.bandV(.5f, band), 1e-6f)
        }
        for (row in listOf(0, 449, 899)) for (band in 0..2) {
            val y = PlateMath.bandV((row + .5f) / 900f, band)
            assertEquals(row + 900 * band + .5f, y * 2700, .001f)
        }
        assertEquals(16f, PlateMath.distance(.125f, .25f), .0001f)
        assertEquals(16f, PlateMath.distance(.01f, 0f), .0001f)
        assertEquals(256f, PlateMath.distance(.5f, .1f), .001f)
        assertEquals(1f / .06f, PlateMath.inverseAlpha(0f), .0001f)
        assertEquals(4f, PlateMath.inverseAlpha(.25f), 0f)
    }

    @Test fun rightOverheadLeftCrossfade() {
        val weights = FloatArray(3)
        for (i in 0..100) {
            PlateMath.weights(i / 100f, weights)
            assertEquals(1f, weights.sum(), .00001f)
            assertTrue(weights.all { it in 0f..1f })
        }
        PlateMath.weights(.6f, weights)
        assertArrayEquals(floatArrayOf(.5f, .5f, 0f), weights, .00001f)
        PlateMath.weights(.4f, weights)
        assertArrayEquals(floatArrayOf(0f, .5f, .5f), weights, .00001f)
        PlateMath.weights(1f, weights)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f), weights, 0f)
    }

    // Lexical contract checks complement driver compilation. Ignore comments and spacing.
    private fun source(code: String, vararg features: String) {
        val clean = code.replace(Regex("/\\*[\\s\\S]*?\\*/|//[^\\n]*"), "").replace(Regex("\\s+"), "")
        val expected = ArrayDeque<Char>()
        for (c in clean) when (c) {
            '(' -> expected.addLast(')')
            '{' -> expected.addLast('}')
            '[' -> expected.addLast(']')
            ')', '}', ']' -> assertEquals(c, expected.removeLast())
        }
        assertTrue(expected.isEmpty())
        for (feature in features) assertTrue("Missing $feature", feature in clean)
    }

    @Test fun sceneSelectionAndSpecialization() {
        val plates = SceneId.entries.associateWith(Gl::plate)
        assertEquals(plates.size, plates.values.distinct().size)
        assertEquals(listOf(SceneId.SUMMER_1), plates.filterValues { "#define STREAM" in it }.keys.toList())
        assertEquals(listOf(SceneId.WINTER_1), plates.filterValues { "#define ICE" in it }.keys.toList())
        assertEquals(listOf(Gl.SEED_VS, Gl.MOTE_VS, Gl.FALL_VS, Gl.DUST_VS),
            listOf(Season.SPRING, Season.SUMMER, Season.AUTUMN, Season.WINTER).map(Gl::vertex))
        assertEquals(listOf(Gl.SEED_FS, Gl.MOTE_FS, Gl.FALL_FS, Gl.DUST_FS),
            listOf(Season.SPRING, Season.SUMMER, Season.AUTUMN, Season.WINTER).map(Gl::fragment))
        val specialized = Gl.comp(listOf("uRain 0."))
        assertNotEquals(Gl.comp(), specialized)
        assertTrue("#define uRain 0." in specialized.lines())
    }

    @Test fun glslInterfacesAndOptics() {
        val programs = mutableListOf(Gl.FULL, Gl.DOWN, Gl.UP, Gl.RAYS, Gl.comp(), Gl.comp(listOf("uN 0", "uBeadOn 0.", "uRain 0.")))
        for (scene in SceneId.entries) {
            val plate = Gl.plate(scene)
            programs.add(plate)
            source(plate, "uPW", "uPD", "imageUV", "1.-q.y", "rp/max(al,.02)", "exp2(D.r*8.)",
                "1./max(al,.06)", "skyIn(", "moonDisc(", "starField(", "uMist", "uFogK")
            for (layer in PlateLayer.entries) if (layer.required || scene == SceneId.WINTER_1) {
                assertTrue(layer.uniform in plate)
            }
        }
        source(Gl.plate(SceneId.SUMMER_1), "#defineSTREAM", "ripple(", "onWater(")
        source(Gl.plate(SceneId.WINTER_1), "#defineICE", "uLit", "door", "uHalo", "uMoonPh")
        for (season in Season.entries) {
            programs.add(Gl.vertex(season))
            programs.add(Gl.fragment(season))
            source(Gl.vertex(season), "layout(location=2)", "gl_Position", "uVP")
        }
        source(Gl.SEED_FS, "uTex", "vCell")
        source(Gl.MOTE_VS, "shaft")
        source(Gl.FALL_FS, "sampler2DArray", "leafLight(")
        source(Gl.DUST_FS, "star")
        for (shader in programs) {
            assertTrue(shader.startsWith("#version 300 es\n"))
            source(shader, "voidmain()")
        }
        source(Gl.RAYS, "uRayC", "t.a", "uRay.w")
        source(Gl.comp(), "if(uRain<.30||-g.y<.6)returncol;", "col=mix(col,splash(col,d,g,px.x/uPx,float(i)),K.w)",
            "keep(K.w*ease(1.2*uPx,mix(6.,4.,pill)*uPx,-d),.132)")
        source(Gl.comp(), "uRain", "uDrops", "uSnow", "uHail", "uMist", "uDust", "uHaze", "uBolt",
            "uCap", "uGlaze", "uFly", "splash(", "hailOn(", "iceUnder(", "flakes(", "agx(", "uRaysT",
            "uBloom", "uL5", "uPrev", "uFade", "uLose", "uRect[9]", "bead(", "refract(", "reflect(",
            "uBeadOpen", "uLeaf", "uPane", "24.*uPx", "36.*uScale", ".132")
    }

    @Test fun agslSourceContract() {
        for (shader in listOf(ScenePlateAgsl.SOURCE, GlassCompositeAgsl.SOURCE)) {
            source(shader, "half4main(float2fragCoord)")
            assertFalse(Regex("#version|\\bvec[234]\\b|gl_FragCoord").containsMatchIn(shader))
        }
        for (layer in PlateLayer.entries) source(ScenePlateAgsl.SOURCE, "uniformshader${layer.uniform};")
        source(ScenePlateAgsl.SOURCE, "uPW", "uPD.eval(at+band)", "uPD.eval(at+2.0*band)",
            "rp/max(al,0.02)", "uHail", "uDust", "uFly", "uRays")
        val pane = GlassCompositeAgsl.SOURCE.substringAfter("float3 paneLight(", "").substringBefore("\n}")
        source("float3 paneLight($pane\n}", "returncapLight(c);")
        source(GlassCompositeAgsl.SOURCE, "c=mix(c,paneLight(", "returnc*(LUMINANCE_CAP*(1.0-exp(-y/LUMINANCE_CAP))/y)")
        source(GlassCompositeAgsl.SOURCE, "uPane[6]", "uPaneR[6]", "uPane[i]", "uPaneR[i]",
            "uBackdrop.eval(", "LUMINANCE_CAP=0.13", "BEVEL_DP=24.0", "min(36.0,uMaxShift)",
            "uGlaze", "snowCap(", "water(", "beadLight(", "shift*0.92")
    }

    @Test fun everyWeatherIsFiniteAtNightAndInDaylight() {
        assertEquals(35, WeatherSlug.entries.map { it.slug }.toSet().size)
        for (slug in WeatherSlug.entries) for (scene in SceneId.entries) for (alt in listOf(-14.0, 1.0, 62.0)) {
            val weather = WeatherCatalog.weatherOf(slug.slug)
            assertEquals(WeatherCatalog.weatherOf(slug), weather)
            val l = scene.lookAt(DaylightSky(alt), 9.0, weather)
            val values = listOf(l.exposure, l.saturation, l.fogK!!, l.wind, l.cap, l.dust, l.hail, l.haze,
                l.bolt, l.mist, l.snowing, l.glaze, l.raining, l.drops, l.cloud, l.fireflies, l.rays?.strength ?: 0.0)
            assertTrue("$scene $slug $alt", values.all { it.isFinite() && it >= 0.0 })
            assertTrue(l.exposure > 0 && l.night in 0.0..1.0)
            assertTrue("$scene $slug $alt cap=${l.cap}", l.cap in 0.0..1.3)
            val normalized = listOf(l.dust, l.hail, l.haze, l.bolt, l.mist, l.snowing, l.glaze,
                l.raining, l.drops, l.cloud, l.fireflies)
            assertTrue("$scene $slug $alt $normalized", normalized.all { it in 0.0..1.0 })
            when (slug) {
                WeatherSlug.CLEAR -> assertTrue(l.cloud < .1 && l.raining + l.snowing + l.dust + l.hail + l.bolt == 0.0)
                WeatherSlug.STORM_RAIN -> assertTrue(l.raining > .8 && l.drops > .5 && l.cloud > .9)
                WeatherSlug.THUNDERSTORM_HAIL -> assertTrue(l.hail > .8 && l.bolt > .8 && l.raining > .5)
                WeatherSlug.BLIZZARD -> {
                    assertTrue(l.snowing == 1.0 && l.cap > 1.0 && l.raining == 0.0)
                    assertEquals(1.23, l.cap, 1e-9)
                }
                WeatherSlug.FOG -> assertTrue(l.mist > .2 && l.raining == 0.0)
                WeatherSlug.FLOATING_DUST -> assertTrue(l.dust >= .5 && l.raining == 0.0)
                else -> Unit
            }
            for (rgb in listOf(l.sunColour, l.zenith, l.horizon, l.ambient, l.smoke, l.glow)) {
                assertTrue(rgb.x.isFinite() && rgb.y.isFinite() && rgb.z.isFinite())
            }
        }
    }
}
