package dev.kinbridge.ui.screens.presence

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Health
import dev.kinbridge.ui.NowState
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.Fold
import dev.kinbridge.ui.glass.GlassButtonStyle
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.glass.glassClickable
import dev.kinbridge.ui.screens.Hint
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.theme.LivingGlassDimens

/** So long her next thought may be overdue and still come any moment. Later than this nobody can say, and then nothing is said. */
private const val SoonMs = 5 * 60_000L

/** 下次想起 25 分钟后, 上次主动找你 今天 11:02. */
internal fun factsOf(state: NowState, isAsleep: Boolean, now: Long): List<Pair<String, String>> {
    val next = state.nextThought?.takeUnless { isAsleep || state.resting || now - it > SoonMs }
    return Words.mindLines(state.copy(nextThought = next?.coerceAtLeast(now)), now)
}

/** What is on her mind in full, and below it, for whoever wants to know, when she thinks. */
@Composable
internal fun MindPane(state: NowState, health: Health?, since: String?, now: Long, onTalk: () -> Unit, onHouse: () -> Unit) {
    if (since != null) Hint(since)
    Words(state.thought?.text ?: NoThought, style = type.voiceL)
    LivingGlassButton(if (state.thought != null) "和她聊聊这个" else "和她聊聊", onTalk, style = GlassButtonStyle.SOLID)
    if (health?.asleep != null) Trouble(Words.healthSays(health, now), onHouse)
    health?.troubles?.take(2)?.forEach { Trouble(it.title, onHouse) }
    val facts = factsOf(state, health?.asleep != null, now)
    if (facts.isNotEmpty()) Facts(facts)
    val beats = state.beats.mapNotNull { Words.beatSays(it, now) }
    if (beats.isNotEmpty()) Fold("查看详情") { beats.forEach { Hint(it) } }
}

/** Something about her that wants looking after; it leads to where that is done. */
@Composable
private fun Trouble(text: String, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().glassClickable(LivingGlassDimens.RadiusBlock, onClick = onOpen).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassIcon(GlassIcons.Warning, glassColors.warn, 18.dp)
        Words(text, Modifier.weight(1f).padding(horizontal = 10.dp))
        GlassIcon(GlassIcons.ChevronRight, glassColors.ink3, 16.dp)
    }
}
