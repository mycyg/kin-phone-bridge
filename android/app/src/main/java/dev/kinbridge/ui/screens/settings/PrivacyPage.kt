package dev.kinbridge.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.kinbridge.KinBridgeApp
import dev.kinbridge.data.LocationMode
import dev.kinbridge.di.AppContainer
import dev.kinbridge.telemetry.TelemetryWorker
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.SettingsState
import dev.kinbridge.ui.OemIntents
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.HousePage
import kotlin.math.abs
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val intervals = listOf(15L to "一刻钟", 30L to "半小时", 60L to "一小时")

/** 每半小时, for the list of settings and for the page itself. */
internal fun saysHowOften(s: SettingsState): String =
    if (!s.telemetryEnabled) "什么都不说" else "每${intervals.minBy { abs(it.first - s.telemetryIntervalMin) }.second}说一次"

/** 手机上的隐私: what the phone tells her, how often, and what never leaves it. */
@Composable
internal fun PrivacyPage(s: SettingsState, vm: KinViewModel, back: () -> Unit) {
    val context = LocalContext.current
    val container = remember(context) { KinBridgeApp.from(context).container }
    val apps = rememberPhoneApps()
    var isPicking by rememberSaveable { mutableStateOf(false) }
    var isLooking by rememberSaveable { mutableStateOf(false) }
    fun save(change: SettingsState.() -> SettingsState) = vm.saveSettings(vm.state.value.settings.change())

    HousePane(HousePage.PRIVACY.label, back) {
        SwitchLine("告诉她手机的近况", s.telemetryEnabled, { save { copy(telemetryEnabled = it) } }, Modifier.foundAs(Find.TOLD), note = saysHowOften(s) + "。")
        Unfolds(s.telemetryEnabled) {
            LivingGlassSegmented(
                intervals.map { it.second }, intervals.indexOfFirst { it.first == s.telemetryIntervalMin }.coerceAtLeast(0),
                { save { copy(telemetryIntervalMin = intervals[it].first) } }, Modifier.padding(bottom = 14.dp),
            )
        }
        Part {
            GroupName("她会知道")
            WherePart(s, Modifier.foundAs(Find.PLACE_TOLD)) { mode -> save { copy(locationMode = mode) } }
            Hair()
            AppsPart(s, apps, Modifier.foundAs(Find.APPS_TOLD)) { isPicking = true }
            val recommended = dev.kinbridge.data.AppPrefs.DEFAULT_PRIVACY_BLACKLIST
            if (!s.blacklist.containsAll(recommended)) {
                DoorLine("补齐隐私名单", { save { copy(blacklist = (blacklist + recommended).toImmutableSet()) } },
                    note = "加上银行、支付和密码应用")
            }
            Hair()
            Line("电量和屏幕", note = "还有响铃、网络、耳机和机型，每次都带上")
        }
        Hair()
        TellNow(container, s.telemetryEnabled, Modifier.padding(top = 6.dp))
        Hair()
        DoorLine("看看到底发了什么", { isLooking = true }, Modifier.foundAs(Find.SENT))
        Part {
            GroupName("不出这台手机")
            SwitchLine("锁屏上不写内容", s.lockscreenRedactProactive, { save { copy(lockscreenRedactProactive = it) } }, Modifier.foundAs(Find.LOCKED), note = "她找你时，只说有消息")
            if (s.companionFeatureEnabled) {
                Hair()
                SwitchLine("陪伴时听手表的心率", s.watchLiveHr, { save { copy(watchLiveHr = it) } }, note = "SOSEXY 啵啵贝 Pro 和 VIOTEC V217 洛蒂 可配合 Xiaomi Watch S5，下次开始陪伴时生效")
            }
        }
    }
    if (isPicking) AppPicker(apps, s.blacklist, { id, out -> save { copy(blacklist = (if (out) blacklist + id else blacklist - id).toImmutableSet()) } }) { isPicking = false }
    if (isLooking) WhatIsSent(container.prefs) { isLooking = false }
}

/** Something that opens under the line that asks for it. */
@Composable
internal fun Unfolds(isOpen: Boolean, content: @Composable () -> Unit) {
    val isReduced = LocalReducedMotion.current
    AnimatedVisibility(
        isOpen,
        enter = if (isReduced) fadeIn(LivingMotion.hush()) else expandVertically(LivingMotion.sizes(273f, 30f)) + fadeIn(tween(220, 60)),
        exit = if (isReduced) fadeOut(LivingMotion.hush()) else shrinkVertically(tween(210)) + fadeOut(tween(LivingMotion.LeaveMs)),
    ) { Column(Modifier.fillMaxWidth()) { content() } }
}

@Composable
private fun WherePart(s: SettingsState, modifier: Modifier, choose: (LocationMode) -> Unit) {
    val ask = rememberAsking()
    val given = s.permissions
    val isOn = s.locationMode != LocationMode.OFF
    val isAllowed = if (s.locationMode == LocationMode.FINE) given?.locationFine == true else given?.locationCoarse == true
    fun turn(mode: LocationMode) {
        choose(mode)
        val has = if (mode == LocationMode.FINE) given?.locationFine else given?.locationCoarse
        if (mode != LocationMode.OFF && has != true) ask(if (mode == LocationMode.FINE) Leave.WHERE_EXACTLY else Leave.WHERE)
    }
    Column(modifier) {
        SwitchLine(
            "在哪里", isOn, { turn(if (it) LocationMode.COARSE else LocationMode.OFF) },
            note = when (s.locationMode) {
                LocationMode.OFF -> null
                LocationMode.COARSE -> "只说个大概，不为它开定位"
                LocationMode.FINE -> "说得准，会多费一点电"
            },
        )
        Unfolds(isOn) {
            LivingGlassSegmented(listOf("大概", "准确"), if (s.locationMode == LocationMode.FINE) 1 else 0, { turn(if (it == 1) LocationMode.FINE else LocationMode.COARSE) })
            if (!isAllowed) Line("手机还没答应", note = "在那之前她看不到你在哪里") { LivingGlassButton("去允许", { ask(if (s.locationMode == LocationMode.FINE) Leave.WHERE_EXACTLY else Leave.WHERE) }) }
            else if (given?.locationBackground != true) Line("Kin 没开着的时候也算", note = "要在系统里选「始终允许」，不选也行") { LivingGlassButton("去打开", { ask(Leave.WHERE_ALWAYS) }) }
        }
    }
}

@Composable
private fun AppsPart(s: SettingsState, apps: List<PhoneApp>?, modifier: Modifier, pick: () -> Unit) {
    val context = LocalContext.current
    val isOn = s.permissions?.usageAccess == true
    Column(modifier) {
        // The phone itself keeps this switch; here it only leads there.
        SwitchLine("用了哪些应用", isOn, { OemIntents.openUsageAccessSettings(context) }, note = if (isOn) "只有名字和用了多久" else "这一项要到系统里打开")
        Hair()
        // Always within reach: one wants to leave some out before letting her look at all.
        val out = apps?.count { it.id in s.blacklist } ?: 0
        DoorLine("不算进去的应用", pick, note = "银行和存密码的，一开始就不算", value = if (out > 0) Words.howMany(out, "个") else null)
    }
}

/** What is kept about the last time: every success names the charge, and before the first time there is only a filler. */
private const val WentWell = "电量"
private const val NothingYet = "尚未同步"

/** Tells her now, and says at the same place what became of it. */
@Composable
private fun TellNow(container: AppContainer, isRegular: Boolean, modifier: Modifier = Modifier) {
    val app = LocalContext.current.applicationContext
    val now = LocalMinute.current
    val prefs = container.prefs
    var isOnItsWay by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var last by remember { mutableLongStateOf(prefs.lastTelemetrySyncMs) }
    // What came of it when nobody was looking: only a failure is worth a word.
    var missed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(now) {
        last = prefs.lastTelemetrySyncMs
        missed = prefs.lastTelemetryResult.takeUnless { it.isBlank() || it == NothingYet || WentWell in it }
    }
    fun tell() {
        isOnItsWay = true
        // What has been asked for is sent to the end, even if the page is left meanwhile.
        container.scope.launch {
            try {
                val sent = withContext(Dispatchers.IO) { TelemetryWorker.buildSnapshot(app, prefs) }
                result = container.bridgeClient.uploadPhoneTelemetry(sent).fold({
                    last = System.currentTimeMillis()
                    prefs.lastTelemetrySyncMs = last
                    "她知道了，电量 ${sent.device.batteryPct}%。".also { prefs.lastTelemetryResult = it }
                }, { Words.sayError(it, Words.Doing.SEND) + "。" })
            } catch (gone: CancellationException) {
                throw gone
            } catch (_: Exception) {
                result = "没读到手机的近况，再试一次。"
            } finally {
                isOnItsWay = false
            }
        }
    }
    val said = when {
        isOnItsWay -> "正在告诉她"
        result != null -> result
        !prefs.isConfigured() -> "先填好怎么连上她"
        missed != null -> "上一次没送到，$missed"
        last > 0L -> "${Words.sayAgo(last, now)}说过一次"
        else -> "只说这一次".takeUnless { isRegular }
    }
    Line("现在就同步", modifier, note = said) {
        LivingGlassButton(if (isOnItsWay) "在路上" else "同步", ::tell, enabled = prefs.isConfigured() && !isOnItsWay)
    }
}
