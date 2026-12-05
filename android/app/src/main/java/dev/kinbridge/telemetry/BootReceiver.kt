package dev.kinbridge.telemetry

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.kinbridge.data.AppPrefs

/** Re-registers periodic telemetry WorkManager schedule after phone reboot (does NOT start BLE play mode). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = AppPrefs(context)
        if (prefs.telemetryEnabled && prefs.isConfigured()) {
            TelemetryWorker.schedule(context, prefs.telemetryIntervalMin)
        }
    }
}
