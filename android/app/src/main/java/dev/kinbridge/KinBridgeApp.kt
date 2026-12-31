package dev.kinbridge

import android.app.Application
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import dev.kinbridge.di.AppContainer
import dev.kinbridge.service.AlertNotifications
import dev.kinbridge.telemetry.TelemetryWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

class KinBridgeApp : Application(), DefaultLifecycleObserver {
    lateinit var container: AppContainer
        private set
    private var foregroundSync: Job? = null

    // The phone settings page writes heart-rate sharing directly to AppPrefs.
    private val sharingListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        val prefs = container.prefs
        val disabled = key == "telemetry_enabled" && !prefs.telemetryEnabled
        val location = disabled || (key == "location_mode" && prefs.locationMode == dev.kinbridge.data.LocationMode.OFF)
        val health = disabled || (key == "shareHeartRate" && !prefs.shareHeartRate) ||
            (key == "enable_watch_live_hr" && !prefs.enableWatchLiveHr)
        if ((location || health) && prefs.isConfigured()) {
            container.scope.launch(Dispatchers.IO) {
                container.bridgeClient.revokeSharing(location, health).onFailure {
                    android.util.Log.w("KinBridge", "撤回共享失败，联网后重试", it)
                    TelemetryWorker.retryRevocation(this@KinBridgeApp, location, health)
                }
            }
        }
    }

    override fun onCreate() {
        super<Application>.onCreate()
        container = AppContainer(this)
        getSharedPreferences("kin_bridge_prefs", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(sharingListener)
        AlertNotifications.ensureChannels(this)
        container.connectivityMonitor.start()
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
        val prefs = container.prefs
        dev.kinbridge.service.CompanionTileService.setEnabled(this, prefs.companionFeatureEnabled)
        if (prefs.isConfigured()) {
            TelemetryWorker.schedule(this, prefs.telemetryIntervalMin)
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        foregroundSync = owner.lifecycleScope.launch(Dispatchers.IO) {
            val monitor = container.connectivityMonitor
            monitor.state.map { it.isValidatedInternet }.distinctUntilChanged().collectLatest { online ->
                if (!online || !container.prefs.isConfigured()) return@collectLatest
                var backoff = 2_000L
                var syncedRev: Long? = null
                while (isActive) {
                    val status = container.bridgeClient.fetchAppStatus().getOrNull()
                    if (status == null) monitor.markVpsUnreachable() else monitor.updateFromAppStatus(status)
                    if (status?.macOnline == true) {
                        if (syncedRev != status.snapshotRev) {
                            val sync = container.twoTierSyncManager
                            val hot = sync.syncHotScreen()
                            if (sync.reconcileChatSince().isSuccess && hot.isSuccess) syncedRev = status.snapshotRev
                            container.outboxProcessor.flushPending()
                        }
                        backoff = 2_000L
                        delay(5_000L)
                        continue
                    }
                    if (backoff == 2_000L) container.twoTierSyncManager.syncHotScreen()
                    syncedRev = null
                    delay(backoff)
                    backoff = (backoff * 2).coerceAtMost(60_000L)
                }
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        foregroundSync?.cancel()
        container.sensitiveRefResolver.clear()
    }

    companion object {
        fun from(context: Context): KinBridgeApp = context.applicationContext as KinBridgeApp
    }
}
