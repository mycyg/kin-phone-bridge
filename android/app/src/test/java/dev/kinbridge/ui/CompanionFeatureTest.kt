package dev.kinbridge.ui

import android.content.SharedPreferences
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.ui.screens.SettingPage
import dev.kinbridge.ui.screens.visibleSettingPages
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
        assertFalse(SettingPage.COMPANION in visibleSettingPages(false))
        assertTrue(SettingPage.COMPANION in visibleSettingPages(true))
        assertEquals(SettingPage.entries.filterNot { it == SettingPage.COMPANION }, visibleSettingPages(false))
        assertEquals(SettingPage.entries, visibleSettingPages(true))
    }

    private fun inMemoryPreferences(): SharedPreferences {
        val values = mutableMapOf<String, Boolean>()
        val pending = mutableMapOf<String, Boolean>()
        val interfaces = arrayOf(SharedPreferences::class.java, SharedPreferences.Editor::class.java)
        return Proxy.newProxyInstance(javaClass.classLoader, interfaces) { proxy, method, args ->
            when (method.name) {
                "getBoolean" -> values[args[0] as String] ?: args[1]
                "edit" -> proxy
                "putBoolean" -> {
                    pending[args[0] as String] = args[1] as Boolean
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
