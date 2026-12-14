package dev.kinbridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.kinbridge.ble.ToyChannel
import dev.kinbridge.ble.ToyType
import dev.kinbridge.ble.ViotecProtocol
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.service.CompanionForegroundService
import dev.kinbridge.service.CompanionStateHolder
import kotlin.math.roundToInt

@Composable
fun ControlScreen(onRequestRuntimePermissions: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { AppPrefs(context) }
    val ui by CompanionStateHolder.state.collectAsStateWithLifecycle()

    var selectedToy by remember { mutableStateOf(if (ui.running) ui.toyType else prefs.toyType) }
    val activeToy = if (ui.running) ui.toyType else selectedToy

    var capEms by remember { mutableIntStateOf(prefs.capEms) }
    var capSuck by remember { mutableIntStateOf(prefs.capSuck) }
    var capVibe by remember { mutableIntStateOf(prefs.capVibe) }

    // VIOTEC V217 local panel state (synced with remote Kin updates)
    var viotecGear by remember { mutableIntStateOf(ui.viotec.gear.coerceIn(1, 5)) }
    var viotecMode by remember { mutableIntStateOf(ui.viotec.mode.coerceIn(0, 9)) }
    var viotecMode1 by remember { mutableIntStateOf(ui.viotec.mode1.coerceIn(0, 9)) }
    var viotecSliderStrength by remember { mutableIntStateOf(ui.viotec.strength.coerceIn(0, 255)) }
    var viotecDriveStyle by remember { mutableStateOf(prefs.viotecDriveStyle) }

    LaunchedEffect(ui.viotec) {
        if (ui.viotec.kind == "mode") {
            viotecGear = ui.viotec.gear.coerceIn(1, 5)
            viotecMode = ui.viotec.mode.coerceIn(0, 9)
            viotecMode1 = ui.viotec.mode1.coerceIn(0, 9)
            viotecSliderStrength = 0
        } else if (ui.viotec.kind == "strength") {
            viotecSliderStrength = ui.viotec.strength.coerceIn(0, 255)
            viotecMode = 0
            viotecMode1 = 0
        } else {
            viotecMode = 0
            viotecMode1 = 0
            viotecSliderStrength = 0
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Toy selector card
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("当前选择玩具", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ToyType.entries.forEach { toy ->
                        FilterChip(
                            selected = activeToy == toy,
                            onClick = {
                                if (!ui.running) {
                                    selectedToy = toy
                                    prefs.toyType = toy
                                }
                            },
                            enabled = !ui.running,
                            label = { Text(toy.shortName) },
                        )
                    }
                }
                Text(
                    text = when {
                        ui.running -> "运行中锁定为「${activeToy.displayName}」，如需切换请先关闭陪伴连接。"
                        activeToy == ToyType.VIOTEC_V217 -> "VIOTEC V217 / 洛蒂：前台服务发送非连接 128-bit UUID BLE 广播，无需 GATT 配对，锁屏后台可用。"
                        else -> "啵啵贝 / 啵啵贝 Pro：BLE GATT (0xEE01) 三通道直连控制。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // Main on-demand companion switch card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (ui.running) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            ),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (ui.running) "陪伴模式运行中 · ${activeToy.shortName}" else "陪伴模式未开启（零长连接）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "VPS：${ui.vpsMessage}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "蓝牙：${ui.ble.message}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (ui.liveHrBpm != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            Icons.Default.Favorite,
                            contentDescription = "实时心率",
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = "Watch S5 实时心率：${ui.liveHrBpm} bpm",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                } else if (ui.running && prefs.enableWatchLiveHr) {
                    Text(
                        text = "手表实时心率：未检测到广播（在 Watch S5 开启「心率广播」即可自动联动）",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (ui.running) {
                                CompanionForegroundService.stop(context)
                            } else {
                                val perms = HyperOsPermissions.check(context)
                                if (!perms.bluetooth || !perms.notifications) {
                                    onRequestRuntimePermissions()
                                }
                                if (prefs.isConfigured()) {
                                    prefs.toyType = selectedToy
                                    CompanionForegroundService.start(context)
                                }
                            }
                        },
                        enabled = ui.running || prefs.isConfigured(),
                    ) {
                        Text(if (ui.running) "关闭陪伴并停止" else "开启陪伴连接")
                    }
                    if (ui.running && !ui.ble.connected) {
                        OutlinedButton(onClick = { CompanionForegroundService.rescanBle(context) }) {
                            Icon(Icons.Default.Refresh, contentDescription = "重试")
                            Text(if (activeToy == ToyType.VIOTEC_V217) "重检" else "重扫")
                        }
                    }
                }
                if (!prefs.isConfigured()) {
                    Text(
                        text = "请先前往「设置与权限」填入 VPS 地址、Token 与证书指纹。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        // Giant 1-tap emergency stop
        Button(
            onClick = {
                viotecMode = 0
                viotecMode1 = 0
                viotecSliderStrength = 0
                CompanionForegroundService.emergencyStop(context)
            },
            enabled = ui.running,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) {
            Icon(Icons.Default.Stop, contentDescription = "全部急停")
            Text(
                text = if (activeToy == ToyType.VIOTEC_V217) {
                    " 一键急停（广播模式0 + 强度0 双停止帧）"
                } else {
                    " 全部通道一键急停（人工优先）"
                },
                fontWeight = FontWeight.Bold,
            )
        }

        if (activeToy == ToyType.VIOTEC_V217) {
            ViotecControlSection(
                running = ui.running && ui.ble.connected,
                currentSummary = ui.viotec.summaryCn(),
                selectedGear = viotecGear,
                selectedMode = viotecMode,
                selectedMode1 = viotecMode1,
                sliderStrength = viotecSliderStrength,
                capVibe = capVibe,
                driveStyle = viotecDriveStyle,
                onSelectGear = { g ->
                    viotecGear = g
                    if (ui.running && (viotecMode > 0 || viotecMode1 > 0)) {
                        CompanionForegroundService.setManualViotecMode(context, viotecMode, viotecMode1, g)
                    }
                },
                onSelectMode = { m ->
                    viotecMode = m
                    if (m == 0) viotecMode1 = 0
                    if (ui.running) {
                        CompanionForegroundService.setManualViotecMode(context, m, if (m == 0) 0 else viotecMode1, viotecGear)
                    }
                },
                onSelectMode1 = { m1 ->
                    viotecMode1 = m1
                    if (ui.running) {
                        CompanionForegroundService.setManualViotecMode(context, viotecMode, m1, viotecGear)
                    }
                },
                onSendCurrentMode = {
                    if (ui.running) {
                        CompanionForegroundService.setManualViotecMode(context, viotecMode, viotecMode1, viotecGear)
                    }
                },
                onSlideStrength = { s -> viotecSliderStrength = s },
                onCommitStrength = { s ->
                    viotecSliderStrength = s
                    if (ui.running) {
                        CompanionForegroundService.setManualViotecStrength(context, s)
                    }
                },
                onChangeDriveStyle = { style ->
                    viotecDriveStyle = style
                    prefs.viotecDriveStyle = style
                },
                onChangeCap = { c ->
                    capVibe = c
                    prefs.capVibe = c
                    CompanionForegroundService.notifyCapsUpdated(context)
                },
            )
        } else {
            // SOSEXY 3 channel sliders + pattern quick toggles
            ChannelControlCard(
                channel = ToyChannel.SUCK,
                value = ui.suck,
                cap = capSuck,
                activePattern = ui.patterns[ToyChannel.SUCK]?.type,
                enabled = ui.running,
                onSlide = { CompanionForegroundService.setManualIntensity(context, ToyChannel.SUCK, it) },
                onPattern = { CompanionForegroundService.setManualPattern(context, ToyChannel.SUCK, it) },
            )
            ChannelControlCard(
                channel = ToyChannel.VIBE,
                value = ui.vibe,
                cap = capVibe,
                activePattern = ui.patterns[ToyChannel.VIBE]?.type,
                enabled = ui.running,
                onSlide = { CompanionForegroundService.setManualIntensity(context, ToyChannel.VIBE, it) },
                onPattern = { CompanionForegroundService.setManualPattern(context, ToyChannel.VIBE, it) },
            )
            ChannelControlCard(
                channel = ToyChannel.EMS,
                value = ui.ems,
                cap = capEms,
                activePattern = ui.patterns[ToyChannel.EMS]?.type,
                enabled = ui.running,
                onSlide = { CompanionForegroundService.setManualIntensity(context, ToyChannel.EMS, it) },
                onPattern = { CompanionForegroundService.setManualPattern(context, ToyChannel.EMS, it) },
            )

            // Local safety ceilings
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("本地硬件安全上限（硬件写入强制钳位）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    CapSliderRow("吮吸上限", capSuck) {
                        capSuck = it
                        prefs.capSuck = it
                        CompanionForegroundService.notifyCapsUpdated(context)
                    }
                    CapSliderRow("震动上限", capVibe) {
                        capVibe = it
                        prefs.capVibe = it
                        CompanionForegroundService.notifyCapsUpdated(context)
                    }
                    CapSliderRow("微电流上限（建议 ≤ 40）", capEms) {
                        capEms = it
                        prefs.capEms = it
                        CompanionForegroundService.notifyCapsUpdated(context)
                    }
                }
            }
        }
    }
}

@Composable
private fun ViotecControlSection(
    running: Boolean,
    currentSummary: String,
    selectedGear: Int,
    selectedMode: Int,
    selectedMode1: Int,
    sliderStrength: Int,
    capVibe: Int,
    driveStyle: String,
    onSelectGear: (Int) -> Unit,
    onSelectMode: (Int) -> Unit,
    onSelectMode1: (Int) -> Unit,
    onSendCurrentMode: () -> Unit,
    onSlideStrength: (Int) -> Unit,
    onCommitStrength: (Int) -> Unit,
    onChangeDriveStyle: (String) -> Unit,
    onChangeCap: (Int) -> Unit,
) {
    val maxGear = ViotecProtocol.maxGearForCap(capVibe)
    val maxStrength = ViotecProtocol.intensityToStrength(capVibe, 100)

    // Mode + Gear card (hardware-verified)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("模式 + 档位控制（已实机验证）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(currentSummary, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            }

            Text("档位 (1–5，上限 $maxGear 档)", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..5).forEach { g ->
                    FilterChip(
                        selected = selectedGear == g,
                        onClick = { onSelectGear(g) },
                        enabled = running && g <= maxGear,
                        label = { Text("${g}档") },
                    )
                }
            }

            Text("主马达模式 (0=停，1–9=模式)", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (0..4).forEach { m ->
                    FilterChip(
                        selected = selectedMode == m,
                        onClick = { onSelectMode(m) },
                        enabled = running && (m == 0 || maxGear > 0),
                        label = { Text(if (m == 0) "停" else "M$m") },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (5..9).forEach { m ->
                    FilterChip(
                        selected = selectedMode == m,
                        onClick = { onSelectMode(m) },
                        enabled = running && maxGear > 0,
                        label = { Text("M$m") },
                    )
                }
            }

            Text("第二马达 mode1 (0=关，1–9)", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 1, 2, 3, 5).forEach { m1 ->
                    FilterChip(
                        selected = selectedMode1 == m1,
                        onClick = { onSelectMode1(m1) },
                        enabled = running && (m1 == 0 || maxGear > 0),
                        label = { Text(if (m1 == 0) "关" else "M$m1") },
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    modifier = Modifier.weight(1f),
                    enabled = running && maxGear > 0,
                    onClick = {
                        if (selectedMode == 0 && selectedMode1 == 0) {
                            onSelectMode(1)
                        } else {
                            onSendCurrentMode()
                        }
                    },
                ) {
                    Text(if (selectedMode == 0 && selectedMode1 == 0) "快速启动（模式1·${selectedGear}档）" else "重发当前模式帧 (2s)")
                }
            }
        }
    }

    // Strength (0..255 slider) card
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("滑屏强度广播 (0–255)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text("$sliderStrength / $maxStrength", style = MaterialTheme.typography.bodyMedium)
            }
            Slider(
                value = sliderStrength.coerceAtMost(maxStrength).toFloat(),
                onValueChange = { onSlideStrength(it.roundToInt()) },
                onValueChangeFinished = { onCommitStrength(sliderStrength.coerceAtMost(maxStrength)) },
                valueRange = 0f..maxStrength.coerceAtLeast(1).toFloat(),
                enabled = running && maxStrength > 0,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0 to "停", 64 to "64", 128 to "128", 192 to "192", 255 to "255").forEach { (valInt, label) ->
                    FilterChip(
                        selected = sliderStrength == valInt,
                        onClick = { onCommitStrength(valInt.coerceAtMost(maxStrength)) },
                        enabled = running && (valInt == 0 || maxStrength > 0),
                        label = { Text(label) },
                    )
                }
            }
            Text(
                text = "松手或点击快捷档位后发送 1s 强度广播帧（F0 F0 XX）；设为 0 时发送双停止帧。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }

    // Remote compatibility + safety ceiling card
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("远程映射与本地安全上限", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                text = "通用强度指令（toy_set / 波形）驱动方式：",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = driveStyle == "mode",
                    onClick = { onChangeDriveStyle("mode") },
                    label = { Text("模式+档位（推荐·已验证）") },
                )
                FilterChip(
                    selected = driveStyle == "strength",
                    onClick = { onChangeDriveStyle("strength") },
                    label = { Text("滑屏强度 (0–255)") },
                )
            }
            CapSliderRow("VIOTEC 强度上限（同时钳位档位 1-5 与滑屏 0-255）", capVibe, onChangeCap)
        }
    }
}

@Composable
private fun ChannelControlCard(
    channel: ToyChannel,
    value: Int,
    cap: Int,
    activePattern: String?,
    enabled: Boolean,
    onSlide: (Int) -> Unit,
    onPattern: (String) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(channel.labelCn, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text("$value / $cap", style = MaterialTheme.typography.bodyMedium)
            }
            Slider(
                value = value.toFloat(),
                onValueChange = { onSlide(it.roundToInt()) },
                valueRange = 0f..cap.coerceAtLeast(1).toFloat(),
                enabled = enabled && cap > 0,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("off" to "关", "wave" to "波浪", "pulse" to "脉冲", "climb" to "攀升").forEach { (key, label) ->
                    val selected = (activePattern ?: "off") == key
                    FilterChip(
                        selected = selected,
                        onClick = { onPattern(key) },
                        label = { Text(label) },
                        enabled = enabled && cap > 0,
                    )
                }
            }
        }
    }
}

@Composable
private fun CapSliderRow(title: String, value: Int, onChange: (Int) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.bodySmall)
            Text("$value", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = 0f..100f,
        )
    }
}
