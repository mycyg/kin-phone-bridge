package dev.kinbridge.ui.screens.dialogue

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.kinbridge.ui.glass.LivingMotion
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val Lasts = 430
private val Course = CubicBezierEasing(0.45f, 0f, 0.2f, 1f)

/** Your words on their way: they rise out of the field, take their own piece of glass, and settle in the room that was made for them. */
@Stable
internal class Flight {
    var words by mutableStateOf<String?>(null)
        private set

    /** Where they are going to stand, in px of the root. Until that is known they wait where they were written. */
    var to by mutableStateOf<Rect?>(null)
        private set
    private var from = Offset.Zero
    private val sideways = Animatable(1f)
    private val upwards = Animatable(1f)
    private val glass = Animatable(0f)

    /** The words in the list wait until these have landed. */
    val isUp: Boolean get() = words != null

    /** Still where they were written: nothing else may stand there. */
    val isInTheField: Boolean get() = isUp && !isOnItsWay

    var isReduced = false

    /** The row they will belong to. */
    private var row: String? = null
    private var isOnItsWay by mutableStateOf(false)

    /** [at]: the first letter in the field. */
    fun begin(words: String, at: Offset) {
        if (isReduced) return
        this.words = words
        from = at
        to = null
        row = null
        isOnItsWay = false
    }

    /** A new row asks whether these are its words. */
    fun isFor(row: String, said: String): Boolean {
        if (words != said || this.row != null) return false
        this.row = row
        return true
    }

    fun carries(row: String): Boolean = isUp && this.row == row

    fun lands(row: String, at: Rect) {
        if (carries(row) && at.width > 0f) to = at
    }

    fun isOver() {
        words = null
        to = null
    }

    /** Where the glass around them is now, when it reaches [padding] further than the first letter. */
    fun place(padding: Offset): Offset {
        val start = from - padding
        val there = to?.topLeft?.takeIf { isOnItsWay } ?: return start
        return Offset(lerp(there.x, start.x, sideways.value), lerp(there.y, start.y, upwards.value))
    }

    val body: Float get() = if (isOnItsWay) glass.value else 0f

    suspend fun wait() {
        // Whatever keeps them from landing must not keep them from being seen.
        delay(1_200)
        isOver()
    }

    suspend fun fly() {
        sideways.snapTo(1f)
        upwards.snapTo(1f)
        glass.snapTo(0f)
        isOnItsWay = true
        coroutineScope {
            launch {
                sideways.animateTo(0f, keyframes {
                    durationMillis = Lasts
                    0.96f at (Lasts * 0.16f).toInt() using Course
                })
            }
            launch { upwards.animateTo(0f, LivingMotion.Sheet) }
            launch { glass.animateTo(1f, tween((Lasts * 0.5f).toInt(), (Lasts * 0.12f).toInt())) }
        }
        isOver()
    }
}

/** Drawn over everything else in the pane, since the list would cut the words off on their way. */
@Composable
internal fun FlightLayer(flight: Flight, ground: Ground) {
    val words = flight.words ?: return
    val to = flight.to
    LaunchedEffect(words, to == null) { if (to == null) flight.wait() else flight.fly() }
    val home = remember { arrayOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { home[0] = it.positionInRoot() }.clearAndSetSemantics { }) {
        Bubble(
            words,
            Modifier.layout { bubble, _ ->
                val room = ground.width - (40.dp + MineBegins).toPx()
                val all = bubble.measure(Constraints(maxWidth = room.roundToInt().coerceAtLeast(1)))
                layout(all.width, all.height) {
                    val here = coordinates?.positionInRoot() ?: home[0]
                    val at = flight.place(Offset(15.dp.toPx(), 9.dp.toPx())) - here
                    all.place(at.x.roundToInt(), at.y.roundToInt())
                }
            },
            glass = { flight.body },
        )
    }
}
