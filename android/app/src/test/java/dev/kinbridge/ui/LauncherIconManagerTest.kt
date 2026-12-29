package dev.kinbridge.ui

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
