package dev.kinbridge.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

object OemIntents {
    enum class Oem { XIAOMI, HUAWEI_HONOR, OPPO_OPLUS, VIVO, SAMSUNG, GENERIC }

    fun detect(manufacturer: String = Build.MANUFACTURER, brand: String = Build.BRAND): Oem {
        val device = "$manufacturer $brand".lowercase()
        fun matches(vararg names: String) = names.any { device.contains(it) }
        return when {
            matches("xiaomi", "redmi", "poco") -> Oem.XIAOMI
            matches("huawei", "honor") -> Oem.HUAWEI_HONOR
            matches("oppo", "oplus", "oneplus", "realme") -> Oem.OPPO_OPLUS
            matches("vivo", "iqoo") -> Oem.VIVO
            matches("samsung") -> Oem.SAMSUNG
            else -> Oem.GENERIC
        }
    }

    fun oemDisplayName() = when (detect()) {
        Oem.XIAOMI -> "小米 / HyperOS"
        Oem.HUAWEI_HONOR -> "华为 / 荣耀"
        Oem.OPPO_OPLUS -> "OPPO / 一加 / 真我"
        Oem.VIVO -> "vivo / iQOO"
        Oem.SAMSUNG -> "三星"
        Oem.GENERIC -> if (Build.MANUFACTURER.equals("google", true)) "Google Pixel" else "Android"
    }

    fun recentsLockHint() = when (detect()) {
        Oem.XIAOMI -> "在最近任务中长按Kin卡片，点锁形图标。省电策略选「无限制」。"
        Oem.HUAWEI_HONOR -> "在最近任务中下拉Kin卡片锁定。在应用启动管理里允许后台活动。"
        Oem.OPPO_OPLUS -> "在最近任务中点Kin右上角菜单，选「锁定」。在耗电管理里允许后台运行。"
        Oem.VIVO -> "在最近任务中下拉Kin卡片锁定，再到后台耗电管理中允许后台高耗电。"
        Oem.SAMSUNG -> "在最近任务中点Kin图标，选择「保持打开」，并移出休眠应用列表。"
        Oem.GENERIC -> "在应用信息中允许后台运行。如果最近任务支持锁定，可锁定Kin卡片。"
    }

    private fun details(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    private fun launch(context: Context, candidates: List<Intent>) {
        for (intent in candidates + details(context)) {
            if (runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }

    private fun activity(pkg: String, name: String) = Intent().setClassName(pkg, name)

    fun openAutostart(context: Context) {
        val candidates = when (detect()) {
            Oem.XIAOMI -> listOf(
                activity("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            )
            Oem.HUAWEI_HONOR -> listOf("com.huawei.systemmanager", "com.hihonor.systemmanager").map {
                activity(it, "$it.startupmgr.ui.StartupNormalAppListActivity")
            }
            Oem.OPPO_OPLUS -> listOf(
                activity("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity"),
                activity("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            )
            Oem.VIVO -> listOf(
                activity("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                activity("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
            )
            else -> emptyList()
        }
        launch(context, candidates)
    }

    fun openBatteryUnrestricted(context: Context) {
        val pkg = context.packageName
        val custom = when (detect()) {
            Oem.XIAOMI -> activity("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
                .putExtra("package_name", pkg)
                .putExtra("package_label", context.applicationInfo.loadLabel(context.packageManager).toString())
            Oem.OPPO_OPLUS -> activity("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerConsumptionActivity")
                .putExtra("pkgName", pkg)
            Oem.VIVO -> activity("com.vivo.abe", "com.vivo.applicationbehaviorengine.ui.ExcessivePowerManagerActivity")
            else -> null
        }
        launch(
            context,
            listOfNotNull(
                custom,
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg")),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            ),
        )
    }

    fun openAppDetails(context: Context) = launch(context, emptyList())

    fun openUsageAccessSettings(context: Context) = launch(context, listOf(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)))

    fun openChannelSettings(context: Context, channelId: String) {
        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
        launch(context, listOf(intent))
    }
}
