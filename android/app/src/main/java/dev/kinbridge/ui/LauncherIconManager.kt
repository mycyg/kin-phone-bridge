package dev.kinbridge.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.ui.theme.Season

data class ComponentTogglePlan(val enableAlias: String, val disableAliases: List<String>) {
    fun apply(setEnabled: (String, Boolean) -> Unit) {
        setEnabled(enableAlias, true)
        disableAliases.forEach { setEnabled(it, false) }
    }
}

object LauncherIconCatalog {
    const val COMPONENT_NAMESPACE = "dev.kinbridge"

    fun componentClassName(alias: String): String = if (alias.startsWith(".")) "$COMPONENT_NAMESPACE$alias" else alias

    private val icons = mapOf(
        Season.SUMMER to (".LauncherSummer" to "夏 · 林中溪流"),
        Season.SPRING to (".LauncherSpring" to "春 · 蒲公英原野"),
        Season.AUTUMN to (".LauncherAutumn" to "秋 · 银杏大道"),
        Season.WINTER to (".LauncherWinter" to "冬 · 冰封的湖"),
    )
    fun alias(season: Season) = icons.getValue(season).first
    fun displayName(season: Season) = icons.getValue(season).second
    fun seasonForAlias(alias: String?) = icons.entries.find { it.value.first == alias }?.key ?: Season.SUMMER
    fun plan(season: Season) = ComponentTogglePlan(alias(season), icons.keys.filter { it != season }.map(::alias))
}

object LauncherIconManager {
    fun switchSeason(context: Context, prefs: AppPrefs, season: Season) {
        val plan = LauncherIconCatalog.plan(season)
        plan.apply { alias, enabled ->
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context.packageName, LauncherIconCatalog.componentClassName(alias)),
                if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        prefs.launcherAlias = plan.enableAlias
    }
}
