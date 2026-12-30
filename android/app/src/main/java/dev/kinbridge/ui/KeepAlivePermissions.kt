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
) {
    val allCoreGranted: Boolean
        get() = usageAccess && batteryUnrestricted && notifications
}

object KeepAlivePermissions {
    private fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun check(context: Context): PermissionStatusSummary {
        val usage = UsageStatsCollector.hasUsagePermission(context)
        val bt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            granted(context, Manifest.permission.BLUETOOTH_SCAN) &&
                granted(context, Manifest.permission.BLUETOOTH_CONNECT) &&
                granted(context, Manifest.permission.BLUETOOTH_ADVERTISE)
        } else {
            granted(context, Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            granted(context, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val battery = pm.isIgnoringBatteryOptimizations(context.packageName)
        val coarse = granted(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        val fine = granted(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val bg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        } else {
            coarse
        }
        return PermissionStatusSummary(
            usageAccess = usage,
            bluetooth = bt,
            notifications = notif,
            batteryUnrestricted = battery,
            locationCoarse = coarse,
            locationFine = fine,
            locationBackground = bg,
        )
    }

    fun requiredRuntimePermissions(): Array<String> = noticePermissions() + nearbyPermissions()

    fun noticePermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()

    /** Before Android 12 a phone finds devices nearby only for those who may know where it is. */
    fun nearbyPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
        } else {
            foregroundLocationPermissions(LocationMode.FINE)
        }

    fun foregroundLocationPermissions(mode: LocationMode): Array<String> = when (mode) {
        LocationMode.FINE -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        LocationMode.COARSE -> arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)
        LocationMode.OFF -> emptyArray()
    }

    fun canRequestBackgroundLocation(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && check(context).locationCoarse

    fun backgroundLocationPermission(): String = Manifest.permission.ACCESS_BACKGROUND_LOCATION
}
