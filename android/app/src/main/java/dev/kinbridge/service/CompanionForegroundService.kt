package dev.kinbridge.service

import dev.kinbridge.R
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.kinbridge.BuildConfig
import dev.kinbridge.ble.BleToyController
import dev.kinbridge.ble.ChannelCaps
import dev.kinbridge.ble.HeartRateBroadcastClient
import dev.kinbridge.ble.PatternEngine
import dev.kinbridge.ble.PatternSpec
import dev.kinbridge.ble.SosexyProtocol
import dev.kinbridge.ble.ToyChannel
import dev.kinbridge.ble.ToyType
import dev.kinbridge.ble.ViotecAdvertController
import dev.kinbridge.ble.ViotecProtocol
import dev.kinbridge.ble.ViotecStateDto
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.network.BridgeClient
import dev.kinbridge.network.ToyManualDeltaDto
import dev.kinbridge.network.ToyPollResponseDto
import dev.kinbridge.network.ToySessionStartDto
import dev.kinbridge.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * On-demand Android Foreground Service for active BLE toy play (NOT running 24/7!).
 *
 * Supports:
 * - FUNF 啵啵贝 / 啵啵贝 Pro (SOSEXY) via BLE GATT (BleToyController)
 * - VIOTEC V217 / Lotye (洛蒂) via non-connectable 128-bit UUID BLE advertising (ViotecAdvertController)
 * - Optional Watch S5 0x180D HR broadcast
 * - 20s HTTP long-poll to VPS with ConnectivityManager instant Wi-Fi<->5G recovery
 * - Local waveform engine (250ms for GATT, 1200ms advertiser-safe for VIOTEC)
 * - 10s command TTL, 25s dead-man safety ramp-down/stop, local safety caps, human-always-wins override
 * - Permanent notification bar 1-tap Emergency STOP and Close actions
 */
class CompanionForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var prefs: AppPrefs
    private lateinit var bridgeClient: BridgeClient
    private lateinit var bleController: BleToyController
    private lateinit var viotecController: ViotecAdvertController
    private var hrClient: HeartRateBroadcastClient? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private var pollJob: Job? = null
    private var patternJob: Job? = null
    private var deadManJob: Job? = null
    private var pushDeltaJob: Job? = null

    private val patternStartMs = ConcurrentHashMap<ToyChannel, Long>()
    private val dirtyIntensities = ConcurrentHashMap.newKeySet<ToyChannel>()
    private val dirtyPatterns = ConcurrentHashMap.newKeySet<ToyChannel>()

    @Volatile private var activeToyType: ToyType = ToyType.SOSEXY
    @Volatile private var dirtyViotec: Boolean = false
    @Volatile private var lastServerContactMs: Long = 0L
    @Volatile private var lastRev: Int? = null
    @Volatile private var serverTimeOffsetSec: Double = 0.0
    @Volatile private var deadManTriggered: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = AppPrefs(this)
        activeToyType = prefs.toyType
        bridgeClient = BridgeClient(prefs)
        val btAdapter = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

        bleController = BleToyController(
            context = this,
            adapter = btAdapter,
            scope = serviceScope,
            onDeviceBound = { mac, name ->
                prefs.savedToyMac = mac
                prefs.savedToyName = name
            },
            onDiag = { ev, detail ->
                CompanionStateHolder.log("BLE $ev: $detail")
                serviceScope.launch { bridgeClient.sendDiag(ev, detail) }
            },
        )

        viotecController = ViotecAdvertController(
            context = this,
            adapter = btAdapter,
            scope = serviceScope,
            onDiag = { ev, detail ->
                CompanionStateHolder.log("VIOTEC $ev: $detail")
                serviceScope.launch { bridgeClient.sendDiag(ev, detail) }
            },
        )

        if (prefs.enableWatchLiveHr) {
            hrClient = HeartRateBroadcastClient(
                context = this,
                adapter = btAdapter,
                onDiag = { ev, detail -> CompanionStateHolder.log("HR $ev: $detail") },
            )
        }

        ensureNotificationChannel()
        observeFlows()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                shutdownCleanly("user_close")
                return START_NOT_STICKY
            }
            ACTION_EMERGENCY_STOP -> {
                emergencyStopAll("notification_stop")
                return START_STICKY
            }
            ACTION_MANUAL_SET -> {
                val ch = intent.getStringExtra(EXTRA_CHANNEL)?.let { ToyChannel.fromWire(it) }
                val value = intent.getIntExtra(EXTRA_INTENSITY, 0)
                if (ch != null) applyManualIntensity(ch, value)
                return START_STICKY
            }
            ACTION_MANUAL_PATTERN -> {
                val ch = intent.getStringExtra(EXTRA_CHANNEL)?.let { ToyChannel.fromWire(it) }
                val type = intent.getStringExtra(EXTRA_PATTERN_TYPE) ?: "off"
                if (ch != null) applyManualPattern(ch, type)
                return START_STICKY
            }
            ACTION_VIOTEC_MODE -> {
                val mode = intent.getIntExtra(EXTRA_VIOTEC_MODE, 0)
                val mode1 = intent.getIntExtra(EXTRA_VIOTEC_MODE1, 0)
                val gear = intent.getIntExtra(EXTRA_VIOTEC_GEAR, 1)
                applyManualViotecMode(mode, mode1, gear)
                return START_STICKY
            }
            ACTION_VIOTEC_STRENGTH -> {
                val strength = intent.getIntExtra(EXTRA_VIOTEC_STRENGTH, 0)
                applyManualViotecStrength(strength)
                return START_STICKY
            }
            ACTION_UPDATE_CAPS -> {
                val caps = currentCaps()
                CompanionStateHolder.update { it.copy(caps = caps) }
                serviceScope.launch {
                    bridgeClient.pushManualDelta(
                        ToyManualDeltaDto(
                            toyType = activeToyType.wireKey,
                            caps = caps,
                            reason = "caps_update",
                        )
                    )
                }
                return START_STICKY
            }
            ACTION_RESCAN_BLE -> {
                when (activeToyType) {
                    ToyType.SOSEXY -> bleController.triggerManualScan()
                    ToyType.VIOTEC_V217 -> viotecController.recheckAvailability()
                }
                return START_STICKY
            }
            else -> {
                startCompanionSession()
                return START_STICKY
            }
        }
    }

    private fun currentCaps(): ChannelCaps = ChannelCaps(
        suck = prefs.capSuck,
        vibe = prefs.capVibe,
        ems = prefs.capEms,
    )

    private fun activeBleName(): String? = when (activeToyType) {
        ToyType.SOSEXY -> CompanionStateHolder.state.value.ble.deviceName ?: prefs.savedToyName
        ToyType.VIOTEC_V217 -> "VIOTEC V217 (广播)"
    }

    private fun startCompanionSession() {
        val selectedToy = prefs.toyType
        activeToyType = selectedToy
        val caps = currentCaps()
        val initialBle = when (selectedToy) {
            ToyType.SOSEXY -> bleController.status.value
            ToyType.VIOTEC_V217 -> viotecController.status.value
        }
        CompanionStateHolder.update {
            it.copy(
                running = true,
                toyType = selectedToy,
                ble = initialBle,
                viotec = ViotecStateDto(),
                caps = caps,
                vpsMessage = "正在建立陪伴连接...",
            )
        }
        val notif = buildNotification(CompanionStateHolder.state.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notif)
        }

        if (pollJob?.isActive == true) return
        CompanionStateHolder.log("启动陪伴模式 (${selectedToy.displayName})")
        when (selectedToy) {
            ToyType.SOSEXY -> {
                viotecController.stop(sendStopFramesFirst = false)
                bleController.start(prefs.savedToyMac)
            }
            ToyType.VIOTEC_V217 -> {
                bleController.stop(sendZeroFirst = false)
                viotecController.start()
            }
        }
        hrClient?.start()
        registerNetworkMonitor()
        startPollLoop()
        startPatternLoop()
        startDeadManLoop()
        CompanionTileService.requestUpdate(this)
    }

    private fun observeFlows() {
        serviceScope.launch {
            bleController.status.collect { ble ->
                if (activeToyType != ToyType.SOSEXY) return@collect
                val prev = CompanionStateHolder.state.value.ble.connected
                CompanionStateHolder.update { it.copy(ble = ble) }
                updateNotification()
                if (ble.connected != prev && CompanionStateHolder.state.value.running) {
                    bridgeClient.pushManualDelta(
                        ToyManualDeltaDto(
                            toyType = ToyType.SOSEXY.wireKey,
                            bleConnected = ble.connected,
                            bleName = ble.deviceName,
                            reason = if (ble.connected) "ble_connected" else "ble_disconnected",
                        )
                    )
                }
            }
        }
        serviceScope.launch {
            viotecController.status.collect { ble ->
                if (activeToyType != ToyType.VIOTEC_V217) return@collect
                val prev = CompanionStateHolder.state.value.ble.connected
                CompanionStateHolder.update { it.copy(ble = ble) }
                updateNotification()
                if (ble.connected != prev && CompanionStateHolder.state.value.running) {
                    bridgeClient.pushManualDelta(
                        ToyManualDeltaDto(
                            toyType = ToyType.VIOTEC_V217.wireKey,
                            bleConnected = ble.connected,
                            bleName = ble.deviceName,
                            reason = if (ble.connected) "viotec_adv_ready" else "viotec_adv_unavailable",
                        )
                    )
                }
            }
        }
        hrClient?.let { hr ->
            serviceScope.launch {
                hr.liveHrBpm.collect { bpm ->
                    CompanionStateHolder.update { it.copy(liveHrBpm = bpm) }
                }
            }
            serviceScope.launch {
                hr.connectedName.collect { name ->
                    CompanionStateHolder.update { it.copy(watchHrName = name) }
                }
            }
        }
    }

    private fun registerNetworkMonitor() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                CompanionStateHolder.log("网络切换/恢复，立即重连长轮询")
                bridgeClient.cancelActivePoll()
            }
        }
        networkCallback = cb
        runCatching { cm.registerNetworkCallback(NetworkRequest.Builder().build(), cb) }
    }

    private fun startPollLoop() {
        pollJob?.cancel()
        pollJob = serviceScope.launch {
            var backoffMs = 1000L
            // Initial session start handshake
            var sessionStarted = false
            while (isActive && !sessionStarted) {
                val cur = CompanionStateHolder.state.value
                val startRes = bridgeClient.startToySession(
                    ToySessionStartDto(
                        toyType = activeToyType.wireKey,
                        bleConnected = cur.ble.connected,
                        bleName = activeBleName(),
                        caps = currentCaps(),
                        deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                        appVersion = BuildConfig.VERSION_NAME,
                    )
                )
                startRes.fold(
                    onSuccess = { resp ->
                        sessionStarted = true
                        lastRev = resp.rev
                        lastServerContactMs = System.currentTimeMillis()
                        serverTimeOffsetSec = resp.serverNow - (lastServerContactMs / 1000.0)
                        deadManTriggered = false
                        backoffMs = 1000L
                        CompanionStateHolder.update {
                            it.copy(vpsConnected = true, vpsMessage = "已连接 VPS（监听中）")
                        }
                        CompanionStateHolder.log("VPS 会话就绪 rev=${resp.rev} toy=${activeToyType.wireKey}")
                        updateNotification()
                    },
                    onFailure = { err ->
                        CompanionStateHolder.update {
                            it.copy(vpsConnected = false, vpsMessage = "连接 VPS 失败：${err.message?.take(60)}")
                        }
                        CompanionStateHolder.log("VPS 握手失败，${backoffMs / 1000}s 后重试")
                        delay(backoffMs)
                        backoffMs = (backoffMs * 2).coerceAtMost(10_000L)
                    },
                )
            }

            // Long-poll loop
            while (isActive) {
                val cur = CompanionStateHolder.state.value
                try {
                    val resp = bridgeClient.pollToy(
                        sinceRev = lastRev,
                        waitSec = 20,
                        toyType = activeToyType.wireKey,
                        bleConnected = cur.ble.connected,
                        bleName = activeBleName(),
                        liveHrBpm = cur.liveHrBpm,
                    )
                    lastServerContactMs = System.currentTimeMillis()
                    serverTimeOffsetSec = resp.serverNow - (lastServerContactMs / 1000.0)
                    deadManTriggered = false
                    backoffMs = 1000L
                    if (!cur.vpsConnected) {
                        CompanionStateHolder.update {
                            it.copy(vpsConnected = true, vpsMessage = "已重连 VPS（监听中）")
                        }
                        updateNotification()
                    }
                    if (!resp.sessionActive) {
                        CompanionStateHolder.log("VPS 会话已结束，重新握手")
                        lastRev = null
                        sessionStarted = false
                        delay(500)
                        startPollLoop()
                        return@launch
                    }
                    if (lastRev != resp.rev) {
                        lastRev = resp.rev
                        applyServerSnapshot(resp)
                    }
                } catch (err: Exception) {
                    if (!isActive) break
                    CompanionStateHolder.update {
                        it.copy(vpsConnected = false, vpsMessage = "网络波动，自动重连中...")
                    }
                    updateNotification()
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(8_000L)
                }
            }
        }
    }

    private fun applyServerSnapshot(resp: ToyPollResponseDto) {
        val st = resp.state
        // Drop stale kin commands whose 10s TTL already expired
        val approxServerNow = (System.currentTimeMillis() / 1000.0) + serverTimeOffsetSec
        if (st.updatedBy == "kin" && st.expiresAt != null && approxServerNow > st.expiresAt + 1.0) {
            CompanionStateHolder.log("丢弃过期远端指令 rev=${resp.rev}")
            return
        }

        if (activeToyType == ToyType.VIOTEC_V217) {
            applyServerSnapshotViotec(resp)
            return
        }

        val caps = currentCaps()
        val cur = CompanionStateHolder.state.value
        val nextPatterns = cur.patterns.toMutableMap()

        for (ch in ToyChannel.entries) {
            if (dirtyPatterns.contains(ch)) continue // Human override wins
            val incomingPat = st.patterns[ch.wireKey]
            if (incomingPat != nextPatterns[ch]) {
                nextPatterns[ch] = incomingPat
                if (incomingPat != null) {
                    patternStartMs[ch] = System.currentTimeMillis()
                } else {
                    patternStartMs.remove(ch)
                }
            }
        }

        var nextSuck = cur.suck
        var nextVibe = cur.vibe
        var nextEms = cur.ems

        fun maybeApply(ch: ToyChannel, serverVal: Int, currentVal: Int): Int {
            if (nextPatterns[ch] != null) return currentVal
            if (dirtyIntensities.contains(ch)) return currentVal
            val clamped = SosexyProtocol.clampIntensity(ch, serverVal, caps)
            if (clamped != currentVal) {
                bleController.setChannelIntensity(ch, clamped, caps)
            }
            return clamped
        }

        nextSuck = maybeApply(ToyChannel.SUCK, st.suck, cur.suck)
        nextVibe = maybeApply(ToyChannel.VIBE, st.vibe, cur.vibe)
        nextEms = maybeApply(ToyChannel.EMS, st.ems, cur.ems)

        CompanionStateHolder.update {
            it.copy(
                suck = nextSuck,
                vibe = nextVibe,
                ems = nextEms,
                patterns = nextPatterns,
            )
        }
        updateNotification()
    }

    private fun applyServerSnapshotViotec(resp: ToyPollResponseDto) {
        val st = resp.state
        val caps = currentCaps()
        val cur = CompanionStateHolder.state.value
        val nextPatterns = cur.patterns.toMutableMap()

        if (!dirtyPatterns.contains(ToyChannel.VIBE)) {
            val incomingPat = st.patterns[ToyChannel.VIBE.wireKey]
            if (incomingPat != nextPatterns[ToyChannel.VIBE]) {
                nextPatterns[ToyChannel.VIBE] = incomingPat
                if (incomingPat != null) {
                    patternStartMs[ToyChannel.VIBE] = System.currentTimeMillis()
                } else {
                    patternStartMs.remove(ToyChannel.VIBE)
                }
            }
        }

        if (dirtyViotec || dirtyIntensities.contains(ToyChannel.VIBE)) {
            CompanionStateHolder.update { it.copy(patterns = nextPatterns) }
            updateNotification()
            return
        }

        // If a waveform is active on vibe, startPatternLoop drives V217 broadcasts at 1.2s cadence
        if (nextPatterns[ToyChannel.VIBE] != null) {
            CompanionStateHolder.update { it.copy(patterns = nextPatterns) }
            updateNotification()
            return
        }

        val incomingViotec = st.viotec
        val nextViotec: ViotecStateDto
        val nextVibe: Int
        val fromKin = st.updatedBy == "kin"

        if (incomingViotec != null) {
            when (incomingViotec.kind) {
                "mode" -> {
                    val clampedGear = ViotecProtocol.clampGear(incomingViotec.gear, caps.vibe)
                    if ((incomingViotec.mode == 0 && incomingViotec.mode1 == 0) || clampedGear == 0) {
                        nextViotec = ViotecStateDto()
                        nextVibe = 0
                        if (cur.viotec.isRunning() || fromKin) {
                            serviceScope.launch { viotecController.stopAllNow() }
                        }
                    } else {
                        nextViotec = incomingViotec.copy(gear = clampedGear)
                        nextVibe = ViotecProtocol.gearToIntensity(clampedGear)
                        if (nextViotec != cur.viotec || fromKin) {
                            viotecController.enqueueMode(
                                mode = nextViotec.mode,
                                mode1 = nextViotec.mode1,
                                gear = nextViotec.gear,
                                durationMs = nextViotec.durationMs,
                            )
                        }
                    }
                }
                "strength" -> {
                    val clampedStrength = ViotecProtocol.clampStrength(incomingViotec.strength, caps.vibe)
                    if (clampedStrength == 0) {
                        nextViotec = ViotecStateDto()
                        nextVibe = 0
                        if (cur.viotec.isRunning() || fromKin) {
                            serviceScope.launch { viotecController.stopAllNow() }
                        }
                    } else {
                        nextViotec = incomingViotec.copy(strength = clampedStrength)
                        nextVibe = ViotecProtocol.strengthToIntensity(clampedStrength)
                        if (nextViotec != cur.viotec || fromKin) {
                            viotecController.enqueueStrength(
                                strength = clampedStrength,
                                durationMs = nextViotec.durationMs,
                            )
                        }
                    }
                }
                else -> {
                    nextViotec = ViotecStateDto()
                    nextVibe = 0
                    if (cur.viotec.isRunning() || fromKin) {
                        serviceScope.launch { viotecController.stopAllNow() }
                    }
                }
            }
        } else {
            // Backward-compatible fallback when connected to an older VPS that only sends suck/vibe/ems
            val clampedVibe = st.vibe.coerceIn(0, caps.vibe)
            if (clampedVibe == 0) {
                nextViotec = ViotecStateDto()
                nextVibe = 0
                if (cur.viotec.isRunning() || cur.vibe > 0 || fromKin) {
                    serviceScope.launch { viotecController.stopAllNow() }
                }
            } else if (prefs.viotecDriveStyle == "strength") {
                val strength = ViotecProtocol.intensityToStrength(clampedVibe, caps.vibe)
                nextViotec = ViotecStateDto(kind = "strength", strength = strength, durationMs = ViotecProtocol.DEFAULT_STRENGTH_DURATION_MS)
                nextVibe = clampedVibe
                if (nextViotec != cur.viotec || fromKin) {
                    viotecController.enqueueStrength(strength)
                }
            } else {
                val mode = if (st.suck in 1..9) st.suck else prefs.viotecDefaultMode
                val gear = ViotecProtocol.clampGear(ViotecProtocol.intensityToGear(clampedVibe), caps.vibe)
                if (gear == 0) {
                    nextViotec = ViotecStateDto()
                    nextVibe = 0
                    if (cur.viotec.isRunning() || fromKin) {
                        serviceScope.launch { viotecController.stopAllNow() }
                    }
                } else {
                    nextViotec = ViotecStateDto(kind = "mode", mode = mode, mode1 = 0, gear = gear, durationMs = ViotecProtocol.DEFAULT_MODE_DURATION_MS)
                    nextVibe = clampedVibe
                    if (nextViotec != cur.viotec || fromKin) {
                        viotecController.enqueueMode(mode = mode, mode1 = 0, gear = gear)
                    }
                }
            }
        }

        CompanionStateHolder.update {
            it.copy(
                vibe = nextVibe,
                viotec = nextViotec,
                patterns = nextPatterns,
            )
        }
        updateNotification()
    }

    private fun startPatternLoop() {
        patternJob?.cancel()
        patternJob = serviceScope.launch {
            while (isActive) {
                val tickMs = if (activeToyType == ToyType.VIOTEC_V217) 1200L else 250L
                delay(tickMs)
                val cur = CompanionStateHolder.state.value
                if (!cur.ble.connected) continue
                val caps = currentCaps()
                val now = System.currentTimeMillis()

                if (activeToyType == ToyType.VIOTEC_V217) {
                    val spec = cur.patterns[ToyChannel.VIBE] ?: continue
                    val startMs = patternStartMs.getOrPut(ToyChannel.VIBE) { now }
                    val target = PatternEngine.evaluate(spec, now - startMs, caps.vibe)
                    if (target == null) {
                        CompanionStateHolder.log("VIOTEC 波形限时结束，发送双停止帧")
                        patternStartMs.remove(ToyChannel.VIBE)
                        CompanionStateHolder.update { s ->
                            val updatedPats = s.patterns.toMutableMap().apply { put(ToyChannel.VIBE, null) }
                            s.copy(vibe = 0, viotec = ViotecStateDto(), patterns = updatedPats)
                        }
                        viotecController.stopAllNow()
                        dirtyViotec = true
                        dirtyIntensities.add(ToyChannel.VIBE)
                        dirtyPatterns.add(ToyChannel.VIBE)
                        scheduleDeltaPush("pattern_done_viotec")
                        updateNotification()
                    } else if (target != cur.vibe) {
                        if (target == 0) {
                            viotecController.enqueueMode(mode = 0, mode1 = 0, gear = 1, durationMs = 1000)
                            CompanionStateHolder.update { it.copy(vibe = 0, viotec = ViotecStateDto()) }
                        } else if (prefs.viotecDriveStyle == "strength") {
                            val strength = ViotecProtocol.intensityToStrength(target, caps.vibe)
                            viotecController.enqueueStrength(strength, durationMs = 1000)
                            CompanionStateHolder.update {
                                it.copy(vibe = target, viotec = ViotecStateDto(kind = "strength", strength = strength, durationMs = 1000))
                            }
                        } else {
                            val gear = ViotecProtocol.clampGear(ViotecProtocol.intensityToGear(target), caps.vibe).coerceAtLeast(1)
                            val mode = if (cur.viotec.mode in 1..9) cur.viotec.mode else prefs.viotecDefaultMode
                            viotecController.enqueueMode(mode = mode, mode1 = cur.viotec.mode1, gear = gear, durationMs = 1100)
                            CompanionStateHolder.update {
                                it.copy(vibe = target, viotec = ViotecStateDto(kind = "mode", mode = mode, mode1 = cur.viotec.mode1, gear = gear, durationMs = 1100))
                            }
                        }
                    }
                    continue
                }

                for (ch in ToyChannel.entries) {
                    val spec = cur.patterns[ch] ?: continue
                    val startMs = patternStartMs.getOrPut(ch) { now }
                    val target = PatternEngine.evaluate(spec, now - startMs, caps.capFor(ch))
                    if (target == null) {
                        // Duration expired -> auto-zero channel and clear pattern on server
                        CompanionStateHolder.log("${ch.labelCn}波形限时结束，自动归零")
                        patternStartMs.remove(ch)
                        bleController.setChannelIntensity(ch, 0, caps)
                        CompanionStateHolder.update { s ->
                            val updatedPats = s.patterns.toMutableMap().apply { put(ch, null) }
                            when (ch) {
                                ToyChannel.SUCK -> s.copy(suck = 0, patterns = updatedPats)
                                ToyChannel.VIBE -> s.copy(vibe = 0, patterns = updatedPats)
                                ToyChannel.EMS -> s.copy(ems = 0, patterns = updatedPats)
                            }
                        }
                        dirtyIntensities.add(ch)
                        dirtyPatterns.add(ch)
                        scheduleDeltaPush("pattern_done_${ch.wireKey}")
                        updateNotification()
                    } else if (target != cur.intensityOf(ch)) {
                        bleController.setChannelIntensity(ch, target, caps)
                        CompanionStateHolder.update { s ->
                            when (ch) {
                                ToyChannel.SUCK -> s.copy(suck = target)
                                ToyChannel.VIBE -> s.copy(vibe = target)
                                ToyChannel.EMS -> s.copy(ems = target)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun startDeadManLoop() {
        deadManJob?.cancel()
        deadManJob = serviceScope.launch {
            while (isActive) {
                delay(2000)
                val cur = CompanionStateHolder.state.value
                if (!cur.anyActive()) continue
                if (lastServerContactMs == 0L) continue
                val elapsed = System.currentTimeMillis() - lastServerContactMs
                if (elapsed >= DEAD_MAN_TIMEOUT_MS && !deadManTriggered) {
                    deadManTriggered = true
                    CompanionStateHolder.log("触发 25s 断网死人开关：安全停止")
                    rampDownToZero()
                    CompanionStateHolder.update {
                        it.copy(vpsMessage = "服务器失联 >25s，已自动安全归零")
                    }
                    updateNotification()
                }
            }
        }
    }

    private suspend fun rampDownToZero() {
        patternStartMs.clear()
        CompanionStateHolder.update {
            it.copy(
                patterns = mapOf(ToyChannel.SUCK to null, ToyChannel.VIBE to null, ToyChannel.EMS to null)
            )
        }
        if (activeToyType == ToyType.VIOTEC_V217) {
            CompanionStateHolder.update { it.copy(vibe = 0, viotec = ViotecStateDto()) }
            viotecController.stopAllNow()
            return
        }
        val caps = currentCaps()
        val cur = CompanionStateHolder.state.value
        val s0 = cur.suck
        val v0 = cur.vibe
        val e0 = cur.ems
        val steps = 4
        for (step in 1..steps) {
            val ratio = (steps - step).toFloat() / steps.toFloat()
            val ns = (s0 * ratio).toInt()
            val nv = (v0 * ratio).toInt()
            val ne = (e0 * ratio).toInt()
            bleController.setChannelIntensity(ToyChannel.SUCK, ns, caps)
            bleController.setChannelIntensity(ToyChannel.VIBE, nv, caps)
            bleController.setChannelIntensity(ToyChannel.EMS, ne, caps)
            CompanionStateHolder.update { it.copy(suck = ns, vibe = nv, ems = ne) }
            delay(450)
        }
        bleController.zeroAllNow()
    }

    private fun applyManualIntensity(channel: ToyChannel, requested: Int) {
        val caps = currentCaps()
        val clamped = SosexyProtocol.clampIntensity(channel, requested, caps)
        patternStartMs.remove(channel)
        bleController.setChannelIntensity(channel, clamped, caps)
        CompanionStateHolder.update { s ->
            val pats = s.patterns.toMutableMap().apply { put(channel, null) }
            when (channel) {
                ToyChannel.SUCK -> s.copy(suck = clamped, patterns = pats)
                ToyChannel.VIBE -> s.copy(vibe = clamped, patterns = pats)
                ToyChannel.EMS -> s.copy(ems = clamped, patterns = pats)
            }
        }
        dirtyIntensities.add(channel)
        dirtyPatterns.add(channel)
        scheduleDeltaPush("manual_slider")
        updateNotification()
    }

    private fun applyManualPattern(channel: ToyChannel, type: String) {
        val caps = currentCaps()
        val cur = CompanionStateHolder.state.value
        val spec = if (type == "off") {
            patternStartMs.remove(channel)
            null
        } else {
            val high = maxOf(cur.intensityOf(channel), 45).coerceAtMost(caps.capFor(channel))
            val low = if (type == "climb") 5.coerceAtMost(high) else (high - 35).coerceAtLeast(0)
            val period = when (type) {
                "pulse" -> 1600
                "climb" -> 8000
                else -> 4000
            }
            patternStartMs[channel] = System.currentTimeMillis()
            PatternSpec(type = type, high = high, low = low, periodMs = period)
        }
        CompanionStateHolder.update { s ->
            s.copy(patterns = s.patterns.toMutableMap().apply { put(channel, spec) })
        }
        dirtyPatterns.add(channel)
        scheduleDeltaPush("manual_pattern")
        updateNotification()
    }

    private fun applyManualViotecMode(mode: Int, mode1: Int, gear: Int) {
        val caps = currentCaps()
        val safeMode = mode.coerceIn(0, 9)
        val safeMode1 = mode1.coerceIn(0, 9)
        val clampedGear = ViotecProtocol.clampGear(gear.coerceIn(1, 5), caps.vibe)
        patternStartMs.remove(ToyChannel.VIBE)

        if ((safeMode == 0 && safeMode1 == 0) || clampedGear == 0) {
            val stopped = ViotecStateDto()
            CompanionStateHolder.update { s ->
                val pats = s.patterns.toMutableMap().apply { put(ToyChannel.VIBE, null) }
                s.copy(vibe = 0, viotec = stopped, patterns = pats)
            }
            serviceScope.launch { viotecController.stopAllNow() }
        } else {
            val next = ViotecStateDto(
                kind = "mode",
                mode = safeMode,
                mode1 = safeMode1,
                gear = clampedGear,
                strength = 0,
                durationMs = ViotecProtocol.DEFAULT_MODE_DURATION_MS,
            )
            if (safeMode in 1..9) prefs.viotecDefaultMode = safeMode
            CompanionStateHolder.update { s ->
                val pats = s.patterns.toMutableMap().apply { put(ToyChannel.VIBE, null) }
                s.copy(vibe = ViotecProtocol.gearToIntensity(clampedGear), viotec = next, patterns = pats)
            }
            viotecController.enqueueMode(mode = safeMode, mode1 = safeMode1, gear = clampedGear)
        }

        dirtyViotec = true
        dirtyIntensities.add(ToyChannel.VIBE)
        dirtyPatterns.add(ToyChannel.VIBE)
        scheduleDeltaPush("manual_viotec_mode")
        updateNotification()
    }

    private fun applyManualViotecStrength(requestedStrength: Int) {
        val caps = currentCaps()
        val clamped = ViotecProtocol.clampStrength(requestedStrength, caps.vibe)
        patternStartMs.remove(ToyChannel.VIBE)

        if (clamped == 0) {
            CompanionStateHolder.update { s ->
                val pats = s.patterns.toMutableMap().apply { put(ToyChannel.VIBE, null) }
                s.copy(vibe = 0, viotec = ViotecStateDto(), patterns = pats)
            }
            serviceScope.launch { viotecController.stopAllNow() }
        } else {
            val next = ViotecStateDto(
                kind = "strength",
                mode = 0,
                mode1 = 0,
                gear = 1,
                strength = clamped,
                durationMs = ViotecProtocol.DEFAULT_STRENGTH_DURATION_MS,
            )
            CompanionStateHolder.update { s ->
                val pats = s.patterns.toMutableMap().apply { put(ToyChannel.VIBE, null) }
                s.copy(vibe = ViotecProtocol.strengthToIntensity(clamped), viotec = next, patterns = pats)
            }
            viotecController.enqueueStrength(clamped)
        }

        dirtyViotec = true
        dirtyIntensities.add(ToyChannel.VIBE)
        dirtyPatterns.add(ToyChannel.VIBE)
        scheduleDeltaPush("manual_viotec_strength")
        updateNotification()
    }

    private fun emergencyStopAll(reason: String) {
        CompanionStateHolder.log("急停触发 ($reason)")
        patternStartMs.clear()
        val emptyPats = mapOf<ToyChannel, PatternSpec?>(
            ToyChannel.SUCK to null,
            ToyChannel.VIBE to null,
            ToyChannel.EMS to null,
        )
        CompanionStateHolder.update {
            it.copy(suck = 0, vibe = 0, ems = 0, viotec = ViotecStateDto(), patterns = emptyPats)
        }
        serviceScope.launch {
            when (activeToyType) {
                ToyType.SOSEXY -> bleController.zeroAllNow()
                ToyType.VIOTEC_V217 -> viotecController.stopAllNow()
            }
            bridgeClient.pushManualDelta(
                ToyManualDeltaDto(
                    toyType = activeToyType.wireKey,
                    suck = 0,
                    vibe = 0,
                    ems = 0,
                    viotec = if (activeToyType == ToyType.VIOTEC_V217) ViotecStateDto() else null,
                    patterns = mapOf("suck" to null, "vibe" to null, "ems" to null),
                    reason = reason,
                )
            )
        }
        updateNotification()
    }

    private fun scheduleDeltaPush(reason: String) {
        pushDeltaJob?.cancel()
        pushDeltaJob = serviceScope.launch {
            delay(250)
            val cur = CompanionStateHolder.state.value
            val ints = dirtyIntensities.toSet()
            val pats = dirtyPatterns.toSet()
            val vDirty = dirtyViotec
            dirtyIntensities.clear()
            dirtyPatterns.clear()
            dirtyViotec = false
            if (ints.isEmpty() && pats.isEmpty() && !vDirty) return@launch
            val patMap = if (pats.isEmpty()) null else pats.associate { it.wireKey to cur.patterns[it] }
            val delta = ToyManualDeltaDto(
                toyType = activeToyType.wireKey,
                suck = if (ToyChannel.SUCK in ints) cur.suck else null,
                vibe = if (ToyChannel.VIBE in ints) cur.vibe else null,
                ems = if (ToyChannel.EMS in ints) cur.ems else null,
                viotec = if (vDirty && activeToyType == ToyType.VIOTEC_V217) cur.viotec else null,
                patterns = patMap,
                reason = reason,
            )
            bridgeClient.pushManualDelta(delta).onSuccess { resp ->
                lastRev = resp.rev
                lastServerContactMs = System.currentTimeMillis()
            }
        }
    }

    private fun shutdownCleanly(reason: String) {
        CompanionStateHolder.log("关闭陪伴模式 ($reason)")
        pollJob?.cancel()
        patternJob?.cancel()
        deadManJob?.cancel()
        bridgeClient.cancelActivePoll()
        unregisterNetworkMonitor()
        hrClient?.stop()

        serviceScope.launch {
            when (activeToyType) {
                ToyType.SOSEXY -> bleController.stop(sendZeroFirst = true)
                ToyType.VIOTEC_V217 -> {
                    viotecController.stopAllNow()
                    viotecController.stop(sendStopFramesFirst = false)
                }
            }
            bridgeClient.stopToySession(reason)
            CompanionStateHolder.update {
                CompanionUiState(
                    toyType = prefs.toyType,
                    caps = currentCaps(),
                    recentLogs = it.recentLogs,
                )
            }
            CompanionTileService.requestUpdate(this@CompanionForegroundService)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun unregisterNetworkMonitor() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    override fun onDestroy() {
        unregisterNetworkMonitor()
        hrClient?.stop()
        bleController.stop(sendZeroFirst = false)
        viotecController.stop(sendStopFramesFirst = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            CHANNEL_ID,
            "陪伴蓝牙控制",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "开启陪伴模式时保持蓝牙连接/广播并提供一键急停"
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun updateNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(CompanionStateHolder.state.value))
    }

    private fun buildNotification(s: CompanionUiState): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopAllIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, CompanionForegroundService::class.java).setAction(ACTION_EMERGENCY_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val closeIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, CompanionForegroundService::class.java).setAction(ACTION_STOP_SERVICE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val title = if (s.ble.connected) {
            "Kin 陪伴在线 · ${s.ble.deviceName ?: s.toyType.shortName}"
        } else {
            "Kin 陪伴 · ${s.ble.message}"
        }
        val hrPart = s.liveHrBpm?.let { " · ❤️$it" }.orEmpty()
        val text = when (s.toyType) {
            ToyType.SOSEXY -> "吮吸 ${s.suck} · 震动 ${s.vibe} · 微电流 ${s.ems}$hrPart"
            ToyType.VIOTEC_V217 -> "VIOTEC V217 · ${s.viotec.summaryCn()}$hrPart"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_kin_bead)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "一键急停", stopAllIntent)
            .addAction(0, "断开关闭", closeIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "kin_companion_ble"
        private const val NOTIFICATION_ID = 4201
        private const val DEAD_MAN_TIMEOUT_MS = 25_000L

        const val ACTION_START = "dev.kinbridge.action.START"
        const val ACTION_STOP_SERVICE = "dev.kinbridge.action.STOP_SERVICE"
        const val ACTION_EMERGENCY_STOP = "dev.kinbridge.action.EMERGENCY_STOP"
        const val ACTION_MANUAL_SET = "dev.kinbridge.action.MANUAL_SET"
        const val ACTION_MANUAL_PATTERN = "dev.kinbridge.action.MANUAL_PATTERN"
        const val ACTION_VIOTEC_MODE = "dev.kinbridge.action.VIOTEC_MODE"
        const val ACTION_VIOTEC_STRENGTH = "dev.kinbridge.action.VIOTEC_STRENGTH"
        const val ACTION_UPDATE_CAPS = "dev.kinbridge.action.UPDATE_CAPS"
        const val ACTION_RESCAN_BLE = "dev.kinbridge.action.RESCAN_BLE"

        const val EXTRA_CHANNEL = "channel"
        const val EXTRA_INTENSITY = "intensity"
        const val EXTRA_PATTERN_TYPE = "pattern_type"
        const val EXTRA_VIOTEC_MODE = "viotec_mode"
        const val EXTRA_VIOTEC_MODE1 = "viotec_mode1"
        const val EXTRA_VIOTEC_GEAR = "viotec_gear"
        const val EXTRA_VIOTEC_STRENGTH = "viotec_strength"

        fun start(context: Context) {
            val intent = Intent(context, CompanionForegroundService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, CompanionForegroundService::class.java).setAction(ACTION_STOP_SERVICE)
            context.startService(intent)
        }

        fun emergencyStop(context: Context) {
            val intent = Intent(context, CompanionForegroundService::class.java).setAction(ACTION_EMERGENCY_STOP)
            context.startService(intent)
        }

        fun setManualIntensity(context: Context, channel: ToyChannel, value: Int) {
            val intent = Intent(context, CompanionForegroundService::class.java)
                .setAction(ACTION_MANUAL_SET)
                .putExtra(EXTRA_CHANNEL, channel.wireKey)
                .putExtra(EXTRA_INTENSITY, value)
            context.startService(intent)
        }

        fun setManualPattern(context: Context, channel: ToyChannel, type: String) {
            val intent = Intent(context, CompanionForegroundService::class.java)
                .setAction(ACTION_MANUAL_PATTERN)
                .putExtra(EXTRA_CHANNEL, channel.wireKey)
                .putExtra(EXTRA_PATTERN_TYPE, type)
            context.startService(intent)
        }

        fun setManualViotecMode(context: Context, mode: Int, mode1: Int = 0, gear: Int = 1) {
            val intent = Intent(context, CompanionForegroundService::class.java)
                .setAction(ACTION_VIOTEC_MODE)
                .putExtra(EXTRA_VIOTEC_MODE, mode)
                .putExtra(EXTRA_VIOTEC_MODE1, mode1)
                .putExtra(EXTRA_VIOTEC_GEAR, gear)
            context.startService(intent)
        }

        fun setManualViotecStrength(context: Context, strength: Int) {
            val intent = Intent(context, CompanionForegroundService::class.java)
                .setAction(ACTION_VIOTEC_STRENGTH)
                .putExtra(EXTRA_VIOTEC_STRENGTH, strength)
            context.startService(intent)
        }

        fun notifyCapsUpdated(context: Context) {
            if (!CompanionStateHolder.state.value.running) return
            val intent = Intent(context, CompanionForegroundService::class.java).setAction(ACTION_UPDATE_CAPS)
            context.startService(intent)
        }

        fun rescanBle(context: Context) {
            if (!CompanionStateHolder.state.value.running) return
            val intent = Intent(context, CompanionForegroundService::class.java).setAction(ACTION_RESCAN_BLE)
            context.startService(intent)
        }
    }
}
