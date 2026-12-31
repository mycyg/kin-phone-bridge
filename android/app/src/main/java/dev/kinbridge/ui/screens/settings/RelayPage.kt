package dev.kinbridge.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.network.LinkState
import dev.kinbridge.network.PinnedTlsFactory
import dev.kinbridge.ui.KinViewModel
import dev.kinbridge.ui.SettingsState
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.HousePage
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.validRelayConfig
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What stands beside 怎么连上她 in the list. */
internal fun saysLink(link: LinkState, isSetUp: Boolean): String = if (!isSetUp) "未填写" else when (link) {
    LinkState.ONLINE -> "已连接"
    LinkState.PHONE_OFFLINE -> "无网络"
    LinkState.VPS_UNREACHABLE -> "中继不可达"
    LinkState.MAC_OFFLINE -> "电脑离线"
}

/** What is wrong with what was typed, each in its own place; null where nothing is. */
internal class RelayTrouble(s: SettingsState) {
    val address: String? = when {
        !s.baseUrl.startsWith("https://") -> "地址须以 https:// 开头"
        s.baseUrl.toHttpUrlOrNull() == null -> "地址格式有误"
        else -> null
    }
    val key: String? = if (s.phoneToken.trim().length >= dev.kinbridge.data.AppPrefs.MIN_PHONE_TOKEN_LENGTH) null else "至少 24 个字符"
    val certificate: String? = if (s.tlsPin.isBlank() || PinnedTlsFactory.parseSha256Pin(s.tlsPin) != null) null else "证书指纹格式有误"
}

/** 怎么连上她: the way from this phone to the computer at home. What opens the door is never shown again once it is kept. */
@Composable
internal fun RelayPage(s: SettingsState, link: LinkState, vm: KinViewModel, back: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val focus = LocalFocusManager.current
    var url by rememberSaveable(s.baseUrl) { mutableStateOf(s.baseUrl) }
    // Null: the kept one stays.
    var code by remember { mutableStateOf("") }
    var token by remember(s.phoneToken) { mutableStateOf<String?>(null) }
    var pin by remember(s.tlsPin) { mutableStateOf<String?>(null) }
    var isTold by remember { mutableStateOf(false) }
    // The answer may read the same as the last one did; then the words come back by themselves.
    var isTrying by remember { mutableStateOf(false) }
    LaunchedEffect(s.testResult) { isTrying = false }
    LaunchedEffect(isTrying) {
        if (!isTrying) return@LaunchedEffect
        delay(6000)
        isTrying = false
    }
    val typed = s.copy(baseUrl = url.trim(), phoneToken = token?.trim() ?: s.phoneToken.takeIf { url.trim().trimEnd('/') == s.baseUrl }.orEmpty(), tlsPin = pin?.trim() ?: s.tlsPin)
    val trouble = RelayTrouble(typed)
    val isChanged = typed.baseUrl != s.baseUrl || typed.phoneToken != s.phoneToken || typed.tlsPin != s.tlsPin
    val isSetUp = s.baseUrl.isNotBlank() && s.phoneToken.isNotBlank()

    fun keep(test: Boolean) {
        isTold = true
        if (!typed.validRelayConfig()) return
        focus.clearFocus()
        isTold = false
        isTrying = test
        if (isChanged || !test) vm.saveRelay(typed, test) else vm.testRelay()
    }
    fun paste() {
        vm.importRelayConfigJson(clipboard.getText()?.text.orEmpty(), typed.baseUrl, typed.tlsPin)
    }

    var scanning by rememberSaveable { mutableStateOf(false) }
    if (scanning) QrScannerSheet({ scanning = false }) { scanned ->
        scanning = false
        vm.importRelayConfigJson(scanned, typed.baseUrl, typed.tlsPin)
    }
    HousePane(HousePage.RELAY.label, back) {
        Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 18.dp), Arrangement.spacedBy(4.dp)) {
            Words(if (isSetUp) saysLink(link, true) else "尚未配置中继连接", style = type.title2.copy(fontSize = 23.sp, lineHeight = 32.sp))
            Note(if (isTrying) "测试中" else s.testResult)
        }
        Part(Modifier.foundAs(Find.ADDRESS)) {
            NamedField("中转地址", url, { url = it }, hint = "https://", note = trouble.address.takeIf { isTold }, isWarm = true, keys = KeyboardType.Uri)
        }
        Column(Modifier.fillMaxWidth().padding(bottom = 18.dp).foundAs(Find.KEYS), Arrangement.spacedBy(16.dp)) {
            Kept("访问密钥", s.phoneToken.isNotBlank() && url.trim().trimEnd('/') == s.baseUrl, token, { token = it }, trouble.key.takeIf { isTold })
            Kept("证书指纹", s.tlsPin.isNotBlank(), pin, { pin = it }, trouble.certificate.takeIf { isTold }, without = "不固定证书指纹")
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            LivingGlassButton(if (isChanged) "保存" else "已保存", { keep(false) }, Modifier.weight(1f), GlassButtonStyle.SOLID, enabled = isChanged)
            LivingGlassButton(if (isTrying) "测试中" else if (isChanged) "验证并保存" else "测试连接", { keep(true) }, Modifier.weight(1f), enabled = !isTrying)
        }
        Hair(Modifier.padding(top = 18.dp))
        LivingGlassButton("扫码配对", { scanning = true })
        NamedField("一次性配对码", code, { code = it }, secret = true, isWarm = false)
        if (code.isNotBlank()) LivingGlassButton("配对", {
            vm.importRelayConfigJson(code, typed.baseUrl, typed.tlsPin)
            code = ""
        })
        Line("从剪贴板导入") { LivingGlassButton("导入", ::paste) }
    }
}

/**
 * Something secret. Once it is there one only sees that it is, and can put another in its place.
 *
 * @param without what it means to have none; null where one is needed.
 */
@Composable
private fun Kept(name: String, isThere: Boolean, typed: String?, onType: (String?) -> Unit, trouble: String?, without: String? = null) {
    if (isThere && typed == null) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            LineWords(name, "已配置", Modifier.weight(1f))
            LivingGlassButton("更换", { onType("") })
        }
        return
    }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        NamedField(
            name, typed.orEmpty(), { onType(it) }, note = trouble ?: without?.let { if (typed.isNullOrBlank()) "留空则$it" else null },
            isWarm = trouble != null, secret = true,
        )
        if (isThere) LivingGlassButton("保持不变", { onType(null) }, style = GlassButtonStyle.BARE)
    }
}
