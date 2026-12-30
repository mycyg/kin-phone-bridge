package dev.kinbridge.ui.screens.almanac.memory

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.art.MovableLight
import dev.kinbridge.ui.art.keepsTime
import dev.kinbridge.ui.art.rememberArtTime
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.RoundKey
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.panel
import dev.kinbridge.ui.screens.type

/** What stands at the end of the field, and the menu behind it. */
internal class FieldKey(val label: String, val open: () -> Unit)

/**
 * One field for everything she keeps and everything that was said.
 *
 * @param isLooking a light goes along under the words while she looks.
 * @param isLanding a word is on its way here: until it is, the field keeps it back.
 */
@Composable
internal fun SearchField(
    value: TextFieldValue, edit: (TextFieldValue) -> Unit, look: () -> Unit, clear: () -> Unit, isLooking: Boolean, isLanding: Boolean, key: FieldKey?,
    onPlaced: (LayoutCoordinates) -> Unit, modifier: Modifier = Modifier,
) {
    val colors = glassColors
    val style = type.body.copy(fontSize = 16.sp, lineHeight = 24.sp)
    Row(
        modifier.fillMaxWidth().panel(25.dp).glassWell(colors, 25.dp).looks(isLooking).heightIn(min = 50.dp).padding(start = 17.dp, end = 5.dp),
        Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
    ) {
        GlassIcon(GlassIcons.Search, colors.ink2, 18.dp)
        BasicTextField(
            value, edit, Modifier.weight(1f).padding(horizontal = 9.dp, vertical = 12.dp).onGloballyPositioned(onPlaced).semantics { contentDescription = "想找哪件事" },
            singleLine = true, textStyle = style.copy(color = if (isLanding) colors.ink.copy(alpha = 0f) else colors.ink), cursorBrush = SolidColor(colors.lum),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { look() },
            decorationBox = { input ->
                Box {
                    if (value.text.isEmpty()) Words("想找哪件事", style = style, color = colors.ink3, lines = 1)
                    input()
                }
            },
        )
        if (value.text.isNotEmpty()) RoundKey(GlassIcons.Close, "清空", clear)
        if (key != null) Row(
            Modifier.glassKey(colors, 20.dp).glassClickable(20.dp, onClick = key.open).heightIn(min = 40.dp).padding(start = 16.dp, end = 12.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            Words(key.label, style = type.label, lines = 1)
            GlassIcon(GlassIcons.ChevronDown, colors.ink3, 14.dp)
        }
    }
}

/** She is looking. What comes at once comes without it. */
@Composable
private fun Modifier.looks(isLooking: Boolean): Modifier {
    val colors = glassColors
    val share by animateFloatAsState(if (isLooking) 1f else 0f, tween(260, if (isLooking) 160 else 0), label = "looks")
    if (share == 0f && !isLooking) return this
    val time = rememberArtTime(30)
    val light = remember(colors) { MovableLight.straight(0f to colors.lum.copy(alpha = 0f), 0.5f to colors.lum, 1f to colors.lum.copy(alpha = 0f)) }
    return keepsTime(time).graphicsLayer { }.drawBehind {
        val from = 44.dp.toPx()
        val wide = size.width - from - 118.dp.toPx()
        val at = from + (time.seconds / 1.5f % 1f * 1.6f - 0.3f) * wide
        light.along(at - wide * 0.25f, 0f, at + wide * 0.25f, 0f)
        drawRoundRect(light, Offset(from, size.height - 9.dp.toPx()), Size(wide, 1.5.dp.toPx()), CornerRadius(1.dp.toPx()), alpha = 0.9f * share)
    }
}
