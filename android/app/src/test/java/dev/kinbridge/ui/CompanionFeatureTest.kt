package dev.kinbridge.ui

import dev.kinbridge.network.inMemoryPreferences
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.service.CompanionTileService
import java.io.File
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionFeatureTest {
    @Test fun companionDefaultsToOffAndPersistsBothChoices() {
        val storage = inMemoryPreferences()
        val prefs = AppPrefs(storage)
        assertFalse(AppPrefs.DEFAULT_COMPANION_FEATURE_ENABLED)
        assertFalse(SettingsState().companionFeatureEnabled)
        assertFalse(prefs.companionFeatureEnabled)

        prefs.companionFeatureEnabled = true
        assertTrue(storage.getBoolean("companion_feature_enabled", false))
        assertTrue(AppPrefs(storage).companionFeatureEnabled)

        prefs.companionFeatureEnabled = false
        assertFalse(storage.getBoolean("companion_feature_enabled", true))
        assertFalse(AppPrefs(storage).companionFeatureEnabled)
    }

    @Test fun onlyTheCompanionPageRequiresOptIn() {
        assertFalse(HousePage.COMPANION in HousePage.visible(false))
        assertTrue(HousePage.COMPANION in HousePage.visible(true))
        assertEquals(HousePage.entries.filterNot { it == HousePage.COMPANION }, HousePage.visible(false))
        assertEquals(HousePage.entries, HousePage.visible(true))
    }

    @Test fun onlyTheUnmodifiedSandboxDefaultIsMigrated() {
        val storage = inMemoryPreferences()
        val prefs = AppPrefs(storage)
        val overseas = setOf("com.paypal.android.p2pmobile", "com.revolut.revolut", "com.chase.sig.android",
            "com.bankofamerica.cashpromobile", "com.barclays.android.barclaysmobilebanking", "com.monzo.android",
            "com.x8bit.bitwarden", "com.onepassword.android", "keepass2android.keepass2android")
        prefs.blacklistedPackages = overseas + "mine"
        assertEquals(overseas + "mine", prefs.blacklistedPackages)
        prefs.blacklistedPackages = overseas
        assertEquals(AppPrefs.DEFAULT_PRIVACY_BLACKLIST, prefs.blacklistedPackages)
        assertTrue("com.unionpay" in storage.getStringSet("blacklisted_packages", null).orEmpty())
        prefs.blacklistedPackages = emptySet()
        assertTrue(prefs.blacklistedPackages.isEmpty())
    }

    @Test fun installedTileStartsDisabledBeforeTheAppRuns() {
        val config = Properties()
        requireNotNull(javaClass.getResourceAsStream("/com/android/tools/test_config.properties")).use { config.load(it) }
        val manifest = File(requireNotNull(config.getProperty("android_merged_manifest")))
        val services = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(manifest).getElementsByTagName("service")
        val android = "http://schemas.android.com/apk/res/android"
        val tile = (0 until services.length).map { services.item(it) as Element }.single {
            it.getAttributeNS(android, "name") == CompanionTileService::class.java.name
        }
        assertEquals("false", tile.getAttributeNS(android, "enabled"))
    }
}
