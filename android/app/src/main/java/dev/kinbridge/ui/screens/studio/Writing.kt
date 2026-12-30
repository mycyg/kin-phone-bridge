package dev.kinbridge.ui.screens.studio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors

/** A place to write without glass of its own. Words that are put in from outside have the cursor behind them. */
@Composable
internal fun Writing(
    text: String, onChange: (String) -> Unit, style: TextStyle, hint: String, about: String, modifier: Modifier = Modifier, lines: Int = 1, isClosed: Boolean = false,
    options: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default,
) {
    val colors = glassColors
    var held by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    val shown = if (held.text == text) held else TextFieldValue(text, TextRange(text.length)).also { held = it }
    BasicTextField(
        shown, { said ->
            val isNew = said.text != held.text
            held = said
            if (isNew) onChange(said.text)
        },
        modifier.semantics { contentDescription = about }, readOnly = isClosed, singleLine = lines == 1, maxLines = lines, textStyle = style.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.lum), keyboardOptions = options, keyboardActions = actions,
        decorationBox = { field ->
            Box {
                if (text.isEmpty()) Words(hint, style = style, color = colors.ink3, lines = 1)
                field()
            }
        },
    )
}
