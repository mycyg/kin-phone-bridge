package dev.kinbridge.ui.glass

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.theme.LivingGlassTheme
import kotlinx.coroutines.delay

/** A connection that comes back within this time was never worth a word. */
internal const val ConnectionPatienceMs = 10_000L

/**
 * Says quietly that what one sees may be from before. It appears only when that has been so for ten
 * seconds, goes at once when it is over, and can be pressed to try again.
 *
 * @param words null while everything is well.
 */
@Composable
fun ConnectionSign(words: String?, onAgain: () -> Unit, modifier: Modifier = Modifier) {
    var said by remember { mutableStateOf<String?>(null) }
    val isAway = words != null
    LaunchedEffect(isAway) {
        if (isAway) delay(ConnectionPatienceMs) else said = null
        if (isAway) said = words
    }
    // Once it is up, it keeps up with what is the matter.
    LaunchedEffect(words) { if (said != null && words != null) said = words }
    AnimatedVisibility(said != null, modifier, enter = fadeIn(tween(420)), exit = fadeOut(tween(LivingMotion.LeaveMs))) {
        val colors = LivingGlassTheme.colors
        val type = LivingGlassTheme.typography
        AnimatedContent(said.orEmpty(), transitionSpec = { fadeIn(tween(220, 80)) togetherWith fadeOut(tween(110)) }, label = "connection") { line ->
            Row(
                Modifier.glassClickable(16.dp, onClick = onAgain).semantics { liveRegion = LiveRegionMode.Polite }.heightIn(min = 32.dp).padding(horizontal = 12.dp),
                Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
            ) {
                // Hollow, because nothing shines through it at the moment.
                Spacer(Modifier.size(6.dp).drawBehind { drawCircle(colors.ink2, size.minDimension / 2f - 0.6.dp.toPx(), style = Stroke(1.2.dp.toPx())) })
                BasicText(line, style = type.small.onLight().copy(color = colors.ink2), maxLines = 1)
            }
        }
    }
}
