package dev.kinbridge.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Optional concurrent BLE GATT subscriber for Xiaomi Watch S5 standard Heart Rate Broadcast (0x180D / 0x2A37).
 * Runs alongside BleToyController without interfering with Mi Fitness or the toy connection.
 */
class HeartRateBroadcastClient(
    private val context: Context,
    private val adapter: BluetoothAdapter?,
    private val onDiag: (String, String) -> Unit = { _, _ -> },
) {
    private fun sampled(bpm: Int) {
        latest = bpm to java.time.Instant.now()
        _liveHrBpm.value = bpm
    }

    private val _liveHrBpm = MutableStateFlow<Int?>(null)
    val liveHrBpm: StateFlow<Int?> = _liveHrBpm.asStateFlow()

    private val _connectedName = MutableStateFlow<String?>(null)
    val connectedName: StateFlow<String?> = _connectedName.asStateFlow()

    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var scanning = false
    @Volatile private var active = false

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (!active || gatt != null) return
            stopScanInternal()
            val dev = result.device ?: return
            onDiag("hr_found", dev.name ?: dev.address)
            connectDevice(dev)
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                _connectedName.value = g.device?.name ?: "Watch HR"
                onDiag("hr_connected", _connectedName.value.orEmpty())
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                _liveHrBpm.value = null
                _connectedName.value = null
                if (gatt === g) {
                    runCatching { g.close() }
                    gatt = null
                }
                if (active) startScanInternal()
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return
            val svc = g.getService(HR_SERVICE_UUID) ?: return
            val ch = svc.getCharacteristic(HR_MEASUREMENT_UUID) ?: return
            g.setCharacteristicNotification(ch, true)
            val cccd = ch.getDescriptor(CCCD_UUID) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } else {
                @Suppress("DEPRECATION")
                cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                g.writeDescriptor(cccd)
            }
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (characteristic.uuid == HR_MEASUREMENT_UUID) {
                parseHeartRateMeasurement(value)?.let(::sampled)
            }
        }

        @Deprecated("Deprecated in Android 13")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (characteristic.uuid == HR_MEASUREMENT_UUID) {
                @Suppress("DEPRECATION")
                val bytes = characteristic.value ?: return
                parseHeartRateMeasurement(bytes)?.let(::sampled)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (active) return
        active = true
        startScanInternal()
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        active = false
        stopScanInternal()
        gatt?.let { g ->
            runCatching { g.disconnect() }
            runCatching { g.close() }
        }
        gatt = null
        _liveHrBpm.value = null
        _connectedName.value = null
    }

    @SuppressLint("MissingPermission")
    private fun startScanInternal() {
        val scanner = adapter?.bluetoothLeScanner ?: return
        if (scanning || !active) return
        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(HR_SERVICE_UUID))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .build()
        runCatching {
            scanning = true
            scanner.startScan(listOf(filter), settings, scanCallback)
        }.onFailure { scanning = false }
    }

    @SuppressLint("MissingPermission")
    private fun stopScanInternal() {
        if (!scanning) return
        scanning = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
    }

    @SuppressLint("MissingPermission")
    private fun connectDevice(device: BluetoothDevice) {
        runCatching {
            gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        }
    }

    companion object {
        @Volatile internal var latest: Pair<Int, java.time.Instant>? = null
        val HR_SERVICE_UUID: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
        val HR_MEASUREMENT_UUID: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        /** Parse standard Bluetooth SIG 0x2A37 Heart Rate Measurement payload (8-bit or 16-bit). */
        fun parseHeartRateMeasurement(bytes: ByteArray): Int? {
            if (bytes.size < 2) return null
            val flags = bytes[0].toInt() and 0xFF
            val isUint16 = (flags and 0x01) != 0
            val bpm = if (isUint16) {
                if (bytes.size < 3) return null
                (bytes[1].toInt() and 0xFF) or ((bytes[2].toInt() and 0xFF) shl 8)
            } else {
                bytes[1].toInt() and 0xFF
            }
            return bpm.takeIf { it in 25..240 }
        }
    }
}
