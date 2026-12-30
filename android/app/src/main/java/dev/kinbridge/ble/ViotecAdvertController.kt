package dev.kinbridge.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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

/**
 * Non-connectable BLE advertisement controller for VIOTEC V217 / Lotye (洛蒂).
 *
 * Runs inside CompanionForegroundService (FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) so
 * BLE advertisements keep working reliably under screen-off / background app switching.
 *
 * Matches the HCI-verified official app settings:
 * - ADVERTISE_MODE_LOW_LATENCY, ADVERTISE_TX_POWER_HIGH, connectable = false
 * - Single 128-bit service UUID, includeDeviceName = false, includeTxPowerLevel = false
 * - Serialized Mutex pump with coalescing for rapid slider/mode updates and guaranteed 2-step stop
 */
class ViotecAdvertController private constructor(
    private val context: Context?,
    private val adapter: BluetoothAdapter?,
    private val scope: CoroutineScope,
    private val onDiag: (String, String) -> Unit,
    private val advertise: (suspend (ByteArray, Int) -> Boolean)?,
    private val stopAdvertising: (() -> Unit)?,
) {
    constructor(
        context: Context,
        adapter: BluetoothAdapter?,
        scope: CoroutineScope,
        onDiag: (String, String) -> Unit = { _, _ -> },
    ) : this(context, adapter, scope, onDiag, null, null)

    internal constructor(
        scope: CoroutineScope,
        advertise: suspend (ByteArray, Int) -> Boolean,
        stopAdvertising: () -> Unit,
    ) : this(null, null, scope, { _, _ -> }, advertise, stopAdvertising)

    private data class QueuedCommand(
        val state: ViotecStateDto,
        val payload: ByteArray,
        val durationMs: Int,
        val label: String,
    )

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val _status = MutableStateFlow(BleConnectionStatus(message = "未开启广播"))
    val status: StateFlow<BleConnectionStatus> = _status.asStateFlow()

    private val advMutex = Mutex()
    @Volatile private var pendingCommand: QueuedCommand? = null

    @Volatile private var currentCallback: AdvertiseCallback? = null
    @Volatile private var wantActive: Boolean = false

    private var watchdogJob: Job? = null
    private var pumpJob: Job? = null

    private fun appendProbe(line: String) {
        val cur = _status.value.probeLines
        _status.value = _status.value.copy(probeLines = (cur + line).takeLast(40))
    }

    private fun hasAdvertisePermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(
            context ?: return false,
            Manifest.permission.BLUETOOTH_ADVERTISE,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun currentAdvertiser(): BluetoothLeAdvertiser? {
        val bt = adapter ?: return null
        if (!bt.isEnabled) return null
        if (!hasAdvertisePermission()) return null
        return bt.bluetoothLeAdvertiser
    }

    private fun refreshAvailability(): Boolean {
        val bt = adapter
        if (bt == null) {
            _status.value = _status.value.copy(
                connected = false,
                connecting = false,
                deviceName = ToyType.VIOTEC_V217.shortName,
                message = "设备不支持蓝牙",
            )
            return false
        }
        if (!bt.isEnabled) {
            _status.value = _status.value.copy(
                connected = false,
                connecting = false,
                deviceName = ToyType.VIOTEC_V217.shortName,
                message = "手机蓝牙未开启",
            )
            return false
        }
        if (!hasAdvertisePermission()) {
            _status.value = _status.value.copy(
                connected = false,
                connecting = false,
                deviceName = ToyType.VIOTEC_V217.shortName,
                message = "缺少「附近蓝牙广播 (BLUETOOTH_ADVERTISE)」权限",
            )
            return false
        }
        val adv = bt.bluetoothLeAdvertiser
        if (adv == null) {
            _status.value = _status.value.copy(
                connected = false,
                connecting = false,
                deviceName = ToyType.VIOTEC_V217.shortName,
                message = "当前设备不支持 BLE 外设广播",
            )
            return false
        }
        if (!_status.value.connected) {
            appendProbe("VIOTEC ADV READY (non-connectable 128-bit UUID)")
            onDiag("viotec_ready", "BLE advertiser available")
        }
        _status.value = _status.value.copy(
            connected = true,
            connecting = false,
            deviceName = "VIOTEC V217 (广播)",
            message = "蓝牙广播就绪（VIOTEC V217 · 非连接）",
        )
        return true
    }

    fun start() {
        wantActive = true
        refreshAvailability()
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            while (isActive && wantActive) {
                delay(4000)
                if (wantActive) refreshAvailability()
            }
        }
    }

    fun stop(sendStopFramesFirst: Boolean = true) {
        wantActive = false
        watchdogJob?.cancel()
        cancelPending()
        if (sendStopFramesFirst && currentAdvertiser() != null) {
            scope.launch {
                stopAllNow()
                stopAdvertisingOnMain()
            }
        } else {
            stopAdvertisingOnMain()
        }
        _status.value = _status.value.copy(
            connected = false,
            connecting = false,
            message = "已关闭",
        )
    }

    fun recheckAvailability() {
        if (wantActive) refreshAvailability()
    }

    /** Enqueue a mode+gear broadcast (verified on V217: e.g. mode=1, gear=1 -> 2000ms). */
    fun enqueueMode(
        mode: Int,
        mode1: Int = 0,
        gear: Int = 1,
        durationMs: Int? = null,
        immediate: Boolean = false,
    ) {
        val safeMode = mode.coerceIn(0, 9)
        val safeMode1 = mode1.coerceIn(0, 9)
        val safeGear = gear.coerceIn(1, 5)
        val dur = ViotecProtocol.clampDurationMs(durationMs, ViotecProtocol.DEFAULT_MODE_DURATION_MS)
        val payload = ViotecProtocol.buildModePayload(mode = safeMode, mode1 = safeMode1, gear = safeGear)
        val state = ViotecStateDto(
            kind = if (safeMode == 0 && safeMode1 == 0) "stop" else "mode",
            mode = safeMode,
            mode1 = safeMode1,
            gear = safeGear,
            strength = 0,
            durationMs = dur,
        )
        val label = if (safeMode1 > 0) "mode=$safeMode/$safeMode1 gear=$safeGear" else "mode=$safeMode gear=$safeGear"
        submit(QueuedCommand(state, payload, dur, label), immediate)
    }

    /** Enqueue a strength (slider 0..255) broadcast (default 1000ms). */
    fun enqueueStrength(
        strength: Int,
        durationMs: Int? = null,
        immediate: Boolean = false,
    ) {
        val safeStrength = strength.coerceIn(0, 255)
        val dur = ViotecProtocol.clampDurationMs(durationMs, ViotecProtocol.DEFAULT_STRENGTH_DURATION_MS)
        val payload = ViotecProtocol.buildStrengthPayload(strength = safeStrength)
        val state = ViotecStateDto(
            kind = if (safeStrength == 0) "stop" else "strength",
            mode = 0,
            mode1 = 0,
            gear = 1,
            strength = safeStrength,
            durationMs = dur,
        )
        submit(QueuedCommand(state, payload, dur, "strength=$safeStrength"), immediate)
    }

    /**
     * Hardware-verified 2-step V217 stop sequence:
     * 1. Broadcast mode=0, mode1=0, gear=1 for 2000ms
     * 2. Broadcast strength=0 for 1000ms
     *
     * Because V217 latches its running state, stopping advertising is NOT enough;
     * both stop frames must be broadcast so the toy reliably halts.
     */
    suspend fun stopAllNow() {
        cancelPending()
        advMutex.withLock {
            suspend fun send(frame: ByteArray, duration: Int, label: String): Boolean {
                val ok = try {
                    advertisePayloadOnce(frame, duration, label)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onDiag("viotec_adv_fail", "$label: ${e.message}")
                    false
                }
                if (ok) delay(duration + 150L)
                return ok
            }
            val modeSent = send(ViotecProtocol.stopModePayload(), ViotecProtocol.DEFAULT_MODE_DURATION_MS, "STOP-mode")
            val strengthSent = send(ViotecProtocol.stopStrengthPayload(), ViotecProtocol.DEFAULT_STRENGTH_DURATION_MS, "STOP-strength")
            stopAdvertisingOnMain()
            if (wantActive) {
                _status.value = _status.value.copy(
                    message = if (modeSent && strengthSent) "已发送双停止帧（VIOTEC V217 待机）"
                        else "停止帧未全部发出，请检查设备",
                )
            }
        }
    }

    @Synchronized
    private fun cancelPending() {
        pendingCommand = null
        pumpJob?.cancel()
    }

    @Synchronized
    private fun submit(command: QueuedCommand, immediate: Boolean) {
        pendingCommand = command
        if (immediate) pumpJob?.cancel()
        if (pumpJob?.isActive == true) return
        pumpJob = scope.launch { drainPendingCommands() }
    }

    @Synchronized
    private fun takeNext(): QueuedCommand? {
        val command = pendingCommand
        pendingCommand = null
        if (command == null) pumpJob = null
        return command
    }

    private suspend fun drainPendingCommands() {
        advMutex.withLock {
            while (true) {
                val cmd = takeNext() ?: break
                val ok = advertisePayloadOnce(cmd.payload, cmd.durationMs, cmd.label)
                if (ok) {
                    if (wantActive) {
                        _status.value = _status.value.copy(
                            connected = true,
                            message = "已广播 ${cmd.state.summaryCn()} (${cmd.durationMs}ms)",
                        )
                    }
                    // Allow broadcast to run; wake early (after >= 400ms) if a newer command arrives
                    val minHoldMs = minOf(cmd.durationMs.toLong(), 450L)
                    delay(minHoldMs)
                    var remaining = cmd.durationMs + 100L - minHoldMs
                    while (remaining > 0 && pendingCommand == null) {
                        delay(minOf(100L, remaining))
                        remaining -= 100
                    }
                } else {
                    refreshAvailability()
                    delay(300)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun advertisePayloadOnce(
        payload: ByteArray,
        durationMs: Int,
        label: String,
    ): Boolean {
        advertise?.let { return it(payload, durationMs) }
        val adv = currentAdvertiser()
        if (adv == null) {
            appendProbe("ADV SKIP ($label): advertiser unavailable")
            onDiag("viotec_adv_skip", "unavailable ($label)")
            return false
        }
        val uuidStr = ViotecProtocol.serviceUuidStringFromPayload(payload)
        val uuid = UUID.fromString(uuidStr)
        val hex = ViotecProtocol.payloadToHex(payload)
        val safeDuration = durationMs.coerceIn(ViotecProtocol.MIN_DURATION_MS, ViotecProtocol.MAX_DURATION_MS)
        val started = CompletableDeferred<Result<Unit>>()

        mainHandler.post {
            runCatching {
                stopAdvertisingImmediate(adv)
                val settings = AdvertiseSettings.Builder()
                    .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                    .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                    .setConnectable(false)
                    .setTimeout(safeDuration)
                    .build()
                val data = AdvertiseData.Builder()
                    .setIncludeDeviceName(false)
                    .setIncludeTxPowerLevel(false)
                    .addServiceUuid(ParcelUuid(uuid))
                    .build()
                val cb = object : AdvertiseCallback() {
                    override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
                        started.complete(Result.success(Unit))
                    }

                    override fun onStartFailure(errorCode: Int) {
                        if (currentCallback === this) currentCallback = null
                        started.complete(Result.failure(IllegalStateException("errorCode=$errorCode")))
                    }
                }
                currentCallback = cb
                adv.startAdvertising(settings, data, cb)
            }.onFailure { err ->
                started.complete(Result.failure(err))
            }
        }

        val outcome = withTimeoutOrNull(3000L) { started.await() }
        return when {
            outcome == null -> {
                appendProbe("ADV TIMEOUT [$label] $uuidStr")
                onDiag("viotec_adv_timeout", "$label $uuidStr")
                false
            }
            outcome.isSuccess -> {
                appendProbe("ADV OK [$label] ${safeDuration}ms | $hex | $uuidStr")
                onDiag("viotec_adv_ok", "$label ${safeDuration}ms")
                true
            }
            else -> {
                val reason = outcome.exceptionOrNull()?.message ?: "unknown"
                appendProbe("ADV FAIL [$label] $reason | $uuidStr")
                onDiag("viotec_adv_fail", "$label: $reason")
                false
            }
        }
    }

    private fun stopAdvertisingOnMain() {
        stopAdvertising?.let { return it() }
        mainHandler.post {
            val adv = currentAdvertiser() ?: adapter?.bluetoothLeAdvertiser
            if (adv != null) {
                stopAdvertisingImmediate(adv)
            } else {
                currentCallback = null
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopAdvertisingImmediate(adv: BluetoothLeAdvertiser) {
        val cb = currentCallback ?: return
        currentCallback = null
        runCatching { adv.stopAdvertising(cb) }
    }
}
