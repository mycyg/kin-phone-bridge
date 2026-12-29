package dev.kinbridge.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import dev.kinbridge.data.LocationMode
import dev.kinbridge.telemetry.UsageStatsCollector

data class PermissionStatusSummary(
    val usageAccess: Boolean,
    val bluetooth: Boolean,
    val notifications: Boolean,
    val batteryUnrestricted: Boolean,
    val locationCoarse: Boolean = false,
    val locationFine: Boolean = false,
    val locationBackground: Boolean = false,
)

object HyperOsPermissions {
    fun check(context: Context): PermissionStatusSummary {
        val usage = UsageStatsCollector.hasUsagePermission(context)
        val bt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
        } else {
            granted(context, Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val battery = pm.isIgnoringBatteryOptimizations(context.packageName)
        return PermissionStatusSummary(
            usageAccess = usage,
            bluetooth = bt,
            notifications = notif,
            batteryUnrestricted = battery,
            locationCoarse = granted(context, Manifest.permission.ACCESS_COARSE_LOCATION),
            locationFine = granted(context, Manifest.permission.ACCESS_FINE_LOCATION),
            locationBackground = granted(context, backgroundLocationPermission()),
        )
    }

    fun requiredRuntimePermissions(): Array<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list += Manifest.permission.BLUETOOTH_SCAN
            list += Manifest.permission.BLUETOOTH_CONNECT
            list += Manifest.permission.BLUETOOTH_ADVERTISE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list += Manifest.permission.POST_NOTIFICATIONS
        }
        return list.toTypedArray()
    }

    private fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun foregroundLocationPermissions(mode: LocationMode): Array<String> = when (mode) {
        LocationMode.OFF -> emptyArray()
        LocationMode.COARSE -> arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)
        LocationMode.FINE -> arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun backgroundLocationPermission(): String = Manifest.permission.ACCESS_BACKGROUND_LOCATION

    fun canRequestBackgroundLocation(context: Context): Boolean =
        granted(context, Manifest.permission.ACCESS_COARSE_LOCATION) ||
            granted(context, Manifest.permission.ACCESS_FINE_LOCATION)

    fun openUsageAccessSettings(context: Context) = OemIntents.openUsageAccessSettings(context)
    fun openBatteryUnrestricted(context: Context) = OemIntents.openBatteryUnrestricted(context)
    fun openHyperOsAutostart(context: Context) = OemIntents.openAutostart(context)
    fun openAppDetails(context: Context) = OemIntents.openAppDetails(context)
}
