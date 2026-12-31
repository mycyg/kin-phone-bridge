package dev.kinbridge.ui.screens.almanac.memory

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type

private val gaps = Regex("\\s+")

/**
 * A sentence becomes a field in its own place and in its own letters. Done, and also going elsewhere,
 * keeps it; back leaves it as it was.
 *
 * @param onDone the new words, or null when they are the old ones.
 */
@Composable
internal fun Rewriting(text: String, label: String, style: TextStyle, onDone: (String?) -> Unit, modifier: Modifier = Modifier) {
    var field by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    var isOver by remember { mutableStateOf(false) }
    var hasBegun by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    fun end(keeps: Boolean) {
        if (isOver) return
        isOver = true
        val said = field.text.replace(gaps, " ").trim()
        onDone(said.takeIf { keeps && it.isNotEmpty() && it != text })
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BackHandler { end(false) }
    BasicTextField(
        field, { field = it.copy(text = it.text.replace('\n', ' ')) },
        modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { if (it.isFocused) hasBegun = true else if (hasBegun) end(true) }
            .glassWell(glassColors, 12.dp).padding(horizontal = 10.dp, vertical = 6.dp).semantics { contentDescription = label },
        textStyle = style.copy(color = glassColors.ink), cursorBrush = SolidColor(glassColors.lum),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { end(true) },
    )
}

/** One sentence before something that cannot be undone: it names what is lost. It hangs on the thing itself. */
@Composable
internal fun Question(text: String, yes: String, onYes: () -> Unit, onNo: () -> Unit, modifier: Modifier = Modifier, isBusy: Boolean = false) {
    val isReduced = LocalReducedMotion.current
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    BackHandler(!isBusy) { onNo() }
    AnimatedVisibility(shown, enter = if (isReduced) fadeIn(LivingMotion.hush()) else expandVertically(LivingMotion.sizes(273f, 30f)) + fadeIn(tween(200, 60))) {
        Column(modifier.padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
            Words(text, style = type.body, color = glassColors.ink2)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LivingGlassButton(yes, onYes, enabled = !isBusy)
                LivingGlassButton("取消", onNo, style = GlassButtonStyle.BARE, enabled = !isBusy)
            }
        }
    }
}
