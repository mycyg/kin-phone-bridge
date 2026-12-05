package dev.kinbridge.telemetry

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import dev.kinbridge.network.DeviceStateDto

object DeviceStateCollector {
    fun collect(context: Context, includeBtAudioName: Boolean): DeviceStateDto {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) ((level * 100) / scale).coerceIn(0, 100) else 0
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged != 0
        val chargeType = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "ac"
            BatteryManager.BATTERY_PLUGGED_USB -> "usb"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
            else -> if (charging) "ac_or_usb" else "none"
        }

        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val screenOn = pm.isInteractive
        val locked = km.isKeyguardLocked

        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val ringerMode = when (am.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "silent"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            else -> "normal"
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val dndActive = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL

        val networkType = detectNetworkType(context)
        val (btConnected, btName) = detectBtAudio(context, includeBtAudioName)

        return DeviceStateDto(
            batteryPct = pct,
            charging = charging,
            chargeType = chargeType,
            screenOn = screenOn,
            locked = locked,
            ringerMode = ringerMode,
            dndActive = dndActive,
            networkType = networkType,
            btAudioConnected = btConnected,
            btAudioName = btName,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
        )
    }

    private fun detectNetworkType(context: Context): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val active = cm.activeNetwork ?: return "offline"
        val caps = cm.getNetworkCapabilities(active) ?: return "unknown"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "wifi"
            else -> "unknown"
        }
    }

    @SuppressLint("MissingPermission")
    private fun detectBtAudio(context: Context, includeName: Boolean): Pair<Boolean, String?> {
        return runCatching {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                ?: return false to null
            val adapter = bm.adapter ?: return false to null
            if (!adapter.isEnabled) return false to null
            val a2dp = adapter.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED
            val headset = adapter.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED
            val connected = a2dp || headset
            if (!connected) return false to null
            if (!includeName) return true to null
            val name = runCatching {
                bm.getConnectedDevices(BluetoothProfile.GATT).firstOrNull()?.name
                    ?: adapter.bondedDevices?.firstOrNull { dev ->
                        val cls = dev.bluetoothClass?.majorDeviceClass
                        cls == android.bluetooth.BluetoothClass.Device.Major.AUDIO_VIDEO
                    }?.name
            }.getOrNull()
            true to name
        }.getOrDefault(false to null)
    }
}
