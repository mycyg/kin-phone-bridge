package dev.kinbridge.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class LinkState { PHONE_OFFLINE, VPS_UNREACHABLE, MAC_OFFLINE, ONLINE }

data class ConnectivitySnapshot(
    val linkState: LinkState = LinkState.PHONE_OFFLINE,
    val isValidatedInternet: Boolean = false,
    val isMetered: Boolean = false,
    val macOnline: Boolean = false,
    val macLastSeenSec: Double? = null,
    val snapshotRev: Long = 0L,
    val latestAlertId: String? = null,
    val lastCheckedMs: Long = 0L,
)

class ConnectivityMonitor(
    context: Context,
    private val clientProvider: PinnedHttpClientProvider = PinnedHttpClientProvider.shared,
) {
    private val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val current = MutableStateFlow(ConnectivitySnapshot())
    val state: StateFlow<ConnectivitySnapshot> = current.asStateFlow()
    private var active: Network? = null
    private var started = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = changeNetwork(network)
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (network == active) updateCapabilities(caps)
        }

        override fun onLost(network: Network) {
            if (network == active) changeNetwork(null)
        }
    }

    @Synchronized
    fun start() {
        if (started) return
        started = true
        active = manager.activeNetwork
        updateCapabilities(manager.getNetworkCapabilities(active))
        manager.registerDefaultNetworkCallback(callback)
    }

    @Synchronized
    fun stop() {
        if (!started) return
        manager.unregisterNetworkCallback(callback)
        started = false
    }

    private fun changeNetwork(network: Network?) {
        if (active == network) return
        active = network
        clientProvider.onNetworkChanged()
        updateCapabilities(null)
    }

    private fun updateCapabilities(caps: NetworkCapabilities?) {
        val validated = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        current.update {
            it.copy(
                isValidatedInternet = validated,
                isMetered = caps != null && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
                linkState = when {
                    !validated -> LinkState.PHONE_OFFLINE
                    !it.isValidatedInternet -> LinkState.VPS_UNREACHABLE
                    else -> it.linkState
                },
                macOnline = validated && it.macOnline,
                lastCheckedMs = System.currentTimeMillis(),
            )
        }
    }

    fun updateFromAppStatus(status: AppStatusDto) {
        current.update {
            it.copy(
                linkState = when {
                    !it.isValidatedInternet -> LinkState.PHONE_OFFLINE
                    !status.vpsOk -> LinkState.VPS_UNREACHABLE
                    !status.macOnline -> LinkState.MAC_OFFLINE
                    else -> LinkState.ONLINE
                },
                macOnline = it.isValidatedInternet && status.vpsOk && status.macOnline,
                macLastSeenSec = status.macLastSeenSec,
                snapshotRev = status.snapshotRev,
                latestAlertId = status.latestAlertId,
                lastCheckedMs = System.currentTimeMillis(),
            )
        }
    }

    fun markVpsUnreachable() {
        current.update {
            it.copy(
                linkState = if (it.isValidatedInternet) LinkState.VPS_UNREACHABLE else LinkState.PHONE_OFFLINE,
                macOnline = false,
                lastCheckedMs = System.currentTimeMillis(),
            )
        }
    }
}
