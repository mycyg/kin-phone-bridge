package dev.kinbridge.ui.screens.almanac.memory

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.glass.LivingMotion
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.MenuItem
import dev.kinbridge.ui.glass.More
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.glass.holdsMenu
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.withNumerals

/** How a story stands, in a word with its light. */
internal class Standing(val word: String, val colour: Color)

/**
 * A story one can open: its name, how far it came, and inside the whole of it.
 *
 * @param bead something before the name, the glass bead of a chat.
 * @param isNaming its name is being written anew.
 * @param question hangs on it, between its name and what is inside.
 */
@Composable
internal fun StoryRow(
    name: String, under: String, standing: Standing?, isOpen: Boolean, toggle: () -> Unit, menu: () -> List<MenuItem>, isNaming: Boolean, onName: (String?) -> Unit,
    modifier: Modifier = Modifier, bead: (@Composable () -> Unit)? = null, question: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    val colors = glassColors
    val isReduced = LocalReducedMotion.current
    Column(modifier.fillMaxWidth()) {
        Row((if (isNaming) Modifier else Modifier.holdsMenu(name, menu)).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).glassClickable(14.dp, !isNaming, toggle).semantics { stateDescription = if (isOpen) "展开着" else "收着" }
                    .heightIn(min = 56.dp).padding(horizontal = 6.dp, vertical = 10.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                bead?.invoke()
                Column(Modifier.weight(1f)) {
                    val style = if (bead == null) type.body.copy(fontWeight = FontWeight.Medium) else voice
                    if (isNaming) Rewriting(name, "给这件事改个名", style, onName) else Words(name, style = style)
                    if (under.isNotEmpty()) Words(under, Modifier.padding(top = 1.dp), type.small.withNumerals(), colors.ink2, 1)
                }
                standing?.let { StandingSign(it) }
            }
            More(name, items = menu)
        }
        question?.let { Column(Modifier.padding(start = 6.dp, end = 12.dp)) { it() } }
        AnimatedVisibility(
            isOpen,
            enter = if (isReduced) fadeIn(LivingMotion.hush()) else expandVertically(LivingMotion.sizes(273f, 30f)) + fadeIn(tween(220, 60)),
            exit = if (isReduced) fadeOut(LivingMotion.hush()) else shrinkVertically(tween(210)) + fadeOut(tween(LivingMotion.LeaveMs)),
        ) { Column(Modifier.fillMaxWidth().padding(start = 6.dp, end = 10.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp), content = content) }
    }
}

@Composable
private fun StandingSign(standing: Standing) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(7.dp).drawBehind { drawCircle(standing.colour) })
        Words(standing.word, style = type.small, color = glassColors.ink2, lines = 1)
    }
}
