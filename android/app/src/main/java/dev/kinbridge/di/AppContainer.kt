package dev.kinbridge.di

import android.content.Context
import dev.kinbridge.widget.WidgetUpdater
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.data.local.KinLocalDatabase
import dev.kinbridge.network.BridgeClient
import dev.kinbridge.network.ConnectivityMonitor
import dev.kinbridge.network.KinRelayClient
import dev.kinbridge.network.OutboxProcessor
import dev.kinbridge.network.PinnedHttpClientProvider
import dev.kinbridge.network.RelayOutboxTransport
import dev.kinbridge.network.RoomOutboxStore
import dev.kinbridge.network.TwoTierSyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(context: Context) {
    private val app = context.applicationContext
    val prefs = AppPrefs(app)
    val httpClientProvider = PinnedHttpClientProvider.shared
    val database by lazy { KinLocalDatabase.create(app) }
    val connectivityMonitor = ConnectivityMonitor(app, httpClientProvider)
    val bridgeClient = BridgeClient(prefs, httpClientProvider)
    val relayClient = KinRelayClient(prefs, httpClientProvider)
    val sensitiveRefResolver = relayClient.sensitiveRefResolver
    val twoTierSyncManager by lazy {
        TwoTierSyncManager(prefs, relayClient, database) { WidgetUpdater.updateAll(app) }
    }
    private val store by lazy { RoomOutboxStore(database) { id, until -> dev.kinbridge.network.KeptWorker.schedule(app, id, until) } }
    internal val transport by lazy { RelayOutboxTransport(relayClient, store) { twoTierSyncManager.reconcileChatSince().getOrThrow() } }
    val outboxProcessor by lazy { OutboxProcessor(store, transport) }
    /** For what has to be finished although its page, or the whole window, is gone. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}
