package dev.kinbridge.ui

import android.content.SharedPreferences
import dev.kinbridge.data.AppPrefs
import java.lang.reflect.Proxy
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

    private fun inMemoryPreferences(): SharedPreferences {
        val values = mutableMapOf<String, Any>()
        val pending = mutableMapOf<String, Any>()
        val interfaces = arrayOf(SharedPreferences::class.java, SharedPreferences.Editor::class.java)
        return Proxy.newProxyInstance(javaClass.classLoader, interfaces) { proxy, method, args ->
            when (method.name) {
                "getBoolean", "getStringSet" -> values[args[0] as String] ?: args[1]
                "edit" -> proxy
                "putBoolean", "putStringSet" -> {
                    pending[args[0] as String] = args[1]!!
                    proxy
                }
                "apply" -> {
                    values.putAll(pending)
                    pending.clear()
                    null
                }
                else -> error("Unexpected preferences call: ${method.name}")
            }
        } as SharedPreferences
    }
}
