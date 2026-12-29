package dev.kinbridge.ui

import android.content.pm.ApplicationInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.kinbridge.data.AppPrefs
import dev.kinbridge.network.BridgeClient
import dev.kinbridge.telemetry.TelemetryWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Composable
fun StatusPreviewScreen() {
    val context = LocalContext.current
    val prefs = remember { AppPrefs(context) }
    val scope = rememberCoroutineScope()
    val prettyJson = remember { Json { prettyPrint = true; encodeDefaults = true } }

    var previewText by remember { mutableStateOf("正在读取手机状态…") }

    suspend fun refreshPreview() = withContext(Dispatchers.IO) {
        val snapshot = TelemetryWorker.buildSnapshot(context, prefs)
        val text = prettyJson.encodeToString(snapshot)
        withContext(Dispatchers.Main) { previewText = text }
        snapshot
    }

    LaunchedEffect(Unit) { refreshPreview() }

    var syncNotice by remember { mutableStateOf(prefs.lastTelemetryResult) }
    var blacklist by remember { mutableStateOf(prefs.blacklistedPackages) }
    var showAppPicker by remember { mutableStateOf(false) }

    val userApps = remember(showAppPicker) {
        if (!showAppPicker) emptyList()
        else {
            val pm = context.packageManager
            pm.getInstalledApplications(0)
                .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                .map { it.packageName to (pm.getApplicationLabel(it)?.toString() ?: it.packageName) }
                .sortedBy { it.second }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("定时上报状态（WorkManager 无长连）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text("最近结果：$syncNotice", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            scope.launch {
                                syncNotice = "正在上传..."
                                val snap = refreshPreview()
                                val res = BridgeClient(prefs).uploadPhoneTelemetry(snap)
                                syncNotice = res.fold(
                                    onSuccess = {
                                        prefs.lastTelemetrySyncMs = System.currentTimeMillis()
                                        "手动同步成功（电量 ${snap.device.batteryPct}%）".also { prefs.lastTelemetryResult = it }
                                    },
                                    onFailure = { "上传失败：${it.message}" },
                                )
                            }
                        },
                        enabled = prefs.isConfigured(),
                    ) {
                        Text("立即同步到 VPS")
                    }
                    OutlinedButton(onClick = {
                        scope.launch(Dispatchers.IO) { refreshPreview() }
                    }) {
                        Text("刷新预览")
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("隐私黑名单（已屏蔽 ${blacklist.size} 个 App）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedButton(onClick = { showAppPicker = !showAppPicker }) {
                        Text(if (showAppPicker) "收起列表" else "选择屏蔽 App")
                    }
                }
                Text(
                    text = "勾选的应用在手机本地直接剔除，永远不会上传到 VPS 或暴露给 Kin。",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (showAppPicker) {
                    HorizontalDivider()
                    userApps.forEach { (pkg, label) ->
                        val checked = pkg in blacklist
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { nowChecked ->
                                    val next = if (nowChecked) blacklist + pkg else blacklist - pkg
                                    blacklist = next
                                    prefs.blacklistedPackages = next
                                    scope.launch(Dispatchers.IO) { refreshPreview() }
                                },
                            )
                            Column {
                                Text(label, style = MaterialTheme.typography.bodyMedium)
                                Text(pkg, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("当前上报 JSON 预览（所见即 Kin 所见）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = previewText,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}
