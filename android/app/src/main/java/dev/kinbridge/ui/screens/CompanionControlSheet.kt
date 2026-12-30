package dev.kinbridge.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.kinbridge.KinBridgeApp
import dev.kinbridge.ble.BleConnectionStatus
import dev.kinbridge.ble.ToyChannel
import dev.kinbridge.ble.ToyType
import dev.kinbridge.ble.ViotecProtocol
import dev.kinbridge.ble.ViotecStateDto
import dev.kinbridge.service.CompanionForegroundService as Service
import dev.kinbridge.service.CompanionUiState
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.KeepAlivePermissions
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.settings.*
import dev.kinbridge.ui.theme.withNumerals
import kotlin.math.roundToInt

/** 陪伴设备. The stop is pinned to the head of the page: whatever is scrolled or changed, it is there. */
@Composable
internal fun CompanionControlSheet(vm: KinViewModel, close: () -> Unit) {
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
    HousePane(
        HousePage.COMPANION.label, close,
        pinned = {
            StopKey(ui.running) {
                Service.emergencyStop(context)
                stopped++
                haptics.heavyClick()
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.spacedBy(10.dp)) {
            LivingGlassSegmented(ToyType.entries.map { it.called }, toy.ordinal, {
                selection = ToyType.entries[it]
                prefs.toyType = selection
            }, enabled = !ui.running)
            if (ui.running) Note("正在用${if (toy == ToyType.VIOTEC_V217) " " else ""}${toy.called}，结束陪伴以后才能换。")
        }
        Hair()
        StatusLine("设备", bleSays(ui.ble), ui.ble.connected, ui.running)
        Hair()
        StatusLine("Kin 那边", linkSays(ui), ui.vpsConnected, ui.running)
        Hair()
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), Arrangement.spacedBy(8.dp)) {
            val configured = prefs.isConfigured()
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                LivingGlassButton(if (ui.running) "结束陪伴" else "开始陪伴", {
                    val p = KeepAlivePermissions.check(context)
                    when {
                        ui.running -> Service.stop(context)
                        !p.bluetooth || !p.notifications -> { prefs.toyType = selection; actions.connect() }
                        configured -> { prefs.toyType = selection; Service.start(context) }
                    }
                }, Modifier.weight(1f), GlassButtonStyle.SOLID, enabled = ui.running || configured)
                if (ui.running) LivingGlassButton("再找一次", { Service.rescanBle(context) })
            }
            if (!configured) Note("先填好怎么连上她。")
            if (state.settings.permissions?.notifications == false) Note("通知没打开，通知栏里就没有急停键。", isWarm = true)
        }
        if (toy == ToyType.VIOTEC_V217) {
            key(stopped) { Viotec(ui, caps.getValue(ToyChannel.VIBE)) }
            Part {
                GroupName("最强到哪里")
                Cap("强度上限", "档位和滑动都不会超过它", caps.getValue(ToyChannel.VIBE)) { cap(ToyChannel.VIBE, it) }
            }
        } else {
            ToyChannel.entries.forEach { ch ->
                val max = caps.getValue(ch)
                val value = ui.intensityOf(ch)
                Part {
                    Amount(ch.labelCn, value, "最多 $max")
                    LivingGlassSlider(value.coerceAtMost(max).toFloat(), { Service.setManualIntensity(context, ch, it.roundToInt()) },
                        valueRange = 0f..max.coerceAtLeast(1).toFloat(), enabled = ui.running && max > 0, contentDescription = ch.labelCn)
                    val patterns = listOf("off" to "关", "wave" to "波浪", "pulse" to "脉冲", "climb" to "攀升")
                    Keys(patterns.map { it.second }, patterns.indexOfFirst { it.first == (ui.patterns[ch]?.type ?: "off") }, { ui.running && max > 0 }) {
                        Service.setManualPattern(context, ch, patterns[it].first)
                    }
                }
            }
            Part {
                GroupName("最强到哪里")
                ToyChannel.entries.forEach { ch ->
                    Cap(ch.labelCn, if (ch == ToyChannel.EMS) "建议不超过 40" else null, caps.getValue(ch)) { cap(ch, it) }
                }
            }
        }
        Hair()
        SwitchLine("听手表的心率", state.settings.watchLiveHr, { vm.saveSettings(state.settings.copy(watchLiveHr = it)) },
            note = if (ui.running) "改了以后，下次开始陪伴时生效" else "Xiaomi Watch S5 要开着心率广播")
        if (ui.liveHrBpm != null) Amount("现在的心率", ui.liveHrBpm ?: 0, "一分钟")
        else if (ui.running && state.settings.watchLiveHr) Note("还没听到心率，看看手表上的心率广播开了没有。", Modifier.padding(bottom = 12.dp))
        Hair()
        Details(ui)
    }
}

/** The first kind is whatever can be connected to; only the second has a name of its own. */
private val ToyType.called: String get() = if (this == ToyType.VIOTEC_V217) "VIOTEC V217 洛蒂" else "SOSEXY 啵啵贝 Pro"

/** The most visible key there is: large, in the colour of danger, and the same at every hour. */
@Composable
private fun StopKey(isRunning: Boolean, stop: () -> Unit) {
    val danger = glassColors.danger
    val shape = RoundedCornerShape(22.dp)
    LivingGlassButton(
        onClick = stop,
        modifier = Modifier.fillMaxWidth().height(62.dp).background(danger.copy(alpha = if (isRunning) 0.42f else 0.20f), shape).border(1.5.dp, danger.copy(alpha = 0.8f), shape),
        enabled = isRunning,
    ) {
        GlassIcon(GlassIcons.Stop, danger, 26.dp)
        Spacer(Modifier.width(10.dp))
        Words("急停", style = type.title3.copy(fontSize = 22.sp, fontWeight = FontWeight.Medium), color = glassColors.ink)
    }
}

@Composable
private fun StatusLine(name: String, says: String, isWell: Boolean, isRunning: Boolean) {
    val colors = glassColors
    Line(name) { StateWord(says, if (isWell) colors.ok else if (isRunning) colors.warn else colors.ink3) }
}

/** How the device is, without the words of the radio; those stand in the details. */
private fun bleSays(ble: BleConnectionStatus): String = when {
    ble.connected -> "连着"
    "权限" in ble.message -> "手机还没允许用蓝牙"
    "不支持" in ble.message -> "这台手机做不到"
    "蓝牙未开启" in ble.message -> "手机的蓝牙没开"
    "未发现" in ble.message -> "还没找到，马上再找"
    ble.connecting -> "正在找它"
    "断开" in ble.message && "重连" in ble.message -> "断了，正在接回去"
    "失败" in ble.message -> "没连上，再找一次"
    else -> "没连着"
}

private fun linkSays(ui: CompanionUiState): String = when {
    "归零" in ui.vpsMessage -> "失去联系，已经自己停下"
    ui.vpsConnected -> "连着"
    !ui.running -> "没开始"
    "正在" in ui.vpsMessage -> "正在接"
    "重连" in ui.vpsMessage -> "断了一下，正在接回去"
    else -> ui.vpsMessage
}

/** What it was last told to do. */
private fun ViotecStateDto.says(): String = when {
    !isRunning() -> "停着"
    kind == "strength" -> "强度 $strength"
    mode1 > 0 -> "主马达 $mode，第二个 $mode1，$gear 档"
    else -> "第 $mode 种，$gear 档"
}

/** A name, its figure, and what the figure is measured against. */
@Composable
private fun Amount(name: String, value: Int, against: String?) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
        Words(name, Modifier.weight(1f), lineName)
        Words(value.toString(), Modifier.alignByBaseline(), type.title2.withNumerals(), lines = 1)
        if (against != null) Words(against, Modifier.alignByBaseline(), lineNote.withNumerals(), glassColors.ink2, lines = 1)
    }
}

@Composable
private fun Cap(name: String, note: String?, value: Int, change: (Int) -> Unit) {
    Column(Modifier.padding(top = 8.dp)) {
        Amount(name, value, null)
        Note(note)
        LivingGlassSlider(value.toFloat(), { change(it.roundToInt()) }, valueRange = 0f..100f, contentDescription = "${name}上限")
    }
}

/** A few keys side by side, each of which may be out of reach on its own. */
@Composable
private fun Keys(names: List<String>, chosen: Int, isWithinReach: (Int) -> Boolean, press: (Int) -> Unit) {
    val colors = glassColors
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).selectableGroup(), Arrangement.spacedBy(6.dp)) {
        names.forEachIndexed { at, name ->
            val isEnabled = isWithinReach(at)
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .then(if (at == chosen) Modifier.glassLens(colors, 16.dp) else Modifier.glassKey(colors, 16.dp))
                    .glassClickable(16.dp, isEnabled) { press(at) }
                    .semantics { selected = at == chosen },
                Alignment.Center,
            ) { Words(name, style = lineNote.withNumerals().copy(textAlign = TextAlign.Center), color = if (isEnabled) colors.ink else colors.ink3.copy(alpha = 0.6f), lines = 1) }
        }
    }
}

/** What the radio says, to the letter, for whoever has to find out why something does not work. */
@Composable
private fun ColumnScope.Details(ui: CompanionUiState) {
    Fold("连接的细节", Modifier.padding(top = 6.dp).showsWhatOpens()) {
        val lines = listOf(ui.ble.message, ui.vpsMessage) + ui.ble.probeLines + ui.recentLogs.takeLast(12)
        BasicText(lines.joinToString("\n"), style = type.small.copy(color = glassColors.ink2, fontFamily = FontFamily.Monospace))
    }
}

@Composable
private fun Viotec(ui: CompanionUiState, cap: Int) {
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
    Hair()
    StatusLine("现在", ui.viotec.says(), ui.viotec.isRunning(), false)
    Part {
        LineWords("档位", "最多 $maxGear 档")
        Keys((1..5).map { "$it" }, gear - 1, { running && it + 1 <= maxGear }) { at ->
            gear = at + 1
            if (mode > 0 || second > 0) send()
        }
        listOf("主马达", "第二个马达").forEachIndexed { index, name ->
            Words(name, Modifier.padding(top = 16.dp), lineName)
            (0..9).chunked(5).forEach { modes ->
                Keys(modes.map { if (it == 0) "停" else "$it" }, modes.indexOf(if (index == 0) mode else second), { running && (modes[it] == 0 || maxGear > 0) }) { at ->
                    val n = modes[at]
                    if (index == 0) { mode = n; if (n == 0) second = 0 } else second = n
                    send()
                }
            }
        }
        val idle = mode == 0 && second == 0
        LivingGlassButton(if (idle) "从第一种开始" else "再发一次", {
            if (idle) mode = 1
            send()
        }, Modifier.fillMaxWidth().padding(top = 14.dp), enabled = running && maxGear > 0)
    }
    Part {
        Amount("滑动的强度", strength, "最多 $maxStrength")
        LivingGlassSlider(strength.coerceAtMost(maxStrength).toFloat(), { strength = it.roundToInt() },
            valueRange = 0f..maxStrength.coerceAtLeast(1).toFloat(), enabled = running && maxStrength > 0, contentDescription = "滑动的强度",
            onValueChangeFinished = { commit(strength) })
        val presets = listOf(0 to "停", 64 to "轻", 128 to "中", 192 to "强", 255 to "满")
        Keys(presets.map { it.second }, presets.indexOfFirst { it.first == strength }, { running && (presets[it].first == 0 || maxStrength > 0) }) { commit(presets[it].first) }
        Note("松手就发出去。停会把两种都停下。", Modifier.padding(top = 10.dp))
    }
    Part {
        LineWords("她来的时候用哪一种", null)
        LivingGlassSegmented(listOf("模式和档位", "滑动的强度"), if (style == "mode") 0 else 1, {
            style = if (it == 0) "mode" else "strength"
            prefs.viotecDriveStyle = style
        }, Modifier.padding(top = 10.dp))
    }
}
