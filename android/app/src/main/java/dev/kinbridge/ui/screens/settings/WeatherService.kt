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
private val providerNames = listOf("自动", "和风天气", "Open-Meteo")

/** Where the weather comes from, and what 和风天气 wants to see before it tells. */
@Composable
internal fun WeatherService(kept: WeatherSettingsUi, vm: KinViewModel) {
    var provider by remember(kept.provider) { mutableIntStateOf(providers.indexOf(kept.provider).coerceAtLeast(0)) }
    var host by remember(kept.apiHost) { mutableStateOf(kept.apiHost) }
    var isSigned by remember(kept.authMode) { mutableStateOf(!kept.authMode.equals("apikey", true)) }
    var kid by remember(kept.kid) { mutableStateOf(kept.kid) }
    var sub by remember(kept.sub) { mutableStateOf(kept.sub) }
    var iss by remember(kept.iss) { mutableStateOf(kept.iss) }
    var secret by remember { mutableStateOf("") }
    val typed = WeatherSettingsUi(providers[provider], host, if (isSigned) "jwt" else "apikey", kid, sub, iss)
    val isChanged = secret.isNotEmpty() || providers.indexOf(kept.provider).coerceAtLeast(0) != provider ||
        listOf(host, kid, sub, iss) != listOf(kept.apiHost, kept.kid, kept.sub, kept.iss) || isSigned == kept.authMode.equals("apikey", true)

    Fold("天气从哪儿来", value = providerNames[provider]) {
        LivingGlassSegmented(providerNames, provider, { provider = it })
        if (provider != 2) Column(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(12.dp)) {
            LineWords("和风天气 的钥匙", if (kept.hasSecret && host.trim() == kept.apiHost && isSigned == (kept.authMode == "jwt")) "已经放好，留空就还用原来的" else "还没放")
            NamedField("服务地址", host, { host = it }, keys = KeyboardType.Uri)
            LivingGlassSegmented(listOf("用私钥开门", "用 API Key"), if (isSigned) 0 else 1, {
                isSigned = it == 0
                secret = ""
            })
            if (isSigned) {
                NamedField("开发者编号", iss, { iss = it }, hint = "可以不填", keys = KeyboardType.Ascii)
                NamedField("凭据编号", kid, { kid = it }, keys = KeyboardType.Ascii)
                NamedField("项目编号", sub, { sub = it }, keys = KeyboardType.Ascii)
            }
            NamedField(if (isSigned) "私钥" else "API Key", secret, { secret = it }, hint = if (kept.hasSecret && host.trim() == kept.apiHost && isSigned == (kept.authMode == "jwt")) "换一把就粘贴在这儿" else "粘贴在这儿", secret = true, multi = isSigned)
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            LivingGlassButton("存下", {
                val submitted = secret
                vm.saveWeather(typed.weatherBody(submitted)) { if (secret == submitted) secret = "" }
            }, enabled = isChanged)
            LivingGlassButton("试一下", { vm.testWeather(typed.weatherBody(secret)) }, style = GlassButtonStyle.BARE)
            kept.testResult?.takeIf(String::isNotBlank)?.let { Words(it, Modifier.weight(1f), lineNote) }
        }
    }
}
