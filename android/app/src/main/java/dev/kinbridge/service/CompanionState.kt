package dev.kinbridge.service

import dev.kinbridge.ble.BleConnectionStatus
import dev.kinbridge.ble.ChannelCaps
import dev.kinbridge.ble.PatternSpec
import dev.kinbridge.ble.ToyChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CompanionUiState(
    val running: Boolean = false,
    val vpsConnected: Boolean = false,
    val vpsMessage: String = "未开启陪伴连接",
    val ble: BleConnectionStatus = BleConnectionStatus(),
    val suck: Int = 0,
    val vibe: Int = 0,
    val ems: Int = 0,
    val patterns: Map<ToyChannel, PatternSpec?> = mapOf(
        ToyChannel.SUCK to null,
        ToyChannel.VIBE to null,
        ToyChannel.EMS to null,
    ),
    val caps: ChannelCaps = ChannelCaps(),
    val liveHrBpm: Int? = null,
    val watchHrName: String? = null,
    val recentLogs: List<String> = emptyList(),
) {
    fun intensityOf(channel: ToyChannel): Int = when (channel) {
        ToyChannel.SUCK -> suck
        ToyChannel.VIBE -> vibe
        ToyChannel.EMS -> ems
    }

    fun anyActive(): Boolean = suck > 0 || vibe > 0 || ems > 0 || patterns.values.any { it != null }
}

/** Process-wide observable state shared between ForegroundService, Quick Tile, and Compose UI. */
object CompanionStateHolder {
    private val _state = MutableStateFlow(CompanionUiState())
    val state: StateFlow<CompanionUiState> = _state.asStateFlow()

    internal fun update(transform: (CompanionUiState) -> CompanionUiState) {
        _state.value = transform(_state.value)
    }

    internal fun log(message: String) {
        val stamp = java.time.LocalTime.now().withNano(0).toString()
        update { cur -> cur.copy(recentLogs = (cur.recentLogs + "[$stamp] $message").takeLast(60)) }
    }
}
