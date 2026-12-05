package dev.kinbridge.service

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.kinbridge.data.AppPrefs

/** HyperOS Quick Settings Tile to start/stop on-demand companion mode in 1 tap. */
class CompanionTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val prefs = AppPrefs(this)
        if (!prefs.isConfigured()) return
        val running = CompanionStateHolder.state.value.running
        if (running) {
            CompanionForegroundService.stop(this)
        } else {
            CompanionForegroundService.start(this)
        }
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val state = CompanionStateHolder.state.value
        tile.state = if (state.running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (state.running) "Kin 陪伴中" else "Kin 陪伴"
        tile.subtitle = when {
            !state.running -> "点击开启"
            state.ble.connected -> "蓝牙已连"
            else -> "重连中..."
        }
        tile.updateTile()
    }

    companion object {
        fun requestUpdate(context: Context) {
            runCatching {
                requestListeningState(context, ComponentName(context, CompanionTileService::class.java))
            }
        }
    }
}
