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

    override fun onCreate() {
        super<Application>.onCreate()
        container = AppContainer(this)
        AlertNotifications.ensureChannels(this)
        container.connectivityMonitor.start()
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
        val prefs = container.prefs
        dev.kinbridge.service.CompanionTileService.setEnabled(this, prefs.companionFeatureEnabled)
        if (prefs.telemetryEnabled && prefs.isConfigured()) {
            TelemetryWorker.schedule(this, prefs.telemetryIntervalMin)
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        foregroundSync = owner.lifecycleScope.launch(Dispatchers.IO) {
            val monitor = container.connectivityMonitor
            monitor.state.map { it.isValidatedInternet }.distinctUntilChanged().collectLatest { online ->
                if (!online || !container.prefs.isConfigured()) return@collectLatest
                var backoff = 2_000L
                var first = true
                while (isActive) {
                    val status = container.bridgeClient.fetchAppStatus().getOrNull()
                    if (status == null) monitor.markVpsUnreachable() else monitor.updateFromAppStatus(status)
                    if (first || status?.macOnline == true) container.twoTierSyncManager.syncHotScreen()
                    if (status?.macOnline == true) {
                        container.twoTierSyncManager.reconcileChatSince()
                        container.outboxProcessor.flushPending()
                        break
                    }
                    // The phone can stay on the same network while the computer wakes up.
                    first = false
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
