package dev.kinbridge.ui.screens.almanac.days

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type

private const val Joined = '\u2060'
private const val Space = '\u00A0'

/** 她自己的，每周日 20:00: where it needs two lines, the first ends after a comma and not in the middle of 每周日. */
@Composable
internal fun Phrases(text: String, modifier: Modifier = Modifier, style: TextStyle = type.body, color: Color = glassColors.ink) =
    Words(remember(text) { inPhrases(text) }, modifier.semantics { this.text = AnnotatedString(text) }, style, color)

internal fun inPhrases(text: String): String = buildString {
    text.forEachIndexed { i, letter ->
        append(if (letter == ' ') Space else letter)
        val next = text.getOrNull(i + 1)
        if (next != null && letter !in "，。；" && !(letter.isHighSurrogate() && next.isLowSurrogate())) append(Joined)
    }
}
