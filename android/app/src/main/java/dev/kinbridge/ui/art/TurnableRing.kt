package dev.kinbridge.ui.art

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import dev.kinbridge.ui.glass.LocalGlassShare
import dev.kinbridge.ui.glass.LocalReducedMotion
import dev.kinbridge.ui.glass.rememberLivingGlassHaptics
import dev.kinbridge.ui.theme.Season
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A finger may miss the ring by this much, in dp. */
private const val RingReach = 25f

/** A mark draws the light to itself from this many minutes away. */
private const val MarkPull = 11f

/** The day by the finger, [dx], [dy] from the middle of the ring: midnight below, clockwise. */
internal fun minuteAt(dx: Float, dy: Float): Float =
    ((atan2(dy, dx) - PI.toFloat() / 2f) / (2f * PI.toFloat())).mod(1f) * 1440f

/** Where the light rests for a finger at [minute]: on a mark that is near enough, otherwise every five minutes. */
internal fun restingMinute(minute: Float, marks: List<HourMark>): Float {
    val near = marks.minByOrNull { abs(it.hour * 60f - minute) }?.takeIf { abs(it.hour * 60f - minute) <= MarkPull }
    return (near?.let { it.hour * 60f } ?: ((minute / 5f).roundToInt() * 5f)).coerceIn(0f, 1439f)
}

/**
 * The ring of hours with a hand on it. Where it is touched the light runs to, it follows the finger,
 * stays a moment when it is let go (longer on a mark, so that one can go there) and comes home.
 *
 * @param liveHour the hour of the clock.
 * @param onTurn the hour the light stands at while it is away, for the place outside.
 * @param onHome it is back at the present.
 * @param onMark the mark the light lies on, or null: what there is to say about that hour.
 */
@Composable
internal fun TurnableRing(
    liveHour: Float, season: Season, modifier: Modifier, marks: List<HourMark>, onTurn: (Float) -> Unit, onHome: () -> Unit,
    onMark: (HourMark?) -> Unit, strength: () -> Float,
) {
    val haptics = rememberLivingGlassHaptics()
    val scope = rememberCoroutineScope()
    val turn by rememberUpdatedState(onTurn)
    val home by rememberUpdatedState(onHome)
    val tellMark by rememberUpdatedState(onMark)
    val known by rememberUpdatedState(marks)
    val live by rememberUpdatedState(liveHour * 60f)
    val hand = remember { RingHand(scope, liveHour * 60f, { live }, { turn(it) }, { home() }) }
    hand.isStill = LocalReducedMotion.current
    LaunchedEffect(liveHour) { hand.clockAt(liveHour * 60f) }

    fun look(minute: Float) {
        val at = restingMinute(minute, known)
        val mark = known.firstOrNull { abs(it.hour * 60f - at) < 0.5f }
        if (mark != hand.mark) {
            hand.mark = mark
            tellMark(mark)
            if (mark != null) haptics.tick()
        } else if ((at / 60f).toInt() != (hand.goal / 60f).toInt()) haptics.lowTick()
        hand.look(at)
    }

    val around = LocalGlassShare.current
    HourRing(
        hour = { hand.minute / 60f }, now = liveHour, season = season, marks = marks, strength = { strength() * around() },
        modifier = modifier
            .pointerInput(hand) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val middle = size.width / 2f
                    val ring = middle * 2f * BeadShareInRing * RingAt
                    val far = hypot(down.position.x - middle, down.position.y - size.height / 2f)
                    if (abs(far - ring) > RingReach * density) return@awaitEachGesture
                    down.consume()
                    var last = minuteAt(down.position.x - middle, down.position.y - size.height / 2f)
                    look(last)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        val minute = minuteAt(change.position.x - middle, change.position.y - size.height / 2f)
                        // The day ends at midnight; the light does not jump over it.
                        if (abs(minute - last) > 720f) continue
                        last = minute
                        look(minute)
                    }
                    hand.letGo(if (hand.mark != null) 4200L else 1500L) { tellMark(null) }
                }
            }
            .clearAndSetSemantics {
                contentDescription = "一天的钟点"
                stateDescription = listOfNotNull(clockWords(hand.goal / 60f), hand.mark?.label?.takeIf { it.isNotBlank() }).joinToString("，")
                progressBarRangeInfo = ProgressBarRangeInfo(hand.goal, 0f..1439f)
                setProgress {
                    look(it)
                    hand.letGo(6000L) { tellMark(null) }
                    true
                }
            },
    )
}

/** Where the light on the ring is, in minutes, and the way it takes. */
@Stable
internal class RingHand(
    private val scope: CoroutineScope, start: Float, private val now: () -> Float, private val turn: (Float) -> Unit, private val home: () -> Unit,
) {
    private val light = Chase(start, scope, near = 0.4f) { turn(it.coerceIn(0f, 1439.9f) / 60f) }
    private var leaving: Job? = null
    private var isAway = false
    var isStill = false
    var mark by mutableStateOf<HourMark?>(null)
    var goal by mutableFloatStateOf(start)
        private set

    val minute: Float get() = light.value

    fun clockAt(minute: Float) {
        if (isAway) return
        goal = minute
        light.jump(minute)
    }

    /** Far away the light runs there in a quarter of a second; under a moving finger it keeps up. */
    fun look(minute: Float) {
        leaving?.cancel()
        isAway = true
        val isFar = abs(minute - light.value) > 40f
        goal = minute
        go(minute, if (isFar) Pull(230f, 29f) else Pull(1300f, 70f))
    }

    fun letGo(staysMs: Long, onLeave: () -> Unit) {
        leaving?.cancel()
        leaving = scope.launch {
            delay(staysMs)
            mark = null
            onLeave()
            goal = now()
            go(now(), Pull(120f, 20f)) {
                isAway = false
                home()
            }
        }
    }

    private fun go(to: Float, pull: Pull, onThere: () -> Unit = {}) {
        if (!isStill) return light.to(to, pull, onThere)
        light.jump(to)
        turn(to / 60f)
        onThere()
    }
}
