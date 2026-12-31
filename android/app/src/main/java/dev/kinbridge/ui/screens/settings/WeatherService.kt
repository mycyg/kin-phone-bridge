package dev.kinbridge.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.WeatherSettingsUi
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.weatherBody

private val providers = listOf("auto", "qweather", "open-meteo")
private val providerNames = listOf("自动选择", "和风天气", "Open-Meteo")

/** Where the weather comes from, and what 和风天气 wants to see before it tells. */
@Composable
internal fun WeatherService(kept: WeatherSettingsUi, vm: KinViewModel) {
    var provider by remember(kept.provider) { mutableIntStateOf(providers.indexOf(kept.provider).coerceAtLeast(0)) }
    var host by remember(kept.apiHost) { mutableStateOf(kept.apiHost) }
    var isSigned by remember(kept.authMode) { mutableStateOf(!kept.authMode.equals("apikey", true)) }
    var kid by remember(kept.kid) { mutableStateOf(kept.kid) }
    var sub by remember(kept.sub) { mutableStateOf(kept.sub) }
    var iss by remember(kept.iss) { mutableStateOf(kept.iss) }
    var secret by remember(host, isSigned) { mutableStateOf("") }
    val typed = kept.copy(provider = providers[provider], apiHost = host, authMode = if (isSigned) "jwt" else "apikey",
        kid = kid, sub = sub, iss = iss)
    val credentialsChanged = provider != 2 && (secret.isNotEmpty() || typed != kept.copy(provider = typed.provider))
    val isChanged = credentialsChanged || providers.indexOf(kept.provider).coerceAtLeast(0) != provider

    Fold("天气数据源", value = providerNames[provider]) {
        LivingGlassSegmented(providerNames, provider, { provider = it })
        if (provider != 2) Column(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(12.dp)) {
            val newHost = host.trim() != kept.apiHost
            val status = when {
                newHost && (kept.hasPrivateKey || kept.hasApiKey) -> "更换 API Host 后需重新填写凭据"
                newHost || !typed.hasSecret -> "未配置"
                typed.authMode != kept.authMode -> "已配置"
                kept.keySource == "keychain" -> "已存入钥匙串"
                kept.keySource == "env" -> "来自环境变量"
                else -> "已配置"
            }
            LineWords("和风天气凭据", status)
            NamedField("API Host", host, { host = it }, keys = KeyboardType.Uri)
            GroupName("认证方式")
            LivingGlassSegmented(listOf("JWT 密钥对", "API Key"), if (isSigned) 0 else 1, {
                isSigned = it == 0
            })
            if (isSigned) {
                NamedField("开发者 ID", iss, { iss = it }, hint = "可选", keys = KeyboardType.Ascii)
                NamedField("凭据 ID", kid, { kid = it }, keys = KeyboardType.Ascii)
                NamedField("项目 ID", sub, { sub = it }, keys = KeyboardType.Ascii)
            }
            NamedField(if (isSigned) "Ed25519 私钥" else "API Key", secret, { secret = it }, secret = true, multi = isSigned,
                hint = if (!newHost && typed.hasSecret) "留空保持不变" else "粘贴凭据")
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            LivingGlassButton(if (credentialsChanged) "保存凭据" else "保存", {
                val submitted = secret
                vm.saveWeather(typed.weatherBody(submitted, kept)) { if (secret == submitted) secret = "" }
            }, enabled = isChanged)
            LivingGlassButton("测试连接", {
                val probe = if (credentialsChanged) typed.copy(provider = "qweather") else typed
                vm.testWeather(probe.weatherBody(secret, kept))
            }, style = GlassButtonStyle.BARE)
            kept.testResult?.takeIf(String::isNotBlank)?.let { Words(it, Modifier.weight(1f), lineNote) }
        }
    }
}
