package dev.kinbridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.network.BridgeClient
import dev.kinbridge.service.CompanionStateHolder
import dev.kinbridge.telemetry.TelemetryWorker
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Composable
fun SettingsScreen(onRequestRuntimePermissions: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val prefs = remember { AppPrefs(context) }
    val scope = rememberCoroutineScope()
    val ui by CompanionStateHolder.state.collectAsStateWithLifecycle()

    var baseUrl by remember { mutableStateOf(prefs.baseUrl) }
    var phoneToken by remember { mutableStateOf(prefs.phoneToken) }
    var tlsPin by remember { mutableStateOf(prefs.tlsPinSha256) }
    var telemetryEnabled by remember { mutableStateOf(prefs.telemetryEnabled) }
    var intervalMin by remember { mutableLongStateOf(prefs.telemetryIntervalMin) }
    var watchLiveHr by remember { mutableStateOf(prefs.enableWatchLiveHr) }
    var testStatus by remember { mutableStateOf("") }
    var perms by remember { mutableStateOf(HyperOsPermissions.check(context)) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // VPS connection card (bare IP + pinned TLS)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("VPS 连接设置（裸 IP + TLS 指纹锁定）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("VPS 地址（如 https://x.x.x.x:54321）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = phoneToken,
                    onValueChange = { phoneToken = it },
                    label = { Text("Phone Bearer Token") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tlsPin,
                    onValueChange = { tlsPin = it },
                    label = { Text("自签证书 SHA-256 指纹（gen-ip-cert.sh 输出）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        prefs.baseUrl = baseUrl
                        prefs.phoneToken = phoneToken
                        prefs.tlsPinSha256 = tlsPin
                        if (prefs.telemetryEnabled && prefs.isConfigured()) {
                            TelemetryWorker.schedule(context, prefs.telemetryIntervalMin)
                        }
                        testStatus = "配置已保存"
                    }) {
                        Text("保存配置")
                    }
                    OutlinedButton(onClick = {
                        prefs.baseUrl = baseUrl
                        prefs.phoneToken = phoneToken
                        prefs.tlsPinSha256 = tlsPin
                        scope.launch {
                            testStatus = "正在测试 TLS 与连通性..."
                            testStatus = BridgeClient(prefs).healthCheck().fold(
                                onSuccess = { it },
                                onFailure = { "连接失败：${it.message}" },
                            )
                        }
                    }) {
                        Text("测试连接")
                    }
                }
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val raw = clipboard.getText()?.text?.trim().orEmpty()
                        if (raw.isEmpty()) {
                            testStatus = "剪贴板为空"
                        } else {
                            runCatching {
                                val obj = Json.parseToJsonElement(raw).jsonObject
                                val u = obj["url"]?.jsonPrimitive?.content?.trim().orEmpty()
                                val t = obj["token"]?.jsonPrimitive?.content?.trim().orEmpty()
                                val p = obj["pin"]?.jsonPrimitive?.content?.trim().orEmpty()
                                require(u.startsWith("https://") && t.length >= 16) { "JSON 缺少有效 url 或 token" }
                                baseUrl = u
                                phoneToken = t
                                tlsPin = p
                                prefs.baseUrl = u
                                prefs.phoneToken = t
                                prefs.tlsPinSha256 = p
                                if (prefs.telemetryEnabled && prefs.isConfigured()) {
                                    TelemetryWorker.schedule(context, prefs.telemetryIntervalMin)
                                }
                                testStatus = "已从剪贴板一键导入并保存，点「测试连接」验证！"
                            }.onFailure { err ->
                                testStatus = "剪贴板解析失败：${err.message}"
                            }
                        }
                    },
                ) {
                    Text("从剪贴板一键导入配置 JSON")
                }
                if (testStatus.isNotEmpty()) {
                    Text(testStatus, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // Telemetry & Watch HR switches
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("定时上报手机状态（无长连）", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = telemetryEnabled,
                        onCheckedChange = { on ->
                            telemetryEnabled = on
                            prefs.telemetryEnabled = on
                            if (on && prefs.isConfigured()) TelemetryWorker.schedule(context, intervalMin)
                            else TelemetryWorker.cancel(context)
                        },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15L, 30L, 60L).forEach { mins ->
                        FilterChip(
                            selected = intervalMin == mins,
                            onClick = {
                                intervalMin = mins
                                prefs.telemetryIntervalMin = mins
                                if (telemetryEnabled && prefs.isConfigured()) {
                                    TelemetryWorker.schedule(context, mins)
                                }
                            },
                            label = { Text("每 ${mins} 分钟") },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("陪伴时监听 Watch S5 实时心率广播 (0x180D)", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = watchLiveHr,
                        onCheckedChange = {
                            watchLiveHr = it
                            prefs.enableWatchLiveHr = it
                        },
                    )
                }
            }
        }

        // Android / HyperOS permission checklist
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Android / HyperOS 权限自检", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedButton(onClick = { perms = HyperOsPermissions.check(context) }) {
                        Text("刷新状态")
                    }
                }
                PermissionRow("1. 使用情况访问权限（统计 App 时长）", perms.usageAccess) {
                    HyperOsPermissions.openUsageAccessSettings(context)
                }
                PermissionRow("2. 附近蓝牙设备（扫描、连接与 VIOTEC 广播）", perms.bluetooth) {
                    onRequestRuntimePermissions()
                }
                PermissionRow("3. 通知权限（常驻急停按钮）", perms.notifications) {
                    onRequestRuntimePermissions()
                }
                PermissionRow("4. 省电策略设为「无限制」", perms.batteryUnrestricted) {
                    HyperOsPermissions.openBatteryUnrestricted(context)
                }
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { HyperOsPermissions.openHyperOsAutostart(context) },
                ) {
                    Text("5. 打开 HyperOS「自启动管理」（防 WorkManager 冻结）")
                }
            }
        }

        // BLE GATT Probe & recent diag logs
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("BLE 探测器 & 诊断日志（啵啵贝 Pro GATT / VIOTEC V217 广播帧）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                val probe = ui.ble.probeLines
                Text(
                    text = if (probe.isEmpty()) "开启陪伴后将在此显示 GATT 服务/Notify 帧或 VIOTEC 广播 UUID 日志..." else probe.joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                if (ui.recentLogs.isNotEmpty()) {
                    Text("运行事件：", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = ui.recentLogs.takeLast(12).joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, onGrant: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.Warning,
                contentDescription = null,
                tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
        if (!granted) {
            OutlinedButton(onClick = onGrant) { Text("去开启") }
        }
    }
}
