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
import dev.kinbridge.data.LocationMode
import java.time.LocalDate
import java.time.ZoneId

@Composable internal fun KeepAliveHealthSheet(state: KinUiState, vm: KinViewModel, close: () -> Unit) {
    val s = state.settings
    val context = LocalContext.current
    val actions = Permissions.current
    val service by vm.companionState.collectAsStateWithLifecycle()
    Sheet(SettingPage.HEALTH.label, close) {
        Block(OemIntents.oemDisplayName()) {
            Hint(OemIntents.recentsLockHint())
            Strip {
                Chip("自启动管理") { OemIntents.openAutostart(context) }
                Chip("刷新状态") { vm.refreshPermissions() }
            }
        }
        val p = s.permissions ?: HyperOsPermissions.check(context)
        CheckRow("使用情况访问权限", p.usageAccess) { OemIntents.openUsageAccessSettings(context) }
        CheckRow("附近蓝牙设备", p.bluetooth, actions.runtime)
        CheckRow("通知权限", p.notifications, actions.runtime)
        CheckRow("电池无限制", p.batteryUnrestricted) { OemIntents.openBatteryUnrestricted(context) }
        CheckRow("粗定位", p.locationCoarse) { actions.location(LocationMode.COARSE) }
        CheckRow("精确定位", p.locationFine) { actions.location(LocationMode.FINE) }
        CheckRow("后台定位 · 可选", p.locationBackground) {
            if (p.locationCoarse || p.locationFine) actions.background() else actions.location(LocationMode.COARSE)
        }
        Chip("系统应用权限") { OemIntents.openAppDetails(context) }
        Heading("通知频道")
        Strip {
            listOf("主动消息" to "kin_proactive", "任务审批" to "kin_studio_approval").forEach { (name, id) ->
                Chip(name) { OemIntents.openChannelSettings(context, id) }
            }
            if (s.companionFeatureEnabled) Chip("蓝牙陪伴") { OemIntents.openChannelSettings(context, "kin_companion_ble") }
        }
        Heading("前台服务")
        buildList {
            if (s.companionFeatureEnabled) add("蓝牙陪伴" to service.running)
            add("语音录音" to state.dialogue.voiceRecording)
            add("工作室值守" to state.studio.watchServiceActive)
        }.forEach { (name, on) ->
            Words("$name   ·   " + if (on) "运行中" else "已停止", color = if (on) glassColors.ok else glassColors.ink2)
        }
        Heading("Kin 健康状态")
        s.health?.let { Entry(it) } ?: Hint("尚未同步")
        Toggle("冻结到明天零点", s.frozen) { freeze ->
            vm.setHealthFreeze(if (freeze) LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toString() else null)
        }
    }
}

@Composable private fun CheckRow(name: String, allowed: Boolean, action: () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        GlassIcon(if (allowed) GlassIcons.Check else GlassIcons.Warning, if (allowed) glassColors.ok else glassColors.warn)
        Words(name, Modifier.weight(1f))
        Chip(if (allowed) "已开启" else "去开启", enabled = !allowed, action = action)
    }
}
