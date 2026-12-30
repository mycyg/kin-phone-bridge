package dev.kinbridge.ui

import dev.kinbridge.BuildConfig
import dev.kinbridge.ui.theme.Season
import org.junit.Assert.*
import org.junit.Test

class LauncherIconManagerTest {
    @Test fun allSeasonsAndFallback() {
        val expected = mapOf(Season.SUMMER to ".LauncherSummer", Season.SPRING to ".LauncherSpring",
            Season.AUTUMN to ".LauncherAutumn", Season.WINTER to ".LauncherWinter")
        expected.forEach { (season, alias) ->
            assertEquals(alias, LauncherIconCatalog.alias(season))
            assertEquals(season, LauncherIconCatalog.seasonForAlias(alias))
            assertTrue(LauncherIconCatalog.displayName(season).contains(" · "))
        }
        assertEquals(".LauncherSummer", LauncherIconCatalog.alias(LauncherIconCatalog.seasonForAlias(".Unknown")))
    }

    @Test fun launcherClassesUseTheManifestNamespaceEvenForDebug() {
        val expectedAppId = if (BuildConfig.DEBUG) "dev.kinbridge.debug" else "dev.kinbridge"
        assertEquals(expectedAppId, BuildConfig.APPLICATION_ID)
        val expected = mapOf(
            Season.SUMMER to "dev.kinbridge.LauncherSummer",
            Season.SPRING to "dev.kinbridge.LauncherSpring",
            Season.AUTUMN to "dev.kinbridge.LauncherAutumn",
            Season.WINTER to "dev.kinbridge.LauncherWinter",
        )
        expected.forEach { (season, className) ->
            val alias = LauncherIconCatalog.alias(season)
            assertEquals(className, LauncherIconCatalog.componentClassName(alias))
            assertEquals(className, LauncherIconCatalog.componentClassName(className))
        }
    }

    @Test fun alwaysEnableBeforeDisablingTheOtherThree() {
        Season.entries.forEach { season ->
            val calls = mutableListOf<Pair<String, Boolean>>()
            LauncherIconCatalog.plan(season).apply { alias, enabled -> calls += alias to enabled }
            assertEquals(LauncherIconCatalog.alias(season) to true, calls.first())
            assertEquals(4, calls.map { it.first }.distinct().size)
            assertEquals(4, calls.size)
            assertTrue(calls.drop(1).none { it.second })
        }
    }
}
