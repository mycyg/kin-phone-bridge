package dev.kinbridge.ui.screens.settings

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import dev.kinbridge.telemetry.HealthConnectCollector
import dev.kinbridge.telemetry.HealthConnectPrefs
import dev.kinbridge.telemetry.TelemetryWorker
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.data.LocationMode
import dev.kinbridge.ui.KeepAlivePermissions
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.PermissionStatusSummary
import dev.kinbridge.ui.SettingsState
import dev.kinbridge.ui.OemIntents
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.PermissionActions
import dev.kinbridge.ui.screens.Permissions
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.type
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Something Android has to allow.
 *
 * @property without what is missing as long as it does not, in one sentence.
 * @property isNeeded whether anything that is switched on asks for it.
 */
internal enum class Leave(val label: String, val without: String) {
    NOTICES("通知", "无法接收消息通知"),
    AWAKE("允许后台运行", "省电限制可能延迟消息"),
    NEARBY("附近设备", "无法连接陪伴设备和手表"),
    WHERE("位置权限", "位置共享需要定位权限"),
    WHERE_EXACTLY("精确定位", "当前仅可获取粗略位置"),
    WHERE_ALWAYS("后台定位", "仅在使用 Kin 时获取位置"),
    APPS("应用使用统计", "无法同步应用使用时长"),
    ;

    fun isGiven(given: PermissionStatusSummary): Boolean = when (this) {
        NOTICES -> given.notifications
        AWAKE -> given.batteryUnrestricted
        NEARBY -> given.bluetooth
        WHERE -> given.locationCoarse || given.locationFine
        WHERE_EXACTLY -> given.locationFine
        WHERE_ALWAYS -> given.locationBackground
        APPS -> given.usageAccess
    }

    fun isNeeded(s: SettingsState): Boolean = when (this) {
        NOTICES, AWAKE -> true
        NEARBY -> s.companionFeatureEnabled
        WHERE -> s.locationMode != LocationMode.OFF
        WHERE_EXACTLY -> s.locationMode == LocationMode.FINE
        WHERE_ALWAYS, APPS -> false
    }
}

/** What she needs to reach you and does not have. */
internal fun missingLeaves(s: SettingsState, given: PermissionStatusSummary): List<Leave> =
    Leave.entries.filter { it.isNeeded(s) && !it.isGiven(given) && !(it == Leave.WHERE_EXACTLY && !Leave.WHERE.isGiven(given)) }

/** The phone puts its question over the page; everything else is a switch in its settings. */
private val Leave.isAskedHere: Boolean get() = this != Leave.AWAKE && this != Leave.APPS

private const val QuestionMs = 700L

/** Asks the phone for something. What was refused twice it does not ask again, and then only its settings lead there. */
@Composable
internal fun rememberAsking(): (Leave) -> Unit {
    val context = LocalContext.current
    val view = LocalView.current
    val actions = Permissions.current
    val scope = rememberCoroutineScope()
    return remember(context, view, actions) {
        { leave ->
            leave.ask(context, actions, KeepAlivePermissions.check(context))
            if (leave.isAskedHere) scope.launch {
                delay(QuestionMs)
                val isUnasked = view.hasWindowFocus() && !leave.isGiven(KeepAlivePermissions.check(context))
                if (isUnasked) OemIntents.openAppDetails(context)
            }
        }
    }
}

private fun Leave.ask(context: Context, actions: PermissionActions, given: PermissionStatusSummary) = when (this) {
    Leave.NOTICES -> actions.notices()
    Leave.NEARBY -> actions.nearby()
    Leave.AWAKE -> OemIntents.openBatteryUnrestricted(context)
    Leave.WHERE -> actions.location(LocationMode.COARSE)
    Leave.WHERE_EXACTLY -> actions.location(LocationMode.FINE)
    Leave.WHERE_ALWAYS -> if (Leave.WHERE.isGiven(given)) actions.background() else actions.location(LocationMode.COARSE)
    Leave.APPS -> OemIntents.openUsageAccessSettings(context)
}

/** 后台保活与权限: what Android has to allow so that she can reach you. What is missing comes first; when nothing is, one sentence says so. */
@Composable
internal fun PhonePage(s: SettingsState, busy: List<String>, vm: KinViewModel, back: () -> Unit) {
    val context = LocalContext.current
    val ask = rememberAsking()
    LaunchedEffect(Unit) { vm.refreshPermissions() }
    val given = s.permissions ?: remember { KeepAlivePermissions.check(context) }
    val missing = missingLeaves(s, given)
    val prefs = remember { dev.kinbridge.data.AppPrefs(context) }
    val current by vm.state.collectAsStateWithLifecycle()
    var late by remember { mutableStateOf(false) }
    var heart by remember { mutableStateOf(prefs.shareHeartRate) }
    androidx.lifecycle.compose.LifecycleResumeEffect(s.telemetryIntervalMin, s.telemetryEnabled, current.connectivity.linkState) {
        val last = prefs.lastBackgroundSyncMs
        late = OemIntents.detect() == OemIntents.Oem.XIAOMI && current.connectivity.linkState == dev.kinbridge.network.LinkState.ONLINE &&
            last > 0 && System.currentTimeMillis() - last > 2 * s.telemetryIntervalMin * 60_000
        onPauseOrDispose { }
    }
    HousePane(HousePage.PHONE.label, back) {
        Column(Modifier.foundAs(Find.MISSING).padding(top = 6.dp, bottom = 14.dp), Arrangement.spacedBy(4.dp)) {
            Words(
                if (late) "后台同步已延迟" else if (missing.isEmpty()) "各项权限已就绪" else "缺少 ${missing.size} 项必要权限",
                style = type.title2.copy(fontSize = 23.sp, lineHeight = 32.sp),
            )
            busy.forEach { Note(it) }
        }
        if (late) DoorLine("检查自启动设置", { OemIntents.openAutostart(context) })
        if (s.telemetryEnabled) {
            GroupName("健康数据同步")
            DailyHealth()
        }
        if (s.telemetryEnabled && s.watchLiveHr) SwitchLine("同步手表心率", heart, {
            heart = it
            prefs.shareHeartRate = it
        })
        if (s.locationMode != LocationMode.OFF && Leave.WHERE.isGiven(given)) {
            val scope = rememberCoroutineScope()
            val menus = LocalMenus.current
            GroupName("常用地点")
            listOf("home" to "住宅", "office" to "工作地点").forEach { (tag, label) ->
                var saved by remember(tag) { mutableStateOf(prefs.place(tag)) }
                DoorLine(label, {
                    menus.open("将当前位置设为$label", listOf(200, 500, 1000).map { radius ->
                        MenuItem("附近 $radius 米", isChosen = saved?.metres == radius) {
                            scope.launch {
                                val device = dev.kinbridge.telemetry.DeviceStateCollector.collect(context, false)
                                val fix = dev.kinbridge.telemetry.LocationCollector.collect(context, prefs, device)
                                if (fix == null) vm.locationMissing() else {
                                    prefs.savePlace(tag, fix.lat, fix.lon, radius)
                                    saved = prefs.place(tag)
                                }
                            }
                        }
                    } + listOfNotNull(saved?.let { MenuItem("删除地点", isDanger = true) { prefs.forgetPlace(tag); saved = null } }))
                }, note = saved?.let { "附近 ${it.metres} 米" } ?: "使用当前位置")
            }
        }
        missing.forEach { leave ->
            Hair()
            Line(leave.label, note = leave.without + "。") { LivingGlassButton("前往设置", { ask(leave) }) }
        }
        Part(Modifier.foundAs(Find.CHIMES)) {
            GroupName("通知频道")
            DoorLine("主动消息", { OemIntents.openChannelSettings(context, "kin_proactive") })
            Hair()
            DoorLine("任务审批", { OemIntents.openChannelSettings(context, "kin_studio_approval") })
            if (s.companionFeatureEnabled) {
                Hair()
                DoorLine("陪伴设备", { OemIntents.openChannelSettings(context, "kin_companion_ble") })
            }
        }
        Hair()
        GroupName("后台保活")
        DoorLine("自启动与省电白名单", { OemIntents.openAutostart(context) }, note = OemIntents.recentsLockHint())
        Hair()
        Fold("全部系统权限", Modifier.padding(top = 6.dp).showsWhatOpens()) {
            (Leave.entries - missing.toSet()).forEach { leave ->
                Row(
                    Modifier.fillMaxWidth().glassClickable(16.dp) {
                        // What has been given can only be taken back in the settings of the phone.
                        if (leave.isGiven(given) && leave != Leave.APPS) OemIntents.openAppDetails(context) else ask(leave)
                    }.heightIn(min = 48.dp).padding(vertical = 9.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    Words(leave.label, Modifier.weight(1f), lineName)
                    Note(if (leave.isGiven(given)) "已授权" else "未授权")
                }
            }
            DoorLine("打开应用设置", { OemIntents.openAppDetails(context) })
        }
    }
}

@Composable
private fun DailyHealth() {
    val context = LocalContext.current
    val prefs = remember { HealthConnectPrefs(context) }
    var enabled by remember { mutableStateOf(prefs.enabled) }
    var client by remember { mutableStateOf(HealthConnectCollector.client(context)) }
    var granted by remember { mutableStateOf(emptySet<String>()) }
    val scope = rememberCoroutineScope()
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        client = HealthConnectCollector.client(context)
        val job = scope.launch {
            granted = dev.kinbridge.network.networkResult { client?.permissionController?.getGrantedPermissions().orEmpty() }
                .getOrDefault(emptySet())
        }
        onPauseOrDispose { job.cancel() }
    }
    val requested = remember(client) { client?.let(HealthConnectCollector::permissions).orEmpty() }
    val background = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
    val hasData = (requested - background).any { it in granted }
    SwitchLine("同步日常健康", enabled, {
        enabled = it
        prefs.enabled = it
        if (it && hasData) TelemetryWorker.syncNow(context)
        if (!it) TelemetryWorker.retryRevocation(context, location = false, health = false, daily = true)
    }, isEnabled = client != null || enabled, note = when {
        client == null -> "未安装 Health Connect，当前仅可同步手表心率"
        enabled && !hasData -> "请选择允许同步的健康数据"
        enabled && background !in granted -> "仅在使用 Kin 时读取已授权的数据"
        else -> "从 Health Connect 读取已授权的步数、睡眠、静息心率、心率、血氧和运动记录"
    })
    if (enabled && client != null && !granted.containsAll(requested)) {
        val request = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
            granted = it
            if ((it - background).isNotEmpty()) TelemetryWorker.syncNow(context)
        }
        LivingGlassButton("选择授权项目", {
            try { request.launch(requested) }
            catch (e: RuntimeException) {
                android.util.Log.w("KinHealth", "无法打开健康权限设置", e)
                client = null
            }
        })
    }
}
