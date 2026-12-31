package dev.kinbridge.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.data.LocationMode
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.EntryUi
import dev.kinbridge.ui.displayText
import dev.kinbridge.ui.glass.GlassSheet
import dev.kinbridge.ui.glass.LivingGlassSwitch
import dev.kinbridge.ui.glass.LocalRimAngle
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.SheetSize
import dev.kinbridge.ui.glass.ToastHostState
import dev.kinbridge.ui.glass.Unfold
import dev.kinbridge.ui.glass.fadesAtItsSides
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.glass.glassLens
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.glass.livingGlassSurface
import dev.kinbridge.ui.theme.LivingGlassDimens
import dev.kinbridge.ui.theme.LivingGlassTheme
import dev.kinbridge.ui.theme.keepWords

internal class PermissionActions(
    val notices: () -> Unit,
    val nearby: () -> Unit,
    /** Everything the companion devices need; they start once it is given. */
    val connect: () -> Unit,
    val location: (LocationMode) -> Unit,
    val background: () -> Unit,
    val microphone: () -> Unit,
)

internal val Permissions = staticCompositionLocalOf<PermissionActions> { error("缺少权限入口") }
internal val Notices = staticCompositionLocalOf<ToastHostState> { error("缺少提示入口") }
internal val Rim get() = LocalRimAngle
internal val glassColors @Composable get() = LivingGlassTheme.colors
internal val type @Composable get() = LivingGlassTheme.typography

internal val LinkState.label
    get() = when (this) {
        LinkState.PHONE_OFFLINE -> "当前无网络，先看缓存内容"
        LinkState.VPS_UNREACHABLE -> "连接中"
        LinkState.MAC_OFFLINE -> "家里电脑离线，先看缓存内容"
        LinkState.ONLINE -> "已连接 Kin"
    }

@Composable
internal fun Modifier.panel(radius: Dp = LivingGlassDimens.RadiusCard, floating: Boolean = false) =
    livingGlassSurface(glassColors, LivingGlassTheme.surfaceMode, LocalRimAngle.current, radius, floating)

/** Words on screen. A line ends between two of them, and the last one never holds a single character; a listener hears the text as it was written. */
@Composable
internal fun Words(
    text: String, modifier: Modifier = Modifier, style: TextStyle = type.body, color: Color = glassColors.ink, lines: Int = Int.MAX_VALUE,
) {
    val said = displayText(text, emptyMap())
    val set = if (lines == 1) said else remember(said) { keepWords(said) }
    val heard = if (set === said) Modifier else Modifier.semantics { this.text = AnnotatedString(said) }
    Text(set, modifier.then(heard), color = color, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE) {
    if (text.isNotBlank()) Words(text, modifier, type.label, glassColors.ink2, lines)
}

@Composable
internal fun Heading(text: String) = Words(text, style = type.title3)

@Composable
internal fun Block(title: String = "", modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().panel().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (title.isNotEmpty()) Heading(title)
        content()
    }
}

/** A row that can be drawn sideways; what goes on fades at its side. */
@Composable
internal fun Strip(content: @Composable RowScope.() -> Unit) {
    val scroll = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().fadesAtItsSides(scroll).horizontalScroll(scroll),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content,
    )
}

@Composable
internal fun Chip(label: String, selected: Boolean = false, enabled: Boolean = true, action: () -> Unit) {
    val colors = glassColors
    Box(
        Modifier
            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
            .then(if (selected) Modifier.glassLens(colors, 22.dp) else Modifier.glassKey(colors, 22.dp))
            .glassClickable(22.dp, enabled, action)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        Alignment.Center,
    ) { Words(label, style = type.label, color = if (enabled) colors.ink else colors.ink3, lines = 1) }
}

@Composable
internal fun Toggle(label: String, checked: Boolean, action: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Words(label, Modifier.weight(1f).padding(end = 12.dp))
        LivingGlassSwitch(checked, action, contentDescription = label)
    }
}

@Composable
internal fun Field(
    value: String, hint: String, modifier: Modifier = Modifier, secret: Boolean = false, multi: Boolean = false, onChange: (String) -> Unit,
) {
    val colors = glassColors
    BasicTextField(
        value, onChange, modifier.fillMaxWidth().glassWell(colors, 20.dp).padding(horizontal = 17.dp, vertical = 13.dp),
        singleLine = !multi, maxLines = if (multi) 5 else 1, textStyle = type.body.copy(color = colors.ink), cursorBrush = SolidColor(colors.lum),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        decorationBox = { input ->
            Box {
                if (value.isEmpty()) Words(hint, color = colors.ink3, lines = 1)
                input()
            }
        },
    )
}

/**
 * A pane from below with a title. Shown over the whole app, wherever it is called.
 *
 * @param scroll false when [content] scrolls by itself; the pane then takes the full height.
 * @param preview leaves a third of the place in sight, for settings that change it.
 */
@Composable
internal fun Sheet(
    title: String, close: () -> Unit, scroll: Boolean = true, preview: Boolean = false, menu: (() -> List<MenuItem>)? = null,
    from: Unfold? = null, content: @Composable ColumnScope.() -> Unit,
) {
    val size = if (preview) SheetSize.LEAVES_THE_PLACE else if (scroll) SheetSize.FITS else SheetSize.TALL
    GlassSheet(title, close, size, scroll, menu, from, content)
}

internal val EntryUi.headline get() = title.ifBlank { text.ifBlank { fields["path"].orEmpty() } }

internal fun EntryUi.value(vararg keys: String) = keys.firstNotNullOfOrNull { fields[it]?.takeUnless { v -> v == "null" || v.isBlank() } }

@Composable
internal fun Entry(entry: EntryUi) {
    val said = entry.text.takeIf { it != entry.title }.orEmpty()
    val why = listOf("snippet", "reason").mapNotNull { entry.value(it) }.filter { it != said && it.isForPeople() }
    if (entry.title.isBlank() && said.isBlank() && why.isEmpty()) return
    Column(Modifier.fillMaxWidth().glassWell(glassColors, 16.dp).padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(4.dp)) {
        if (entry.title.isNotBlank()) Words(entry.title, style = type.voiceM)
        if (said.isNotBlank()) Words(said)
        why.forEach { Hint(it) }
        entry.at?.takeIf { it.isForPeople() }?.let { Hint(it) }
    }
}

/** What a machine wrote for another one is not shown: records, exact moments, names with underscores. */
internal fun String.isForPeople(): Boolean =
    isNotBlank() && none { it in "{}[]" } && !contains(Regex("""\d{4}-\d\d-\d\d|\b[a-z]+_[a-z_]+\b|/\S+/"""))

@Composable
internal fun EntriesBlock(title: String, rows: List<EntryUi>, extra: @Composable (EntryUi) -> Unit = {}) {
    if (rows.isEmpty()) return
    Block(title) {
        rows.forEach { row ->
            Entry(row)
            extra(row)
        }
    }
}
