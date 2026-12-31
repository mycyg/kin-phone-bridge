package dev.kinbridge.ui.theme

import androidx.compose.ui.text.font.FontFamily
import dev.kinbridge.ui.actions.HouseRequests
import dev.kinbridge.ui.actions.LookChange
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.network.inMemoryPreferences
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class LivingGlassFontsTest {
    private val public = LocalFontAvailability(false, false)
    private val local = LocalFontAvailability(true, true)

    @Test fun defaultsAndChoicesFollowTheTwoIndependentAssets() {
        val common = listOf(FontPack.SUNNY, FontPack.WENKAI, FontPack.CLEAN)
        assertEquals(common, availablePacks(public))
        assertEquals(FontPack.entries, availablePacks(local))
        assertEquals(listOf(FontPack.SUIXIN) + common, availablePacks(LocalFontAvailability(false, true)))
        assertEquals(listOf(FontPack.MUYAO) + common, availablePacks(LocalFontAvailability(true, false)))
        assertEquals(FontPack.SUNNY, defaultPack(LocalFontAvailability(false, true)))
        for (raw in listOf(null, "", "  ", "native", "unknown")) {
            assertEquals(FontPack.SUNNY, normalizeFontPack(raw, public))
            assertEquals(FontPack.MUYAO, normalizeFontPack(raw, local))
        }
        assertEquals(FontPack.WENKAI, normalizeFontPack("source-han", local))
        for (pack in FontPack.entries) {
            assertEquals(pack, normalizeFontPack(pack.id, public))
            assertEquals(pack in common, isLocallyAvailable(pack, public))
        }
    }

    @Test fun titlesCanKeepTheirHandwritingWhileReadoutsUseLiningFigures() {
        val base = LivingGlassTypography()
        listOf(base.chromeFamily, base.numeralFamily, base.displayFamily, base.voiceFamily).forEach {
            assertEquals(FontFamily.SansSerif, it)
        }
        val type = base.copy(displayFamily = FontFamily.Cursive, numeralFamily = FontFamily.Monospace)
        for (style in listOf(type.numeralL, type.numeral(type.title2))) {
            assertEquals(FontFamily.Monospace, style.fontFamily)
            assertEquals("tnum, lnum", style.fontFeatureSettings)
        }
        assertEquals(FontFamily.Cursive, type.title3.withNumerals().fontFamily)
        for (style in listOf(type.small, type.body, type.label, type.micro)) assertEquals(FontFamily.SansSerif, style.fontFamily)
    }

    @Test fun upgradeAddsOnlyTheChosenPackToExistingPreferences() {
        val storage = inMemoryPreferences()
        storage.edit().putString("phone_token_enc", "fixture").putString("tls_pin_sha256_enc", "pin")
            .putString("base_url", "https://fixture.invalid").putBoolean("companion_feature_enabled", false).apply()
        val before = storage.all.toMap()
        val prefs = AppPrefs(storage)
        assertFalse(prefs.hasChosenFontPack)
        assertEquals(FontPack.SUNNY, normalizeFontPack(prefs.fontPack, public))
        assertEquals(before, storage.all)
        prefs.fontPack = "clean"
        assertEquals("clean", AppPrefs(storage).fontPack)
        assertEquals(before + ("font_pack" to "clean"), storage.all)
    }

    @Test fun onlyTheFontGoesToTheComputer() {
        val patch = HouseRequests.look(LookChange(fontPack = "sunny"))
        assertEquals("appearance", patch.route)
        assertEquals("""{"livingGlass":{"fontPack":"sunny"}}""", patch.body.toString())
    }

    @Test fun noSerifInAppOrWidgets() {
        val sources = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(sources.any { it.name == "WidgetParts.kt" })
        assertTrue(sources.none { "FontFamily.Serif" in it.readText() })
    }
}
