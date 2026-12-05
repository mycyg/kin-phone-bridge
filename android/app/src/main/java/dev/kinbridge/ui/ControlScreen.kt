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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.kinbridge.ble.ToyChannel
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.service.CompanionForegroundService
import dev.kinbridge.service.CompanionStateHolder
import kotlin.math.roundToInt

@Composable
fun ControlScreen(onRequestRuntimePermissions: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { AppPrefs(context) }
    val ui by CompanionStateHolder.state.collectAsStateWithLifecycle()
    var capEms by remember { mutableIntStateOf(prefs.capEms) }
    var capSuck by remember { mutableIntStateOf(prefs.capSuck) }
    var capVibe by remember { mutableIntStateOf(prefs.capVibe) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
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
                    text = if (ui.running) "陪伴模式运行中（按需连接）" else "陪伴模式未开启（零长连接）",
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
                                    CompanionForegroundService.start(context)
                                }
                            }
                        },
                        enabled = ui.running || prefs.isConfigured(),
                    ) {
                        Text(if (ui.running) "关闭陪伴并断开" else "开启陪伴连接")
                    }
                    if (ui.running && !ui.ble.connected) {
                        OutlinedButton(onClick = { CompanionForegroundService.rescanBle(context) }) {
                            Icon(Icons.Default.Refresh, contentDescription = "重扫")
                            Text("重扫")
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
            onClick = { CompanionForegroundService.emergencyStop(context) },
            enabled = ui.running,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) {
            Icon(Icons.Default.Stop, contentDescription = "全部急停")
            Text(" 全部通道一键急停（人工优先）", fontWeight = FontWeight.Bold)
        }

        // 3 channel sliders + pattern quick toggles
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
