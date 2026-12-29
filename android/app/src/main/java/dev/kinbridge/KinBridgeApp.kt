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
        if (prefs.telemetryEnabled && prefs.isConfigured()) {
            TelemetryWorker.schedule(this, prefs.telemetryIntervalMin)
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        foregroundSync = owner.lifecycleScope.launch(Dispatchers.IO) {
            val monitor = container.connectivityMonitor
            monitor.state.map { it.isValidatedInternet }.distinctUntilChanged().collectLatest { online ->
                if (!online || !container.prefs.isConfigured()) return@collectLatest
                val status = container.bridgeClient.fetchAppStatus().getOrElse {
                    monitor.markVpsUnreachable()
                    return@collectLatest
                }
                monitor.updateFromAppStatus(status)
                // The hot window can advance beyond locally pending turns. Reconcile from the old cursor.
                val beforeSync = container.database.chatMessageDao().latestConfirmedSeq()
                container.twoTierSyncManager.syncHotScreen()
                if (status.macOnline) {
                    container.twoTierSyncManager.reconcileChatSince(beforeSync)
                    container.outboxProcessor.flushPending()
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
