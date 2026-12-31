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
import dev.kinbridge.ui.screens.label
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.validRelayConfig
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What stands beside 怎么连上她 in the list. */
internal fun saysLink(link: LinkState, isSetUp: Boolean): String = if (!isSetUp) "还没填" else when (link) {
    LinkState.ONLINE -> "连着"
    LinkState.PHONE_OFFLINE -> "没有网"
    LinkState.VPS_UNREACHABLE -> "正在找她"
    LinkState.MAC_OFFLINE -> "家里的电脑歇着"
}

/** What is wrong with what was typed, each in its own place; null where nothing is. */
internal class RelayTrouble(s: SettingsState) {
    val address: String? = when {
        !s.baseUrl.startsWith("https://") -> "要写全，从 https:// 开始"
        s.baseUrl.toHttpUrlOrNull() == null -> "这个地址不对，再看一眼"
        else -> null
    }
    val key: String? = if (s.phoneToken.trim().length >= dev.kinbridge.data.AppPrefs.MIN_PHONE_TOKEN_LENGTH) null else "至少 24 个字"
    val certificate: String? = if (s.tlsPin.isBlank() || PinnedTlsFactory.parseSha256Pin(s.tlsPin) != null) null else "这不像是证书的指纹"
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
            Words(if (isSetUp) link.label.substringBefore("，") + "。" else "先告诉手机去哪儿找她。", style = type.title2.copy(fontSize = 23.sp, lineHeight = 32.sp))
            Note(if (isTrying) "正在试" else if (isSetUp) s.testResult?.plus("。") ?: "手机经过一台中转，找到家里的电脑。" else "家里的电脑上，设置里的「手机和外接工具」都写着。")
        }
        Part(Modifier.foundAs(Find.ADDRESS)) {
            NamedField("中转地址", url, { url = it }, hint = "https://", note = trouble.address.takeIf { isTold }, isWarm = true, keys = KeyboardType.Uri)
        }
        Column(Modifier.fillMaxWidth().padding(bottom = 18.dp).foundAs(Find.KEYS), Arrangement.spacedBy(16.dp)) {
            Kept("访问密钥", s.phoneToken.isNotBlank() && url.trim().trimEnd('/') == s.baseUrl, token, { token = it }, trouble.key.takeIf { isTold })
            Kept("证书指纹", s.tlsPin.isNotBlank(), pin, { pin = it }, trouble.certificate.takeIf { isTold }, without = "都认")
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            LivingGlassButton(if (isChanged) "存下" else "都存好了", { keep(false) }, Modifier.weight(1f), GlassButtonStyle.SOLID, enabled = isChanged)
            LivingGlassButton(if (isTrying) "正在试" else if (isChanged) "验证并保存" else "试一下", { keep(true) }, Modifier.weight(1f), enabled = !isTrying)
        }
        Hair(Modifier.padding(top = 18.dp))
        LivingGlassButton("扫一扫配对", { scanning = true })
        NamedField("一次性配对码", code, { code = it }, hint = "粘贴在这儿", secret = true, isWarm = false)
        if (code.isNotBlank()) LivingGlassButton("配对", {
            vm.importRelayConfigJson(code, typed.baseUrl, typed.tlsPin)
            code = ""
        })
        Line("从剪贴板带进来", note = "复制配对码或连接设置，再点这里") { LivingGlassButton("带进来", ::paste) }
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
            LineWords(name, "放好了", Modifier.weight(1f))
            LivingGlassButton("换一个", { onType("") })
        }
        return
    }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        NamedField(
            name, typed.orEmpty(), { onType(it) }, hint = if (without == null) "粘贴在这儿" else "可以不填", note = trouble ?: without?.let { if (typed.isNullOrBlank()) "不填就$it" else null },
            isWarm = trouble != null, secret = true,
        )
        if (isThere) LivingGlassButton("还用原来的", { onType(null) }, style = GlassButtonStyle.BARE)
    }
}
