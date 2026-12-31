package dev.kinbridge.telemetry

import android.content.Context
import dev.kinbridge.widget.WidgetUpdater
import dev.kinbridge.KinBridgeApp
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.data.LocationMode
import dev.kinbridge.network.BridgeClient
import dev.kinbridge.network.DeviceStateDto
import dev.kinbridge.network.LocationStateDto
import dev.kinbridge.network.PhoneTelemetryDto
import dev.kinbridge.network.UsageSummaryDto
import dev.kinbridge.service.AlertNotifications
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

internal fun phoneSnapshot(
    capturedAt: String, device: DeviceStateDto, usage: UsageSummaryDto?,
    mode: LocationMode, permitted: Boolean, fix: LocationStateDto?,
): PhoneTelemetryDto {
    val status = when {
        mode == LocationMode.OFF -> "off"
        !permitted -> "permission_denied"
        fix == null -> "unavailable"
        else -> "available"
    }
    return PhoneTelemetryDto(capturedAt, device, usage, fix.takeIf { status == "available" }, status)
}

/**
 * Zero-persistent-socket periodic phone telemetry pusher.
 * Uploads phone state and fetches unread alerts in the same WorkManager wake.
 */
class TelemetryWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = AppPrefs(applicationContext)
        if (!prefs.isConfigured()) return Result.success()
        val daily = HealthConnectPrefs(applicationContext)
        val client = BridgeClient(prefs, healthEnabled = { daily.enabled })
        val location = inputData.getBoolean("revokeLocation", false)
        val health = inputData.getBoolean("revokeHealth", false)
        val revokeDaily = inputData.getBoolean("revokeDailyHealth", false)
        if (location || health || revokeDaily) {
            return if (client.revokeSharing(location, health, revokeDaily).isSuccess) Result.success() else Result.retry()
        }
        val since = prefs.lastAlertId
        client.fetchAlerts(since).onSuccess { response ->
            AlertNotifications.deliver(applicationContext, prefs, since, response.alerts)
            // A foreground cache hit must not hide missed background work on HyperOS.
            prefs.lastBackgroundSyncMs = System.currentTimeMillis()
        }
        val app = KinBridgeApp.from(applicationContext)
        val changed = app.container.twoTierSyncManager.syncHotScreen().getOrDefault(false)
        if (!changed && since != prefs.lastAlertId) WidgetUpdater.updateAll(app)
        if (!prefs.telemetryEnabled) return Result.success()
        val snapshot = buildSnapshot(applicationContext, prefs)
        if (!prefs.telemetryEnabled) return Result.success()
        val upload = client.uploadPhoneTelemetry(snapshot)
        if (prefs.telemetryEnabled) client.uploadHealthIfAvailable().onFailure { android.util.Log.w("KinHealth", "健康数据没同步", it) }
        if (prefs.telemetryEnabled && daily.enabled) {
            dev.kinbridge.network.networkResult {
                val base = prefs.baseUrl
                val token = prefs.phoneToken
                val pin = prefs.tlsPinForConnection()
                HealthConnectCollector.collectIfReady(applicationContext) {
                    client.revokeSharing(location = false, health = false, permissionLost = true).getOrThrow()
                }?.let { snapshot ->
                    client.uploadHealthSnapshot(base, token, pin, snapshot.json, snapshot.stillPermitted).getOrThrow()
                }
            }.onFailure { android.util.Log.w("KinHealth", "日常健康没同步", it) }
        }
        return upload.fold(
            onSuccess = {
                prefs.lastTelemetrySyncMs = System.currentTimeMillis()
                prefs.lastTelemetryResult = "同步好了，电量 ${snapshot.device.batteryPct}%"
                Result.success()
            },
            onFailure = { err ->
                prefs.lastTelemetryResult = dev.kinbridge.ui.Words.sayError(err, dev.kinbridge.ui.Words.Doing.SEND)
                if (runAttemptCount < 2) Result.retry() else Result.failure()
            },
        )
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "kin_phone_telemetry_periodic"

        suspend fun buildSnapshot(context: Context, prefs: AppPrefs): PhoneTelemetryDto {
            val nowMs = System.currentTimeMillis()
            val capturedAt = Instant.ofEpochMilli(nowMs)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
            val device = DeviceStateCollector.collect(context, prefs.includeBtAudioName)
            val usage = UsageStatsCollector.collect(
                context = context,
                blacklist = prefs.blacklistedPackages,
                nowMs = nowMs,
            )
            var moving = false
            val fix = LocationCollector.collect(context, prefs, device, nowMs) { moving = it }
            // Collection may have waited for GPS or geocoding while sharing was turned off.
            val snapshot = phoneSnapshot(capturedAt, device, usage, prefs.locationMode, LocationCollector.hasPermission(context), fix)
            return snapshot.copy(contextTag = dailyContext(device, java.time.LocalTime.now().hour, snapshot.location,
                prefs.place("home"), prefs.place("office"), moving && snapshot.location != null))
        }

        fun schedule(context: Context, intervalMinutes: Long) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<TelemetryWorker>(
                intervalMinutes.coerceAtLeast(15L),
                TimeUnit.MINUTES,
            )
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                req,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
        }

        fun retryRevocation(context: Context, location: Boolean, health: Boolean, daily: Boolean = false) {
            val req = OneTimeWorkRequestBuilder<TelemetryWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(androidx.work.workDataOf("revokeLocation" to location, "revokeHealth" to health, "revokeDailyHealth" to daily))
                .build()
            WorkManager.getInstance(context).enqueue(req)
        }

        fun syncNow(context: Context) {
            val req = OneTimeWorkRequestBuilder<TelemetryWorker>().build()
            WorkManager.getInstance(context).enqueue(req)
        }
    }
}
