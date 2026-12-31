package dev.kinbridge.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Trait
import dev.kinbridge.ui.TraitState
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import dev.kinbridge.ui.screens.type
import dev.kinbridge.ui.word
import kotlinx.collections.immutable.ImmutableList

/** As many as one reads at once. */
private const val First = 6

/** What she has found out about herself, one sentence each. The one that is not like her can be taken back. */
@Composable
internal fun Traits(traits: ImmutableList<Trait>, isTidying: Boolean, takeBack: (Trait) -> Unit, tidy: () -> Unit, modifier: Modifier = Modifier) {
    val menus = LocalMenus.current
    val (past, active) = traits.partition { it.retired }
    var showsAll by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            GroupName(if (isTidying) "她的性子，正在理一理" else "她的性子")
            if (active.size > 1) RoundKey(GlassIcons.More, "她的性子，更多", {
                menus.open("她的性子") { listOf(MenuItem("把相近的合起来", GlassIcons.Link, isEnabled = !isTidying, act = tidy)) }
            })
        }
        (if (showsAll) active else active.take(First)).forEach { trait ->
            key(trait.ref) {
                Hair()
                TraitLine(trait) { takeBack(trait) }
            }
        }
        if (past.isNotEmpty()) dev.kinbridge.ui.glass.Fold("收回的说法 · ${past.size}") {
            past.forEach { Words(it.text, style = lineNote, color = glassColors.ink2) }
        }
        val more = active.size - First
        if (more > 0 && !showsAll) LivingGlassButton("还有${Words.howMany(more, "条")}", { showsAll = true }, style = GlassButtonStyle.BARE)
    }
}

@Composable
private fun TraitLine(trait: Trait, takeBack: () -> Unit) {
    val menus = LocalMenus.current
    val lines = { listOf(MenuItem("这不像她", GlassIcons.Undo, act = takeBack)) }
    Row(Modifier.fillMaxWidth().holdsMenu(trait.text, lines).padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
            Words(trait.text, style = type.body)
            trait.state?.takeIf { it != TraitState.SETTLED }?.let { Words(it.word, style = lineNote, color = glassColors.ink2) }
        }
        RoundKey(GlassIcons.More, "${trait.text}，更多", { menus.open(trait.text, items = lines) })
    }
}
