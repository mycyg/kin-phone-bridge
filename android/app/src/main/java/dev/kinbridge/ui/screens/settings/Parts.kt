package dev.kinbridge.ui.screens.settings

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals

/** The name of a line. */
internal val lineName: TextStyle @Composable get() = type.body.copy(fontSize = 15.5.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)

/** What a line has to say about itself, under its name. */
internal val lineNote: TextStyle @Composable get() = type.small.copy(fontSize = 13.sp, lineHeight = 18.5.sp)

/**
 * One page of 设置: a pane with the way back at its head. Its lines pass under the head and lose themselves
 * above the dock.
 *
 * @param pinned stays under the head whatever is scrolled.
 */
@Composable
internal fun HousePane(
    title: String, back: () -> Unit, menu: (() -> List<MenuItem>)? = null, pinned: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val foot = LocalShellSpace.current.foot
    Column(Modifier.fillMaxSize().panel(32.dp, floating = true)) {
        PaneHead(title, back, menu)
        if (pinned != null) Box(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp)) { pinned() }
        Column(
            Modifier
                .fillMaxSize()
                .imePadding()
                .fadesAtItsEnds(scroll, below = false)
                .verticalScroll(scroll)
                .padding(start = 18.dp, top = 6.dp, end = 18.dp, bottom = foot),
            content = content,
        )
    }
}

@Composable
private fun PaneHead(title: String, back: () -> Unit, menu: (() -> List<MenuItem>)?) {
    val menus = LocalMenus.current
    Box(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp), Alignment.Center) {
        RoundKey(GlassIcons.Back, "回到设置", back, Modifier.align(Alignment.CenterStart))
        Words(
            title, Modifier.padding(horizontal = 48.dp, vertical = 10.dp).semantics { heading() },
            type.title2.copy(fontSize = 25.sp, lineHeight = 33.sp, textAlign = TextAlign.Center),
        )
        if (menu != null) RoundKey(GlassIcons.More, "$title，更多", { menus.open(title, items = menu) }, Modifier.align(Alignment.CenterEnd))
    }
}

/** The quiet name above a group of lines. */
@Composable
internal fun GroupName(text: String, modifier: Modifier = Modifier) = Words(text, modifier.semantics { heading() }, type.micro.copy(fontSize = 12.5.sp), glassColors.ink2)

/** What follows is about something else. */
@Composable
internal fun Part(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Hair()
    Column(modifier.fillMaxWidth().padding(vertical = 18.dp), content = content)
}

/** One line: its name, what there is to say about it, and at its end what one can do. */
@Composable
internal fun Line(name: String, modifier: Modifier = Modifier, note: String? = null, end: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 10.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        LineWords(name, note, Modifier.weight(1f))
        end()
    }
}

@Composable
internal fun LineWords(name: String, note: String?, modifier: Modifier = Modifier) {
    Column(modifier, Arrangement.spacedBy(1.dp)) {
        Words(name, style = lineName)
        if (!note.isNullOrBlank()) Words(note, style = lineNote, color = glassColors.ink2)
    }
}

/** A line that is on or off. The whole of it can be pressed. */
@Composable
internal fun SwitchLine(name: String, isOn: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, note: String? = null, isEnabled: Boolean = true) {
    val light = glassColors.lum
    val haptics = rememberLivingGlassHaptics()
    val change = { on: Boolean ->
        haptics.tick()
        onChange(on)
    }
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(isOn, remember { MutableInteractionSource() }, remember(light) { GlassIndication(light, 16.dp) }, isEnabled, Role.Switch, change)
            .heightIn(min = 60.dp)
            .padding(vertical = 10.dp)
            .graphicsLayer { alpha = if (isEnabled) 1f else 0.5f },
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        LineWords(name, note, Modifier.weight(1f))
        LivingGlassSwitch(isOn, change, Modifier.clearAndSetSemantics { }, isEnabled)
    }
}

/** A line that leads further in, or out of the app. [value] is how things stand there. */
@Composable
internal fun DoorLine(
    name: String, onOpen: () -> Unit, modifier: Modifier = Modifier, note: String? = null, value: String? = null,
) {
    Row(
        modifier.fillMaxWidth().glassClickable(16.dp, onClick = onOpen).heightIn(min = 60.dp).padding(vertical = 10.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        LineWords(name, note, Modifier.weight(1f))
        if (!value.isNullOrBlank()) Words(value, Modifier.widthIn(max = 150.dp), lineNote.withNumerals().copy(textAlign = TextAlign.End), glassColors.ink2, lines = 2)
        GlassIcon(GlassIcons.ChevronRight, glassColors.ink2, 16.dp)
    }
}

/** What one is looking at just now, in large letters, with a few words beside it and at most one thing to do about it. */
@Composable
internal fun Moment(name: String, what: String, note: String, modifier: Modifier = Modifier, key: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp)) {
        GroupName(name)
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Words(what, Modifier.alignByBaseline(), type.title2.withNumerals().copy(fontSize = 25.sp, lineHeight = 34.sp), lines = 1)
            Words(note, Modifier.weight(1f).alignByBaseline(), lineNote, glassColors.ink2, lines = 2)
            key?.invoke()
        }
    }
}

/** A sentence that is only there while there is something to say. */
@Composable
internal fun Note(text: String?, modifier: Modifier = Modifier, isWarm: Boolean = false) {
    if (!text.isNullOrBlank()) Words(text, modifier, lineNote, if (isWarm) glassColors.warn else glassColors.ink2)
}

/**
 * Something to write in, under its name. What is [secret] is never shown; [keys] is the keyboard that fits it.
 */
@Composable
internal fun NamedField(
    name: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, hint: String = "", note: String? = null,
    isWarm: Boolean = false, secret: Boolean = false, multi: Boolean = false, keys: KeyboardType = KeyboardType.Text,
) {
    val colors = glassColors
    val words = type.body.copy(color = colors.ink, fontSize = 15.5.sp, lineHeight = 22.sp)
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        Words(name, style = lineNote, color = colors.ink2)
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = name }, textStyle = words, singleLine = !multi, maxLines = if (multi) 5 else 1,
            cursorBrush = SolidColor(colors.lum), visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false, keyboardType = if (secret && !multi) KeyboardType.Password else keys, imeAction = if (multi) ImeAction.Default else ImeAction.Next,
            ),
            decorationBox = { input ->
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).glassWell(colors, 18.dp).padding(horizontal = 16.dp, vertical = 12.dp), Alignment.CenterStart) {
                    if (value.isEmpty()) Words(hint, style = words, color = colors.ink3, lines = 1)
                    input()
                }
            },
        )
        Note(note, isWarm = isWarm)
    }
}

/** What one is looking for. It is quiet until something is written in it. */
@Composable
internal fun SearchField(asked: String, hint: String, onAsk: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = glassColors
    val focus = LocalFocusManager.current
    val words = type.body.copy(color = colors.ink, fontSize = 16.sp, lineHeight = 22.sp)
    BasicTextField(
        asked, onAsk, modifier.fillMaxWidth().semantics { contentDescription = hint }, textStyle = words, singleLine = true, cursorBrush = SolidColor(colors.lum),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        decorationBox = { field ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).glassWell(colors, 24.dp).padding(start = 18.dp, end = 2.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                GlassIcon(GlassIcons.Search, colors.ink2, 18.dp)
                Box(Modifier.weight(1f)) {
                    if (asked.isEmpty()) Words(hint, style = words, color = colors.ink2, lines = 1)
                    field()
                }
                if (asked.isNotEmpty()) RoundKey(GlassIcons.Close, "不找了", {
                    onAsk("")
                    focus.clearFocus()
                })
            }
        },
    )
}
