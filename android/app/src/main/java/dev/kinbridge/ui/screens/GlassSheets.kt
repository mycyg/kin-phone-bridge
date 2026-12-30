package dev.kinbridge.ui.screens

import android.view.ViewGroup
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.kinbridge.data.LocationMode
import dev.kinbridge.network.LinkState

internal class PermissionActions(
    val runtime: () -> Unit,
    val connect: () -> Unit,
    val location: (LocationMode) -> Unit,
    val background: () -> Unit,
    val microphone: () -> Unit,
)
internal val Permissions = staticCompositionLocalOf<PermissionActions> { error("缺少权限入口") }
internal val Notices = staticCompositionLocalOf<ToastHostState> { error("缺少提示入口") }
internal val Rim = compositionLocalOf { DefaultRimAngleDeg }
internal val glassColors @Composable get() = LivingGlassTheme.colors
internal val type @Composable get() = LivingGlassTheme.typography

internal val LinkState.label get() = when (this) {
    LinkState.PHONE_OFFLINE -> "离线 · 本地天色与缓存"
    LinkState.VPS_UNREACHABLE -> "桥接重连中…"
    LinkState.MAC_OFFLINE -> "Mac 上的 Kin 正在休息"
    LinkState.ONLINE -> "已连接 Kin"
}

@Composable internal fun Modifier.panel(radius: androidx.compose.ui.unit.Dp = LivingGlassDimens.RadiusCard, floating: Boolean = false) =
    livingGlassSurface(glassColors, LivingGlassTheme.surfaceMode, Rim.current, radius, floating)

@Composable internal fun Words(text: String, modifier: Modifier = Modifier, style: TextStyle = type.body,
    color: Color = glassColors.ink, lines: Int = Int.MAX_VALUE) {
    Text(displayText(text, emptyMap()), modifier, color = color, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable internal fun Hint(text: String, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE) {
    if (text.isNotBlank()) Words(text, modifier, type.label, glassColors.ink2, lines)
}

@Composable internal fun Heading(text: String) = Words(text, style = type.title3)

@Composable internal fun Block(title: String = "", modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (title.isNotEmpty()) Heading(title)
        content()
    }
}

@Composable internal fun Strip(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically, content)
}

@Composable internal fun Chip(label: String, selected: Boolean = false, enabled: Boolean = true, action: () -> Unit) {
    val c = glassColors
    Box(Modifier.defaultMinSize(minWidth = 42.dp, minHeight = 42.dp)
        .then(if (selected) Modifier.glassLens(c, 22.dp) else Modifier.glassKey(c, 22.dp))
        .clickable(enabled = enabled, onClick = action).padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center) {
        Words(label, style = type.label, color = if (!enabled) c.ink3 else if (selected) c.lum else c.ink)
    }
}

@Composable internal fun Toggle(label: String, checked: Boolean, action: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Words(label, Modifier.weight(1f).padding(end = 8.dp))
        LivingGlassSwitch(checked, action, contentDescription = label)
    }
}

@Composable internal fun Field(value: String, hint: String, modifier: Modifier = Modifier,
    secret: Boolean = false, multi: Boolean = false, onChange: (String) -> Unit) {
    val c = glassColors
    BasicTextField(value, onChange, modifier.fillMaxWidth().glassWell(c, 16.dp).padding(13.dp),
        singleLine = !multi, maxLines = if (multi) 5 else 1, textStyle = type.body.copy(color = c.ink),
        cursorBrush = SolidColor(c.lum),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        decorationBox = { input -> Box {
            if (value.isEmpty()) Hint(hint, lines = 1)
            input()
        } })
}

internal fun sheetInsets(safeDrawing: WindowInsets, gestures: WindowInsets) =
    safeDrawing.union(gestures.only(WindowInsetsSides.Bottom))

@Composable internal fun Sheet(title: String, close: () -> Unit, scroll: Boolean = true, preview: Boolean = false,
    content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.setDimAmount(0.45f)
            }
        }
        val insets = sheetInsets(WindowInsets.safeDrawing, WindowInsets.mandatorySystemGestures)
        Box(Modifier.fillMaxSize().windowInsetsPadding(insets), contentAlignment = Alignment.BottomCenter) {
            Spacer(Modifier.matchParentSize().clickable(interactionSource = null, indication = null, onClick = close))
            Column(Modifier.widthIn(max = 660.dp).fillMaxWidth().padding(8.dp)
                .then(if (preview) Modifier.fillMaxHeight(.73f) else Modifier)
                .panel(32.dp, true).background(glassColors.plane.copy(.72f))
                .clickable(interactionSource = null, indication = null) {}.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Words(title, Modifier.weight(1f), type.title3, lines = 2)
                    LivingGlassButton("关闭", close, style = GlassButtonStyle.BARE, icon = GlassIcons.Close)
                }
                if (scroll) Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
                else content()
            }
            LivingGlassToastHost(Notices.current, Modifier.align(Alignment.TopCenter), Rim.current)
        }
    }
}

internal val EntryUi.headline get() = title.ifBlank { text.ifBlank { fields["path"].orEmpty() } }
internal fun EntryUi.value(vararg keys: String) = keys.firstNotNullOfOrNull { fields[it]?.takeUnless { v -> v == "null" || v.isBlank() } }

@Composable internal fun Entry(entry: EntryUi) {
    with(entry) {
        Column(Modifier.fillMaxWidth().glassWell(glassColors, 16.dp).padding(12.dp), Arrangement.spacedBy(4.dp)) {
            Hint(listOfNotNull(at, kind.takeIf { it.isNotBlank() }).joinToString(" · "))
            if (title.isNotBlank()) Words(title, style = type.voiceM)
            if (text.isNotBlank() && text != title) Words(text)
            val more = listOf("phase" to "阶段", "probability" to "概率", "start" to "从", "end" to "到",
                "tags" to "标签", "count" to "条目", "lastSync" to "上次同步", "nextAt" to "下次",
                "enabled" to "启用", "rule" to "规则", "duration" to "时长", "diff" to "改动",
                "frozen" to "冻结", "until" to "截止", "lastSyncAt" to "最近同步", "lastSleepAt" to "上次整理",
                "lastRunAt" to "上次运行", "nextRunAt" to "下次运行", "lastEventAt" to "最近事件",
                "eventCount" to "事件数", "url" to "链接", "snippet" to "摘录", "reason" to "缘由")
            val details = more.mapNotNull { (k, name) ->
                value(k)?.let { "$name  " + when (it) {
                    "true" -> "是"
                    "false" -> "否"
                    else -> it.trim('[', ']').replace("\"", "")
                } }
            }
            Hint(details.joinToString(" · "))
            if (details.isEmpty() && title.isBlank() && text.isBlank() && kind.isBlank() && at == null) Hint("—")
        }
    }
}

@Composable internal fun EntriesBlock(title: String, rows: List<EntryUi>, extra: @Composable (EntryUi) -> Unit = {}) {
    Block(title) {
        if (rows.isEmpty()) Hint("暂时没有记录")
        rows.forEach { row -> Entry(row); extra(row) }
    }
}
