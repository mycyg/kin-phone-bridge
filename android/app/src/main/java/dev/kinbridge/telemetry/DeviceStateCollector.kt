package dev.kinbridge.telemetry

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import dev.kinbridge.network.DeviceStateDto

internal data class AudioOutputDevice(
    val type: Int,
    val productName: CharSequence? = null,
)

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
        val (btConnected, btName) = detectBtAudio(am, includeBtAudioName)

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

    private fun detectBtAudio(audioManager: AudioManager, includeName: Boolean): Pair<Boolean, String?> {
        return runCatching {
            val outputs = audioManager
                .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .map { device ->
                    AudioOutputDevice(
                        type = device.type,
                        productName = device.productName,
                    )
                }
            resolveConnectedBtAudio(
                outputs = outputs,
                includeName = includeName,
                sdkInt = Build.VERSION.SDK_INT,
            )
        }.getOrDefault(false to null)
    }

    /**
     * Pure resolver for currently connected Bluetooth playback/headset audio outputs.
     *
     * Intentionally excludes [AudioDeviceInfo.TYPE_BLUETOOTH_SCO] (occupied by smartwatches/bands
     * over HFP call routing) and never guesses names from bonded/paired devices or BLE GATT.
     */
    internal fun resolveConnectedBtAudio(
        outputs: List<AudioOutputDevice>,
        includeName: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Pair<Boolean, String?> {
        val selected = outputs
            .mapNotNull { device ->
                val priority = btAudioPriority(device.type, sdkInt) ?: return@mapNotNull null
                val name = device.productName?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                Triple(priority, name == null, name)
            }
            .minWithOrNull(compareBy<Triple<Int, Boolean, String?>>({ it.first }, { it.second }))
            ?: return false to null

        return true to if (includeName) selected.third else null
    }

    @SuppressLint("InlinedApi")
    private fun btAudioPriority(type: Int, sdkInt: Int): Int? {
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return null
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return 0
        if (sdkInt >= Build.VERSION_CODES.S) {
            return when (type) {
                AudioDeviceInfo.TYPE_BLE_HEADSET -> 1
                AudioDeviceInfo.TYPE_BLE_SPEAKER -> 2
                AudioDeviceInfo.TYPE_HEARING_AID -> 3
                else -> null
            }
        }
        return null
    }
}
