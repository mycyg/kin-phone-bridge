package dev.kinbridge.ui.screens.presence

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kinbridge.ui.MoodLine
import dev.kinbridge.ui.art.TraceRow
import dev.kinbridge.ui.glass.Title
import dev.kinbridge.ui.glass.Waiting
import dev.kinbridge.ui.glass.onLight
import dev.kinbridge.ui.screens.type

/** How today is unlike her other days. What she says of it herself stands under the bead and not here again. */
@Composable
internal fun MoodCard(sentence: String?, lines: List<MoodLine>, isRead: Boolean) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp), Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
        if (sentence != null) Title(sentence, type.title3.copy(fontSize = 16.sp, lineHeight = 21.sp).onLight(), Modifier.padding(bottom = 4.dp), lines = 2)
        else Micro(Card.MOOD.title)
        lines.take(if (readsLarge()) 3 else 4).forEach { line -> key(line.key) { TraceRow(line.name, line.value, usual = line.usual) } }
        if (!isRead) Waiting(lines = 4)
    }
}
