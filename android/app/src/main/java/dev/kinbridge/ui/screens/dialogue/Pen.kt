package dev.kinbridge.ui.screens.dialogue

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** So many letters behind what has arrived: the end of a paragraph can then be set right before anybody sees it. */
private const val Behind = 4f

/** Over so many letters the ink comes up. */
internal const val Soft = 9f

/** Letters a second when there is no hurry; the more has piled up, the faster. */
private const val Pace = 24f
private const val CatchUp = 1.7f

private const val LongRest = 0.19f
private const val ShortRest = 0.08f
private const val FullStops = "。！？!?…"
private const val Commas = "，、；：,;:—"

/**
 * Her pen. What she says is set in its lines as it arrives, but not seen yet; the pen passes over it at the pace of somebody writing, and the ink
 * comes up behind it. So no letter ever changes its place, and the glass opens one line at a time.
 */
internal class Pen(begin: Float = 0f) {
    /** The letter she is at, counted from the first. */
    var at = begin
        private set
    private var rests = 0f

    /** One moment further. [isWhole]: this is all of it. */
    fun step(seconds: Float, text: String, isWhole: Boolean) {
        val length = text.length
        val goal = if (isWhole) length + Soft else max(at, length - Behind)
        if (rests > 0f) {
            rests -= seconds
            return
        }
        if (at >= goal) return
        val waiting = max(0f, length - at)
        val before = floor(at).toInt()
        at = min(goal, at + (Pace + waiting * CatchUp) * min(seconds, 0.25f))
        if (waiting >= 120f) return
        val rest = (before until min(length, floor(at).toInt())).maxOfOrNull { restAt(text[it]) } ?: 0f
        rests = rest * (1f - waiting / 120f)
    }

    fun isDone(text: String, isWhole: Boolean): Boolean = isWhole && at >= text.length + Soft

    private fun restAt(letter: Char): Float = if (letter in FullStops) LongRest else if (letter in Commas) ShortRest else 0f
}

/** How much ink there is on [letter] when the pen is at [at]. */
internal fun inkOn(letter: Float, at: Float): Float = ((at - letter) / Soft).coerceIn(0f, 1f)
