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
import androidx.compose.ui.platform.LocalClipboardManager
import java.time.LocalTime

internal enum class SettingPage(val label: String, val terms: String) {
    RELAY("VPS 中继连接", "地址 HTTPS Token 证书 指纹 JSON 导入"),
    COLOUR("色彩、材质与四季图标", "主题 配色 玻璃 动效 桌面"),
    WEATHER("QWeather 与窗外之景", "和风天气 场景 时间 位置 流量 预警"),
    PRIVACY("遥测、定位与隐私", "同步 黑名单 应用 锁屏 心率 上报"),
    HEALTH("保活与系统权限体检", "自启动 电池 后台 通知 冻结 服务"),
    COMPANION("蓝牙陪伴与手表心率", "BLE SOSEXY VIOTEC V217 Watch S5 急停 诊断 日志")
}

internal fun visibleSettingPages(companionEnabled: Boolean): List<SettingPage> =
    if (companionEnabled) SettingPage.entries else SettingPage.entries - SettingPage.COMPANION

@Composable internal fun SettingsScreen(state: KinUiState, vm: KinViewModel, page: SettingPage?, select: (SettingPage?) -> Unit) {
    val s = state.settings
    var filter by remember { mutableStateOf("") }
    val options = visibleSettingPages(s.companionFeatureEnabled).filter {
        (it.label + it.terms).contains(filter.trim(), ignoreCase = true)
    }
    if (page != SettingPage.COLOUR && page != SettingPage.WEATHER) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        Block("设置") { Field(filter, "搜索设置") { filter = it } }
        if (options.isEmpty()) Hint("没有找到相关设置")
        options.forEach { option ->
            Row(Modifier.fillMaxWidth().panel().clickable { select(option) }.padding(18.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                GlassIcon(listOf(GlassIcons.Chat, GlassIcons.Sun, GlassIcons.Cloud, GlassIcons.Shield,
                    GlassIcons.Heart, GlassIcons.Bluetooth)[option.ordinal], glassColors.lum)
                Column(Modifier.weight(1f)) {
                    Words(option.label, style = type.voiceM)
                    Hint(when (option) {
                        SettingPage.RELAY -> state.connectivity.linkState.label
                        SettingPage.COLOUR -> LauncherIconCatalog.displayName(s.launcherSeason)
                        SettingPage.WEATHER -> s.sceneId.labelZh + " · " + if (s.followWeather) "实时天气" else slugToWeather35(s.manualWeatherSlug)
                        SettingPage.PRIVACY -> if (s.telemetryEnabled) "每 ${s.telemetryIntervalMin} 分钟同步" else "定时同步已关闭"
                        SettingPage.HEALTH -> OemIntents.oemDisplayName()
                        SettingPage.COMPANION -> "SOSEXY · VIOTEC V217 · Watch S5"
                    })
                }
                GlassIcon(GlassIcons.ChevronRight, glassColors.ink2)
            }
        }
        if (filter.isBlank()) Block("隐私与扩展") {
            Toggle("陪伴设备", s.companionFeatureEnabled) { vm.saveSettings(s.copy(companionFeatureEnabled = it)) }
            if (s.companionFeatureEnabled) {
                Chip("管理陪伴设备") { select(SettingPage.COMPANION) }
            }
        }
    }
    fun close() = select(null)
    when (page) {
        SettingPage.RELAY -> Sheet(page.label, ::close) { RelaySettings(state, vm) }
        SettingPage.COLOUR -> ColourStudioSheet(s, vm, ::close)
        SettingPage.WEATHER -> Sheet(page.label, ::close, preview = true) { WeatherSettings(s, state.presence.ambient, vm) }
        SettingPage.PRIVACY -> TelemetryPrivacySheet(s, vm, ::close)
        SettingPage.HEALTH -> KeepAliveHealthSheet(state, vm, ::close)
        SettingPage.COMPANION -> if (s.companionFeatureEnabled) {
            CompanionControlSheet(vm, ::close)
        } else {
            LaunchedEffect(Unit) { close() }
        }
        null -> Unit
    }
}

@Composable private fun RelaySettings(state: KinUiState, vm: KinViewModel) {
    val s = state.settings
    val clipboard = LocalClipboardManager.current
    val notices = Notices.current
    var url by remember(s.baseUrl) { mutableStateOf(s.baseUrl) }
    var secret by remember(s.phoneToken) { mutableStateOf(s.phoneToken) }
    var pin by remember(s.tlsPin) { mutableStateOf(s.tlsPin) }
    Words(state.connectivity.linkState.label)
    Hint("VPS 裸 IP 地址 · HTTPS")
    Field(url, "HTTPS 地址与端口") { url = it }
    Hint("Phone Bearer Token")
    Field(secret, "连接凭据", secret = true) { secret = it }
    Hint("TLS 证书指纹 · SHA-256")
    Field(pin, "证书指纹", secret = true) { pin = it }
    fun save(test: Boolean) {
        val config = s.copy(baseUrl = url.trim(), phoneToken = secret.trim(), tlsPin = pin.trim())
        if (!config.validRelayConfig()) {
            notices.show("请检查 HTTPS 地址、连接凭据和证书指纹")
            return
        }
        vm.saveRelay(config, test)
    }
    Strip {
        LivingGlassButton("保存", { save(false) }, style = GlassButtonStyle.SOLID)
        LivingGlassButton("测试连接", { save(true) })
    }
    LivingGlassButton("从剪贴板导入 JSON", {
        vm.importRelayConfigJson(clipboard.getText()?.text.orEmpty()).fold({
            val imported = vm.state.value.settings
            url = imported.baseUrl; secret = imported.phoneToken; pin = imported.tlsPin
            notices.show(it)
        }, { notices.show("无法导入，请检查剪贴板中的配置") })
    })
    Hint(s.testResult.orEmpty())
}

@Composable private fun WeatherSettings(s: SettingsState, a: AmbientUi, vm: KinViewModel) {
    Heading("窗外之景")
    SceneId.entries.forEach { scene ->
        Row(Modifier.fillMaxWidth().glassKey(glassColors, 16.dp).clickable { vm.saveSettings(s.copy(sceneId = scene)) }
            .padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Words(scene.labelZh); Hint(scene.descriptionZh) }
            if (scene == s.sceneId) GlassIcon(GlassIcons.Check, glassColors.lum)
        }
    }
    Toggle("节省移动流量", s.meterSaveMode) { vm.saveSettings(s.copy(meterSaveMode = it)) }
    Toggle("按所在位置计算日照", s.followLocation) { vm.saveSettings(s.copy(followLocation = it)) }
    Heading("实时天气")
    Words(listOf(a.label, a.weather35, a.tempC?.let { "$it°" }.orEmpty(), a.source).filter(String::isNotBlank)
        .joinToString(" · ").ifBlank { "还没有实况" })
    if (a.stale) Hint("上次缓存的实况")
    a.warnings.forEach { Words(it, color = glassColors.warn) }
    var search by remember { mutableStateOf("") }
    Field(search, "搜索 35 种天气") { search = it }
    val choices = WeatherSlug.entries.filter { slugToWeather35(it).contains(search.trim()) || it.slug.contains(search.trim(), true) }
    choices.chunked(3).forEach { row ->
        Strip { row.forEach { w ->
            Chip(slugToWeather35(w), !s.followWeather && s.manualWeatherSlug == w) {
                vm.saveSettings(s.copy(followWeather = false, manualWeatherSlug = w))
            }
        } }
    }
    val hour = s.manualHour ?: LocalTime.now().toSecondOfDay() / 3600f
    Words("预览时间  " + timeLabel(hour))
    LivingGlassSlider(hour, vm::previewHour, valueRange = 0f..23.999f, onValueChangeFinished = vm::commitPreview)
    LivingGlassButton("恢复跟随实时天气", vm::releaseManualWeatherPin)
    Heading("天气服务")
    val w = s.weather
    val providers = listOf("auto", "qweather", "open-meteo")
    var provider by remember(w.provider) { mutableIntStateOf(providers.indexOf(w.provider).coerceAtLeast(0)) }
    var host by remember(w.apiHost) { mutableStateOf(w.apiHost) }
    var jwt by remember(w.authMode) { mutableStateOf(!w.authMode.equals("apikey", true)) }
    var kid by remember(w.kid) { mutableStateOf(w.kid) }
    var sub by remember(w.sub) { mutableStateOf(w.sub) }
    var iss by remember(w.iss) { mutableStateOf(w.iss) }
    var secret by remember { mutableStateOf("") }
    LivingGlassSegmented(listOf("自动", "和风", "Open-Meteo"), provider, { provider = it })
    Heading("和风天气")
    Field(host, "API Host") { host = it }
    LivingGlassSegmented(listOf("JWT", "API Key"), if (jwt) 0 else 1, { jwt = it == 0; secret = "" })
    if (jwt) {
        Field(kid, "密钥 ID · kid") { kid = it }
        Field(sub, "项目 ID · sub") { sub = it }
        Field(iss, "开发者 ID · iss（Q 开头，选填）") { iss = it }
    }
    Hint(if (w.hasSecret) "密钥已保存，留空可保留原值" else "请填写密钥")
    Field(secret, if (jwt) "私钥" else "API Key", secret = true, multi = jwt) { secret = it }
    fun config() = WeatherSettingsUi(providers[provider], host, if (jwt) "jwt" else "apikey", kid, sub, iss)
        .weatherBody(secret)
    Strip {
        Chip("保存天气配置") {
            val submitted = secret
            vm.saveWeather(config()) { if (secret == submitted) secret = "" }
        }
        Chip("测试天气") { vm.testWeather(config()) }
    }
    Hint(w.testResult.orEmpty())
}
