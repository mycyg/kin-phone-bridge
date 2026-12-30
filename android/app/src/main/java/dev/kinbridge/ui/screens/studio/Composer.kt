package dev.kinbridge.ui.screens.studio

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.Helper
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.LocalMenus
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.SendKey
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.glassKey
import dev.kinbridge.ui.glass.glassWell
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type

/** Something about the next words that has to be known before they go, with the key that lets them. */
internal data class Before(val says: String, val key: String, val act: () -> Unit)

/**
 * The field at the foot of a room: whom it is for at the left, one round key at the right, and nothing else.
 *
 * @param people the lines to choose from, or none where there is only one to talk to.
 */
@Composable
internal fun Composer(
    to: Helper, left: Float?, value: String, hint: String, calls: Int, before: Before?, people: () -> List<MenuItem>, onChange: (String) -> Unit, onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = glassColors
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var isFocused by remember { mutableStateOf(false) }
    var known by remember { mutableStateOf(calls) }
    LaunchedEffect(calls) {
        if (calls != known) {
            known = calls
            focus.requestFocus()
            keyboard?.show()
        }
    }
    val haptics = rememberLivingGlassHaptics()
    val rim = animateFloatAsState(if (isFocused) 1f else 0f, tween(200), label = "focus")
    Column(modifier.fillMaxWidth()) {
        // What it said stays readable while the line folds away.
        val last = remember { arrayOfNulls<Before>(1) }
        if (before != null) last[0] = before
        Grows(before != null) { (before ?: last[0])?.let { BeforeLine(it) } }
        Row(
            Modifier.fillMaxWidth().glassWell(colors, 28.dp).drawWithCache {
                val width = 1.5.dp.toPx()
                val line = Stroke(width)
                val round = CornerRadius(28.dp.toPx() - width / 2f)
                onDrawWithContent {
                    drawContent()
                    if (rim.value > 0f) drawRoundRect(colors.lum, Offset(width / 2f, width / 2f), Size(size.width - width, size.height - width), round, line, 0.62f * rim.value)
                }
            }.padding(6.dp),
            Arrangement.spacedBy(4.dp), Alignment.Bottom,
        ) {
            ForWhom(to, left, people)
            Writing(
                value, onChange, type.body.copy(fontSize = 16.sp, lineHeight = 22.sp), hint, hint,
                Modifier.weight(1f).focusRequester(focus).onFocusChanged { isFocused = it.isFocused }.heightIn(min = 44.dp).padding(horizontal = 8.dp, vertical = 11.dp),
                lines = 5, options = KeyboardOptions(KeyboardCapitalization.Sentences),
            )
            SendKey("发出去", value.isNotBlank(), {
                if (value.isBlank()) focus.requestFocus() else {
                    haptics.tick()
                    onSend()
                }
            })
        }
    }
}

@Composable
private fun ForWhom(to: Helper, left: Float?, people: () -> List<MenuItem>) {
    val menus = LocalMenus.current
    val colors = glassColors
    val hasChoice = people().size > 1
    val key = if (!hasChoice) Modifier else Modifier.glassKey(colors, 22.dp).glassClickable(22.dp) { menus.open("说给谁听", items = people) }
    Row(
        key.semantics(mergeDescendants = true) { contentDescription = if (hasChoice) "说给 ${to.name} 听，换一个人" else "说给 ${to.name} 听" }.heightIn(min = 44.dp).padding(start = 8.dp, end = if (hasChoice) 10.dp else 4.dp),
        Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
    ) {
        FaceOf(to, size = 26.dp, left = left)
        Words(to.name, style = type.label, lines = 1)
        if (hasChoice) GlassIcon(GlassIcons.ChevronDown, colors.ink3, 13.dp)
    }
}

@Composable
private fun BeforeLine(before: Before) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp, bottom = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Words(before.says, Modifier.weight(1f), type.label, glassColors.ink2)
        LivingGlassButton(before.key, before.act)
    }
}
