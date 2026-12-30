package dev.kinbridge.ui.screens.studio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.screens.glassColors

/** A name that is changed where it stands. [onDone] gets the new one, or null when it stays as it was. */
@Composable
internal fun NameField(name: String, style: TextStyle, onDone: (String?) -> Unit, modifier: Modifier = Modifier) {
    val colors = glassColors
    var value by remember { mutableStateOf(TextFieldValue(name, TextRange(0, name.length))) }
    var hadFocus by remember { mutableStateOf(false) }
    var isOver by remember { mutableStateOf(false) }
    val done by rememberUpdatedState(onDone)
    val focus = remember { FocusRequester() }
    fun end(keep: Boolean) {
        if (isOver) return
        isOver = true
        val said = value.text.trim().replace(Regex("\\s+"), " ")
        done(said.takeIf { keep && it.isNotEmpty() && it != name })
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Put away with the keyboard, it is done as well.
    val hasKeyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var hadKeyboard by remember { mutableStateOf(false) }
    LaunchedEffect(hasKeyboard) { if (hasKeyboard) hadKeyboard = true else if (hadKeyboard) end(keep = true) }
    BackHandler { end(keep = false) }
    BasicTextField(
        value, { value = it.copy(text = it.text.replace("\n", "")) },
        modifier
            .focusRequester(focus)
            .onFocusChanged {
                if (it.isFocused) hadFocus = true else if (hadFocus) end(keep = true)
            }
            .semantics { contentDescription = "新名字" }
            .glassWell(colors, 11.dp)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        textStyle = style.copy(color = colors.ink), cursorBrush = SolidColor(colors.lum), maxLines = 3,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { end(keep = true) },
    )
}
