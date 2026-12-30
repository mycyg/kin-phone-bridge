package dev.kinbridge.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

data class BleConnectionStatus(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val message: String = "未连接",
    val probeLines: List<String> = emptyList(),
)

/**
 * Resilient BLE GATT controller for FUNF 啵啵贝 / 啵啵贝 Pro (SOSEXY).
 *
 * Implements the battle-tested patterns from succhia:
 * - Cached MAC fast reconnect + name/service scan fallback
 * - Serialized 30ms inter-frame write pump with per-channel coalescing
 * - 3-strike Zombie GATT killer (forces disconnect & reconnect without clearing saved MAC)
 * - 10-second keepalive frame re-send to prevent ~60s chipset idle disconnect
 * - GATT service/characteristic & 0xEE02 notify hex probe feed for hardware verification
 */
class BleToyController(
    private val context: Context,
    private val adapter: BluetoothAdapter?,
    private val scope: CoroutineScope,
    private val protocol: ToyProtocol = SosexyProtocol,
    private val onDeviceBound: (mac: String, name: String) -> Unit = { _, _ -> },
    private val onDiag: (String, String) -> Unit = { _, _ -> },
) {
    private val _status = MutableStateFlow(BleConnectionStatus())
    val status: StateFlow<BleConnectionStatus> = _status.asStateFlow()

    private val pump = Channel<Unit>(Channel.CONFLATED)
    private val outputs = BleOutputQueue(protocol) { pump.trySend(Unit) }
    private val writeMutex = Mutex()

    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var writeChar: BluetoothGattCharacteristic? = null
    @Volatile private var writeWithResponse: Boolean = true
    @Volatile private var pendingWriteAck: CompletableDeferred<Int>? = null
    @Volatile private var wantConnected: Boolean = false
    @Volatile private var targetMac: String? = null
    @Volatile private var scanning: Boolean = false
    @Volatile private var failStreak: Int = 0
    @Volatile private var lastWriteAtMs: Long = 0L

    private var watchdogJob: Job? = null
    private var keepaliveJob: Job? = null

    private fun appendProbe(line: String) {
        val cur = _status.value.probeLines
        _status.value = _status.value.copy(probeLines = (cur + line).takeLast(40))
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (!wantConnected || gatt != null) return
            val dev = result.device ?: return
            val advName = result.scanRecord?.deviceName ?: dev.name
            val hasSvc = result.scanRecord?.serviceUuids?.any {
                it.uuid.toString().equals(protocol.serviceUuid, ignoreCase = true)
            } == true
            if (!protocol.matchesDeviceName(advName) && !hasSvc) return

            stopScanInternal()
            val name = advName ?: "SOSEXY"
            targetMac = dev.address
            onDeviceBound(dev.address, name)
            appendProbe("SCAN hit: $name (${dev.address}) rssi=${result.rssi}")
            onDiag("ble_found", "$name (${dev.address})")
            connectDeviceInternal(dev)
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(g: BluetoothGatt, statusCode: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && statusCode == BluetoothGatt.GATT_SUCCESS) {
                val name = g.device?.name ?: _status.value.deviceName ?: "SOSEXY"
                val addr = g.device?.address
                appendProbe("GATT connected: $name ($addr)")
                _status.value = _status.value.copy(
                    connecting = true,
                    deviceName = name,
                    deviceAddress = addr,
                    message = "已连上蓝牙，正在发现服务...",
                )
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                pendingWriteAck?.complete(-1)
                pendingWriteAck = null
                writeChar = null
                if (gatt === g) {
                    runCatching { g.close() }
                    gatt = null
                }
                appendProbe("GATT disconnected (status=$statusCode)")
                onDiag("ble_disconnected", "status=$statusCode")
                _status.value = _status.value.copy(
                    connected = false,
                    connecting = false,
                    message = if (wantConnected) "蓝牙断开，等待自动重连..." else "已断开",
                )
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(g: BluetoothGatt, statusCode: Int) {
            if (statusCode != BluetoothGatt.GATT_SUCCESS) {
                appendProbe("discoverServices failed: $statusCode")
                forceKillGatt("discover_fail_$statusCode")
                return
            }
            for (svc in g.services) {
                val chars = svc.characteristics.joinToString(",") { it.uuid.toString().substring(4, 8) }
                appendProbe("SVC ${svc.uuid.toString().substring(4, 8)}: [$chars]")
            }
            val svc = g.getService(UUID.fromString(protocol.serviceUuid))
            val chW = svc?.getCharacteristic(UUID.fromString(protocol.writeCharUuid))
            if (svc == null || chW == null) {
                appendProbe("ERROR: missing EE01/EE03 service or char!")
                onDiag("ble_missing_char", protocol.writeCharUuid)
                forceKillGatt("missing_char")
                return
            }
            val props = chW.properties
            writeWithResponse = (props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
            writeChar = chW
            failStreak = 0
            appendProbe("READY EE03 writeWithResp=$writeWithResponse props=0x${props.toString(16)}")

            // Safely subscribe to EE02 notifications (never touch 0xAE00 OTA!)
            val chN = svc.getCharacteristic(UUID.fromString(protocol.notifyCharUuid))
            if (chN != null) {
                runCatching {
                    g.setCharacteristicNotification(chN, true)
                    val cccd = chN.getDescriptor(UUID.fromString(SosexyProtocol.CCCD_UUID))
                    if (cccd != null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                        } else {
                            @Suppress("DEPRECATION")
                            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            @Suppress("DEPRECATION")
                            g.writeDescriptor(cccd)
                        }
                    }
                }
            }

            _status.value = _status.value.copy(
                connected = true,
                connecting = false,
                message = "已连接 ${_status.value.deviceName ?: "啵啵贝 Pro"}",
            )
            onDiag("ble_ready", _status.value.deviceName ?: "SOSEXY")

            // Flush current desired state right after reconnect
            outputs.flushTargets()
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            statusCode: Int,
        ) {
            pendingWriteAck?.complete(statusCode)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (characteristic.uuid.toString().equals(protocol.notifyCharUuid, ignoreCase = true)) {
                appendProbe("NOTIFY EE02: ${value.toHex()}")
            }
        }

        @Deprecated("Deprecated in Android 13")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (characteristic.uuid.toString().equals(protocol.notifyCharUuid, ignoreCase = true)) {
                @Suppress("DEPRECATION")
                val bytes = characteristic.value ?: return
                appendProbe("NOTIFY EE02: ${bytes.toHex()}")
            }
        }
    }

    fun start(savedMac: String?) {
        wantConnected = true
        if (!savedMac.isNullOrBlank()) targetMac = savedMac
        startLoops()
        attemptConnect()
    }

    fun stop(sendZeroFirst: Boolean = true) {
        wantConnected = false
        watchdogJob?.cancel()
        keepaliveJob?.cancel()
        stopScanInternal()
        if (sendZeroFirst && writeChar != null && gatt != null) {
            scope.launch {
                zeroAllNow()
                delay(120)
                closeGattInternal()
            }
        } else {
            closeGattInternal()
        }
        _status.value = _status.value.copy(connected = false, connecting = false, message = "已关闭")
    }

    fun setChannelIntensity(channel: ToyChannel, intensity: Int, caps: ChannelCaps) =
        outputs.setChannelIntensity(channel, intensity, caps)

    fun reclampActiveOutputs(caps: ChannelCaps) = outputs.reclampActiveOutputs(caps)

    suspend fun zeroAllNow() {
        outputs.zeroAll()
        drainPendingWrites()
    }

    fun triggerManualScan() {
        targetMac = null
        closeGattInternal()
        if (wantConnected) {
            startScanInternal()
        }
    }

    private fun startLoops() {
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            while (isActive && wantConnected) {
                delay(3500)
                if (wantConnected && gatt == null && !scanning) {
                    attemptConnect()
                }
            }
        }
        keepaliveJob?.cancel()
        keepaliveJob = scope.launch {
            while (isActive && wantConnected) {
                delay(10_000)
                if (writeChar != null && gatt != null && (System.currentTimeMillis() - lastWriteAtMs) >= 9_500L) {
                    outputs.flushTargets()
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun attemptConnect() {
        val bt = adapter
        if (bt == null || !bt.isEnabled) {
            _status.value = _status.value.copy(connected = false, connecting = false, message = "手机蓝牙未开启")
            return
        }
        val mac = targetMac
        if (!mac.isNullOrBlank()) {
            val remote = runCatching { bt.getRemoteDevice(mac) }.getOrNull()
            if (remote != null) {
                _status.value = _status.value.copy(connecting = true, message = "正在直连上次设备...")
                connectDeviceInternal(remote)
                return
            }
        }
        startScanInternal()
    }

    @SuppressLint("MissingPermission")
    private fun startScanInternal() {
        val scanner = adapter?.bluetoothLeScanner ?: return
        if (scanning || !wantConnected) return
        _status.value = _status.value.copy(connecting = true, message = "正在扫描啵啵贝 Pro...")
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        runCatching {
            scanning = true
            scanner.startScan(null, settings, scanCallback)
            scope.launch {
                delay(12_000)
                if (scanning && gatt == null) {
                    stopScanInternal()
                    _status.value = _status.value.copy(connecting = false, message = "未发现啵啵贝 Pro，3 秒后重试...")
                }
            }
        }.onFailure {
            scanning = false
            _status.value = _status.value.copy(connecting = false, message = "蓝牙扫描失败：${it.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScanInternal() {
        if (!scanning) return
        scanning = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
    }

    @SuppressLint("MissingPermission")
    private fun connectDeviceInternal(device: BluetoothDevice) {
        if (gatt != null) return
        runCatching {
            gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        }.onFailure {
            gatt = null
            _status.value = _status.value.copy(connecting = false, message = "连接发起失败：${it.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun closeGattInternal() {
        pendingWriteAck?.complete(-1)
        pendingWriteAck = null
        writeChar = null
        gatt?.let { g ->
            runCatching { g.disconnect() }
            runCatching { g.close() }
        }
        gatt = null
    }

    private fun forceKillGatt(reason: String) {
        onDiag("zombie_kill", reason)
        appendProbe("ZOMBIE KILL: $reason")
        failStreak = 0
        closeGattInternal()
    }

    init {
        scope.launch {
            for (signal in pump) drainPendingWrites()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun drainPendingWrites() {
        writeMutex.withLock {
            while (true) {
                val g = gatt ?: break
                val chW = writeChar ?: break
                val ack = CompletableDeferred<Int>()
                val (channel, intensity) = outputs.dispatchNext { frame ->
                    pendingWriteAck = ack
                    if (!startWrite(g, chW, frame)) ack.complete(-1)
                } ?: break
                val ok = withTimeoutOrNull(1500L) { ack.await() } == BluetoothGatt.GATT_SUCCESS
                pendingWriteAck = null
                if (ok) {
                    lastWriteAtMs = System.currentTimeMillis()
                    failStreak = 0
                } else {
                    failStreak += 1
                    onDiag("ble_write_fail", "${channel.wireKey}=$intensity streak=$failStreak")
                    if (failStreak >= 3) {
                        forceKillGatt("write_fail_streak_3")
                        break
                    }
                }
                delay(30) // 30ms inter-frame pacing for chipset stability
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startWrite(
        g: BluetoothGatt,
        chW: BluetoothGattCharacteristic,
        frame: ByteArray,
    ): Boolean {
        val writeType = if (writeWithResponse) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(chW, frame, writeType) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                chW.writeType = writeType
                @Suppress("DEPRECATION")
                chW.value = frame
                @Suppress("DEPRECATION")
                g.writeCharacteristic(chW)
            }
        }.getOrDefault(false)
    }

    private fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it) }
}

/** Serialize cap changes with the actual GATT submission, never with the asynchronous ACK. */
internal class BleOutputQueue(private val protocol: ToyProtocol, private val triggerPump: () -> Unit) {
    private val lastTarget = ToyChannel.entries.associateWith { 0 }.toMutableMap()
    private val pendingWrites = linkedMapOf<ToyChannel, Int>()
    private var activeCaps = ChannelCaps()

    @Synchronized
    fun setChannelIntensity(channel: ToyChannel, intensity: Int, caps: ChannelCaps) {
        if (caps != activeCaps) applyCaps(caps)
        val value = SosexyProtocol.clampIntensity(channel, intensity, activeCaps)
        lastTarget[channel] = value
        pendingWrites[channel] = value
        triggerPump()
    }

    @Synchronized
    fun reclampActiveOutputs(caps: ChannelCaps) {
        applyCaps(caps)
        if (pendingWrites.isNotEmpty()) triggerPump()
    }

    private fun applyCaps(caps: ChannelCaps) {
        activeCaps = caps
        for (ch in ToyChannel.entries) {
            val previous = lastTarget.getValue(ch)
            val target = SosexyProtocol.clampIntensity(ch, previous, caps)
            lastTarget[ch] = target
            val queued = pendingWrites[ch]
            if (queued != null) pendingWrites[ch] = SosexyProtocol.clampIntensity(ch, queued, caps)
            if (previous > target) pendingWrites[ch] = target
        }
    }

    @Synchronized
    fun flushTargets() {
        for ((ch, target) in lastTarget) {
            pendingWrites[ch] = SosexyProtocol.clampIntensity(ch, target, activeCaps)
        }
        triggerPump()
    }

    @Synchronized
    fun zeroAll() {
        for (ch in ToyChannel.entries) {
            lastTarget[ch] = 0
            pendingWrites[ch] = 0
        }
    }

    @Synchronized
    fun dispatchNext(write: (ByteArray) -> Unit): Pair<ToyChannel, Int>? {
        val ch = pendingWrites.keys.firstOrNull() ?: return null
        val value = SosexyProtocol.clampIntensity(ch, pendingWrites.remove(ch)!!, activeCaps)
        write(protocol.buildFrame(ch, value))
        return ch to value
    }
}
