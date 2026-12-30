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
import android.content.pm.ApplicationInfo
import androidx.compose.ui.text.font.FontFamily
import dev.kinbridge.KinBridgeApp
import dev.kinbridge.data.LocationMode
import dev.kinbridge.telemetry.TelemetryWorker
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Composable internal fun TelemetryPrivacySheet(s: SettingsState, vm: KinViewModel, close: () -> Unit) {
    val context = LocalContext.current
    val app = KinBridgeApp.from(context).container
    val prefs = app.prefs
    val actions = Permissions.current
    val scope = rememberCoroutineScope()
    val pretty = remember { Json { prettyPrint = true; encodeDefaults = true } }
    var preview by remember { mutableStateOf("正在读取手机状态…") }
    var notice by remember { mutableStateOf(prefs.lastTelemetryResult) }
    var picker by remember { mutableStateOf(false) }
    var syncing by remember { mutableStateOf(false) }
    suspend fun refresh(sync: Boolean) {
        try {
            val (snapshot, json) = withContext(Dispatchers.IO) {
                val data = TelemetryWorker.buildSnapshot(context, prefs)
                data to pretty.encodeToString(data)
            }
            preview = json
            if (sync) {
                notice = app.bridgeClient.uploadPhoneTelemetry(snapshot).fold({
                    prefs.lastTelemetrySyncMs = System.currentTimeMillis()
                    "手动同步成功 · 电量 ${snapshot.device.batteryPct}%".also { prefs.lastTelemetryResult = it }
                }, { "上传失败，请检查中继连接" })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            preview = "读取失败，请检查系统权限"
            if (sync) notice = "同步未完成"
        } finally { if (sync) syncing = false }
    }
    LaunchedEffect(s.blacklist, s.permissions, s.locationMode) { refresh(false) }
    Sheet(SettingPage.PRIVACY.label, close) {
        Toggle("定时同步手机状态", s.telemetryEnabled) { vm.saveSettings(s.copy(telemetryEnabled = it)) }
        val intervals = listOf(15L, 30L, 60L)
        LivingGlassSegmented(intervals.map { "$it 分钟" }, intervals.indexOf(s.telemetryIntervalMin),
            { vm.saveSettings(s.copy(telemetryIntervalMin = intervals[it])) })
        Heading("定位")
        LivingGlassSegmented(listOf("关闭", "粗定位", "精确定位"), s.locationMode.ordinal,
            { vm.saveSettings(s.copy(locationMode = LocationMode.entries[it])) })
        Hint("粗定位只读已有位置，不唤醒 GPS。后台定位可单独开启。")
        if (s.locationMode != LocationMode.OFF) {
            val granted = if (s.locationMode == LocationMode.FINE) s.permissions?.locationFine else s.permissions?.locationCoarse
            if (granted != true) Chip("允许前台定位") { actions.location(s.locationMode) }
            else if (s.permissions?.locationBackground != true) Chip("可选 · 后台定位设为始终允许") { actions.background() }
            else Hint("已允许后台定位")
        }
        if (s.companionFeatureEnabled) {
            Toggle("陪伴时监听 Watch S5 心率广播", s.watchLiveHr) { vm.saveSettings(s.copy(watchLiveHr = it)) }
            Hint("心率监听在开启陪伴连接时读取设置。")
        }
        Toggle("锁屏隐藏主动消息内容", s.lockscreenRedactProactive) { vm.saveSettings(s.copy(lockscreenRedactProactive = it)) }
        Chip("应用隐私黑名单 · 已屏蔽 ${s.blacklist.size} 个") { picker = true }
        Hint("屏蔽的应用会在手机上从使用记录中剔除。")
        Strip {
            LivingGlassButton(if (syncing) "正在同步…" else "立即同步到 VPS", {
                syncing = true
                scope.launch { refresh(true) }
            }, enabled = prefs.isConfigured() && !syncing)
            Chip("刷新预览") { scope.launch { refresh(false) } }
        }
        Hint(notice)
        Heading("上报内容预览")
        Words(preview, style = type.small.copy(fontFamily = FontFamily.Monospace))
    }
    if (picker) Sheet("选择屏蔽的应用", { picker = false }) {
        val apps by produceState<List<Pair<String, String>>?>(null) {
            value = withContext(Dispatchers.IO) {
                val pm = context.packageManager
                pm.getInstalledApplications(0).filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 }
                    .map { it.packageName to pm.getApplicationLabel(it).toString() }.sortedBy { it.second }
            }
        }
        if (apps == null) Hint("正在读取应用列表…")
        apps?.forEach { (pkg, name) ->
            Toggle(name, pkg in s.blacklist) { blocked ->
                vm.saveSettings(s.copy(blacklist = (if (blocked) s.blacklist + pkg else s.blacklist - pkg).toImmutableSet()))
            }
            Hint(pkg)
        }
    }
}
