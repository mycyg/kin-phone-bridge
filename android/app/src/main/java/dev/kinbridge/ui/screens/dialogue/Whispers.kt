package dev.kinbridge.ui.screens.dialogue

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.art.smooth
import dev.kinbridge.ui.glass.LivingMotion
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** When so much of it is over the words have gone, and their room closes. */
private const val Closes = 0.4f

/** What was whispered, as long as the glass is clouded. Then it goes up like breath, and one line stays that says how long it had been. */
@Stable
internal class Whispers {
    var rows by mutableStateOf<List<TalkRow>>(emptyList())
        private set
    var gone by mutableStateOf<List<LetGo>>(emptyList())
        private set

    /** The row they stand under. */
    var under: String? = null
    private val away = Animatable(0f)
    private var since by mutableLongStateOf(0L)

    suspend fun begin(now: Long) {
        since = now
        rows = emptyList()
        away.snapTo(0f)
    }

    fun hear(said: List<TalkRow>) {
        rows = said
    }

    suspend fun evaporate(now: Long, isReduced: Boolean) {
        if (rows.isEmpty()) return
        val lasts = if (isReduced) LivingMotion.HushMs else 760
        coroutineScope {
            launch { away.animateTo(1f, tween(lasts, easing = LinearEasing)) }
            // The line that stays takes its room while theirs is closing.
            delay((lasts * Closes).toLong())
            leaveATrace(now)
        }
        rows = emptyList()
        away.snapTo(0f)
    }

    /** At once, and with nobody looking: the phone is put away. */
    fun vanish(now: Long) {
        if (rows.isEmpty()) return
        leaveATrace(now)
        rows = emptyList()
    }

    private fun leaveATrace(now: Long) {
        gone = gone + LetGo(now, ((now - since) / 60_000).toInt(), under)
    }

    /** The words go first; then the room they took closes. */
    val air: Modifier = Modifier.layout { measurable, constraints ->
        val all = measurable.measure(constraints)
        val closes = smooth((away.value - Closes) / (1f - Closes))
        val high = (all.height * (1f - closes)).roundToInt()
        layout(all.width, high) {
            all.placeWithLayer(0, high - all.height) {
                val goes = smooth(away.value / 0.5f)
                alpha = 1f - goes
                translationY = -26.dp.toPx() * goes
                scaleX = 1f + 0.03f * goes
                scaleY = scaleX
            }
        }
    }
}
