package dev.kinbridge.ui.screens.presence

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.OwnerAxis
import dev.kinbridge.ui.OwnerAxisName
import dev.kinbridge.ui.OwnerReading
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.art.WaveMeter
import dev.kinbridge.ui.screens.Hint
import dev.kinbridge.ui.word

/** One of your three waves; [axis] is missing as long as there is nothing to show. */
@Immutable
internal data class Wave(val name: OwnerAxisName, val axis: OwnerAxis?)

/** Always three, in the same order. On a day you asked not to be read they are empty. */
internal fun wavesOf(you: OwnerReading?): List<Wave> = OwnerAxisName.entries.map { name -> Wave(name, you?.takeUnless { it.resting }?.axes?.find { it.axis == name }) }

/** How you seem to be: read, not set. */
@Composable
internal fun YouCard(you: OwnerReading?, height: Dp) {
    val waves = wavesOf(you)
    val isEmpty = waves.none { it.axis?.value != null }
    val line = you?.takeIf { isEmpty }?.let(Words::ownerLine)
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp), Arrangement.spacedBy(7.dp, Alignment.CenterVertically)) {
        Micro(Card.YOU.title, Modifier.padding(bottom = 3.dp))
        waves.forEachIndexed { i, wave ->
            key(wave.name) { WaveMeter(wave.name.word, wave.axis?.value, phase = i, height = if (line == null) height * 0.2f else height * 0.16f) }
        }
        if (line != null) Hint(line, lines = 2)
    }
}
