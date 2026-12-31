package dev.kinbridge.service

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.kinbridge.data.AppPrefs

/** Android Keep-Alive Quick Settings Tile to start/stop on-demand companion mode in 1 tap. */
class CompanionTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val prefs = AppPrefs(this)
        if (CompanionStateHolder.state.value.running) {
            CompanionForegroundService.stop(this)
        } else if (prefs.companionFeatureEnabled && prefs.isConfigured()) {
            CompanionForegroundService.start(this)
        }
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val state = CompanionStateHolder.state.value
        val enabled = AppPrefs(this).companionFeatureEnabled
        tile.state = when {
            state.running -> Tile.STATE_ACTIVE
            enabled -> Tile.STATE_INACTIVE
            else -> Tile.STATE_UNAVAILABLE
        }
        tile.label = if (state.running) "Kin 陪伴中" else "Kin 陪伴"
        tile.subtitle = when {
            !enabled -> if (state.running) "点击停止" else "未启用"
            !state.running -> "点击开启"
            state.ble.connected -> "蓝牙已连接"
            else -> "重连中..."
        }
        tile.updateTile()
    }

    companion object {
        fun setEnabled(context: Context, enabled: Boolean) {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, CompanionTileService::class.java),
                if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
            if (enabled) requestUpdate(context)
        }

        fun requestUpdate(context: Context) {
            runCatching {
                requestListeningState(context, ComponentName(context, CompanionTileService::class.java))
            }
        }
    }
}
