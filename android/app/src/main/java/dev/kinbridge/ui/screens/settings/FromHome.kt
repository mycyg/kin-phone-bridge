package dev.kinbridge.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.kinbridge.network.LinkState
import dev.kinbridge.ui.art.Glow
import dev.kinbridge.ui.art.drawGlow
import dev.kinbridge.ui.glass.Again
import dev.kinbridge.ui.glass.Empty
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.label
import kotlinx.coroutines.delay

private const val PatienceMs = 9_000L
private const val GlanceMs = 500L

/**
 * What only the computer at home knows: it is waited for in quiet, and if it cannot come, one sentence
 * says why and what to do.
 *
 * @param isSetUp whether the phone knows the way to her at all; [setUp] leads to where that is done.
 */
@Composable
internal fun <T : Any> FromHome(what: T?, link: LinkState, isSetUp: Boolean, setUp: () -> Unit, again: () -> Unit, lines: Int = 5, content: @Composable (T) -> Unit) {
    if (what != null) return content(what)
    var asked by remember { mutableIntStateOf(0) }
    // Without a net, or with the computer asleep, waiting is of no use, and it is said at once.
    val isHopeless = link == LinkState.PHONE_OFFLINE || link == LinkState.MAC_OFFLINE
    var isLate by remember(asked, isHopeless) { mutableStateOf(false) }
    LaunchedEffect(asked, isHopeless) {
        delay(if (isHopeless) GlanceMs else PatienceMs)
        isLate = true
    }
    when {
        !isSetUp -> Empty("还不知道怎么连上她。", action = "去填好", onAction = setUp)
        link != LinkState.ONLINE && isLate -> Empty(if (link == LinkState.VPS_UNREACHABLE) "没找到她，过一会儿再来看。" else link.label.substringBefore("，") + "，等连上再看。")
        isLate -> Again({
            asked++
            again()
        })
        else -> Waiting(Modifier.padding(top = 12.dp), lines)
    }
}

/** How something is, as a point of light with its word. */
@Composable
internal fun StateWord(word: String, colour: Color, modifier: Modifier = Modifier) {
    val glow = remember(colour) { Glow(colour) }
    Row(modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Spacer(
            Modifier.size(8.dp).drawBehind {
                drawGlow(glow, center.x, center.y, 9.dp.toPx(), 0.5f)
                drawCircle(colour, 3.5.dp.toPx())
            },
        )
        Words(word, style = lineNote, lines = 1)
    }
}
