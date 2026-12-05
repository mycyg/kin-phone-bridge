package dev.kinbridge

import android.app.Application
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.telemetry.TelemetryWorker

class KinBridgeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val prefs = AppPrefs(this)
        if (prefs.telemetryEnabled && prefs.isConfigured()) {
            TelemetryWorker.schedule(this, prefs.telemetryIntervalMin)
        }
    }
}
