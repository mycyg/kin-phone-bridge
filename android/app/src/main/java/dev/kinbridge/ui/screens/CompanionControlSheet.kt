package dev.kinbridge.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.*
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.scene.*
import dev.kinbridge.ui.theme.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.text.font.FontFamily
import dev.kinbridge.KinBridgeApp
import dev.kinbridge.ble.*
import dev.kinbridge.service.CompanionForegroundService as Service
import dev.kinbridge.service.CompanionUiState
import kotlin.math.roundToInt

@Composable internal fun CompanionControlSheet(vm: KinViewModel, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = KinBridgeApp.from(context).container.prefs
    val ui by vm.companionState.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val haptics = rememberLivingGlassHaptics()
    val actions = Permissions.current
    var selection by remember { mutableStateOf(prefs.toyType) }
    val toy = if (ui.running) ui.toyType else selection
    var caps by remember { mutableStateOf(mapOf(ToyChannel.SUCK to prefs.capSuck, ToyChannel.VIBE to prefs.capVibe, ToyChannel.EMS to prefs.capEms)) }
    var stopped by remember { mutableIntStateOf(0) }
    fun cap(channel: ToyChannel, value: Int) {
        caps = caps + (channel to value)
        when (channel) {
            ToyChannel.SUCK -> prefs.capSuck = value
            ToyChannel.VIBE -> prefs.capVibe = value
            ToyChannel.EMS -> prefs.capEms = value
        }
        Service.notifyCapsUpdated(context)
    }
    Sheet("蓝牙陪伴与手表心率", close, scroll = false) {
        val danger = glassColors.danger
        LivingGlassButton(onClick = {
            Service.emergencyStop(context)
            stopped++
            haptics.heavyClick()
        }, modifier = Modifier.fillMaxWidth().height(54.dp).background(danger.copy(.35f), RoundedCornerShape(18.dp)),
            enabled = ui.running) {
            GlassIcon(GlassIcons.Stop, danger)
            Words("一键急停", style = type.voiceL, color = danger)
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            LivingGlassSegmented(ToyType.entries.map { it.shortName }, toy.ordinal, {
                selection = ToyType.entries[it]
                prefs.toyType = selection
            }, enabled = !ui.running)
            Hint(if (ui.running) "正在使用 ${toy.displayName}，关闭陪伴后可切换" else toy.displayName)
            Words("VPS · ${ui.vpsMessage}")
            Words("蓝牙 · ${ui.ble.message}")
            Toggle("Watch S5 心率广播 · 0x180D", state.settings.watchLiveHr) {
                vm.saveSettings(state.settings.copy(watchLiveHr = it))
            }
            if (ui.running) Hint("修改心率监听后，下次开启陪伴时生效")
            if (state.settings.permissions?.notifications == false) Hint("通知未开启，通知栏无法显示急停按钮")
            if (ui.liveHrBpm != null) Words("♥  ${ui.liveHrBpm} bpm", style = type.title2, color = danger)
            else if (ui.running && state.settings.watchLiveHr) Hint("尚未检测到心率，请在手表上开启心率广播")
            val configured = prefs.isConfigured()
            if (!configured) Hint("先在 VPS 中继连接中保存地址、连接凭据和证书指纹")
            Strip {
                LivingGlassButton(if (ui.running) "关闭陪伴并停止" else "开启陪伴连接", {
                    val p = HyperOsPermissions.check(context)
                    when {
                        ui.running -> Service.stop(context)
                        !p.bluetooth || !p.notifications -> { prefs.toyType = selection; actions.connect() }
                        configured -> { prefs.toyType = selection; Service.start(context) }
                    }
                }, style = GlassButtonStyle.SOLID, enabled = ui.running || configured)
                if (ui.running) Chip(if (toy == ToyType.VIOTEC_V217) "重检广播" else "重新扫描") { Service.rescanBle(context) }
            }
            if (toy == ToyType.VIOTEC_V217) {
                key(stopped) { Viotec(ui, caps.getValue(ToyChannel.VIBE)) }
                Cap("强度上限 · 同时限制档位与滑屏强度", caps.getValue(ToyChannel.VIBE)) { cap(ToyChannel.VIBE, it) }
            } else {
                ToyChannel.entries.forEach { ch ->
                    val max = caps.getValue(ch)
                    val value = ui.intensityOf(ch)
                    Block(ch.labelCn + "   $value / $max") {
                        LivingGlassSlider(value.coerceAtMost(max).toFloat(), { Service.setManualIntensity(context, ch, it.roundToInt()) },
                            valueRange = 0f..max.coerceAtLeast(1).toFloat(), enabled = ui.running && max > 0, contentDescription = ch.labelCn)
                        Strip {
                            listOf("off" to "关", "wave" to "波浪", "pulse" to "脉冲", "climb" to "攀升").forEach { (pattern, name) ->
                                Chip(name, pattern == (ui.patterns[ch]?.type ?: "off"), ui.running && max > 0) {
                                    Service.setManualPattern(context, ch, pattern)
                                }
                            }
                        }
                    }
                }
                Heading("本地安全上限")
                ToyChannel.entries.forEach { ch ->
                    Cap(ch.labelCn + if (ch == ToyChannel.EMS) " · 建议不超过 40" else "", caps.getValue(ch)) { cap(ch, it) }
                }
            }
            Heading("蓝牙探测与诊断")
            Hint(if (toy == ToyType.VIOTEC_V217) "VIOTEC V217 · BLE 广播帧" else "SOSEXY · GATT 服务与通知帧")
            Words(ui.ble.probeLines.joinToString("\n").ifBlank { "等待探测结果" }, style = type.small.copy(fontFamily = FontFamily.Monospace))
            if (ui.recentLogs.isNotEmpty()) {
                Heading("最近运行记录")
                Words(ui.recentLogs.takeLast(12).joinToString("\n"), style = type.small.copy(fontFamily = FontFamily.Monospace))
            }
        }
    }
}

@Composable private fun Cap(title: String, value: Int, change: (Int) -> Unit) {
    Hint("$title   $value")
    LivingGlassSlider(value.toFloat(), { change(it.roundToInt()) }, valueRange = 0f..100f, contentDescription = title)
}

@Composable private fun Viotec(ui: CompanionUiState, cap: Int) {
    val context = LocalContext.current
    val prefs = KinBridgeApp.from(context).container.prefs
    val running = ui.running && ui.ble.connected
    val maxGear = ViotecProtocol.maxGearForCap(cap)
    val maxStrength = ViotecProtocol.intensityToStrength(cap, 100)
    var style by remember { mutableStateOf(prefs.viotecDriveStyle) }
    var gear by remember { mutableIntStateOf(ui.viotec.gear.coerceIn(1, 5)) }
    var mode by remember { mutableIntStateOf(0) }
    var second by remember { mutableIntStateOf(0) }
    var strength by remember { mutableIntStateOf(0) }
    LaunchedEffect(ui.viotec, cap) {
        val v = ui.viotec
        if (v.kind == "mode") gear = v.gear.coerceIn(1, maxGear.coerceAtLeast(1))
        mode = if (v.kind == "mode") v.mode.coerceIn(0, 9) else 0
        second = if (v.kind == "mode") v.mode1.coerceIn(0, 9) else 0
        strength = if (v.kind == "strength") v.strength.coerceIn(0, maxStrength) else 0
    }
    fun send() {
        if (running) Service.setManualViotecMode(context, mode, second, gear.coerceAtMost(maxGear.coerceAtLeast(1)))
    }
    fun commit(amount: Int) {
        strength = amount.coerceIn(0, maxStrength)
        if (running) Service.setManualViotecStrength(context, strength)
    }
    Block("模式与档位") {
        Hint(ui.viotec.summaryCn())
        Hint("档位 · 上限 $maxGear 档")
        Strip {
            (1..5).forEach { n ->
                Chip("$n 档", gear == n, running && n <= maxGear) {
                    gear = n
                    if (mode > 0 || second > 0) send()
                }
            }
        }
        listOf("主马达", "第二马达").forEachIndexed { index, name ->
            Hint(name)
            (0..9).chunked(5).forEach { modes ->
                Strip {
                    modes.forEach { n ->
                        Chip(if (n == 0) "停" else "M$n", n == (if (index == 0) mode else second), running && (n == 0 || maxGear > 0)) {
                            if (index == 0) { mode = n; if (n == 0) second = 0 } else second = n
                            send()
                        }
                    }
                }
            }
        }
        val idle = mode == 0 && second == 0
        LivingGlassButton(if (idle) "快速启动 · 模式 1" else "重发当前模式 · 2 秒", {
            if (idle) mode = 1
            send()
        }, enabled = running && maxGear > 0)
    }
    Block("滑屏强度   $strength / $maxStrength") {
        LivingGlassSlider(strength.coerceAtMost(maxStrength).toFloat(), { strength = it.roundToInt() },
            valueRange = 0f..maxStrength.coerceAtLeast(1).toFloat(), enabled = running && maxStrength > 0,
            onValueChangeFinished = { commit(strength) })
        Strip {
            listOf(0, 64, 128, 192, 255).forEach {
                Chip(if (it == 0) "停" else it.toString(), strength == it, running && (it == 0 || maxStrength > 0)) { commit(it) }
            }
        }
        Hint("松手或点预设后广播 1 秒。设为 0 会同时发送模式和强度停止帧。")
    }
    Heading("远程指令驱动方式")
    LivingGlassSegmented(listOf("模式与档位", "滑屏强度"), if (style == "mode") 0 else 1, {
        style = if (it == 0) "mode" else "strength"
        prefs.viotecDriveStyle = style
    })
}
