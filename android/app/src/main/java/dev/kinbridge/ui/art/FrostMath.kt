package dev.kinbridge.ui.art

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/** The ice melts in cells of this many dp; between them it is smooth. */
internal const val FrostCell = 3f
private const val Softness = 0.17f
private const val Roughness = 0.3f

/** Numbers that look like chance and are the same every time. */
internal class Dice(seed: Int) {
    private var state = (seed.toLong() * 7919L + 13L) % 2147483647L

    fun next(): Float {
        state = state * 16807L % 2147483647L
        return state / 2147483647f
    }
}

/** Soft, folded noise, 0..1, as ice breaks along no straight line. */
internal object Rough {
    private const val N = 64
    private val grid = Dice(0).let { dice -> FloatArray(N * N) { dice.next() } }

    private fun cell(i: Int, j: Int) = grid[Math.floorMod(j, N) * N + Math.floorMod(i, N)]

    private fun value(x: Float, y: Float): Float {
        val i = floor(x).toInt()
        val j = floor(y).toInt()
        val u = smooth(x - i)
        val v = smooth(y - j)
        val above = cell(i, j) + (cell(i + 1, j) - cell(i, j)) * u
        val below = cell(i, j + 1) + (cell(i + 1, j + 1) - cell(i, j + 1)) * u
        return above + (below - above) * v
    }

    fun at(x: Float, y: Float): Float {
        val u = value(x * 0.7f + 31f, y * 0.7f + 8f) * 1.5f
        val v = value(x * 0.7f + 4f, y * 0.7f + 19f) * 1.5f
        return value(x + u, y + v) * 0.6f + value(x * 2.1f + v + 11f, y * 2.1f + u + 5f) * 0.29f +
            value(x * 4.1f + 3f, y * 4.1f + 17f) * 0.11f
    }
}

/** One pane in a row of panes that melt as one sheet: how far in it begins, and how wide the row is. In dp. */
internal data class PaneInRow(val from: Float, val across: Float)

/**
 * When each spot of a pane melts: 0 at the corner the sun reaches first, 1 at the far one, with an
 * edge that is never straight. A row for every [FrostCell] dp.
 */
internal class ThawField(width: Float, height: Float, seed: Int, wayX: Float, wayY: Float, row: PaneInRow = PaneInRow(0f, width)) {
    val columns: Int = ceil(width / FrostCell).toInt() + 1
    val rows: Int = ceil(height / FrostCell).toInt() + 1
    private val field = FloatArray(columns * rows)

    init {
        val low = minOf(0f, row.across * wayX) + minOf(0f, height * wayY)
        val high = maxOf(0f, row.across * wayX) + maxOf(0f, height * wayY)
        var k = 0
        for (j in 0 until rows) for (i in 0 until columns) {
            val x = i * FrostCell
            val y = j * FrostCell
            val far = ((row.from + x) * wayX + y * wayY - low) / (high - low).coerceAtLeast(0.001f)
            field[k++] = far + (Rough.at(x / 40f + seed * 9f, y / 40f + seed * 4f) - 0.5f) * Roughness
        }
    }

    /**
     * Writes how clear each spot is into [clear], and into [water] how wet, both 0..255 in the alpha
     * over [colour]. [warmth] is a finger at [warmX], [warmY].
     */
    fun melt(progress: Float, warmX: Float, warmY: Float, warmth: Float, colour: Int, clear: IntArray, water: IntArray) {
        val front = progress * (1f + Softness + Roughness) - (Softness + Roughness) / 2f
        val shine = sin(min(1f, progress * 1.05f) * PI.toFloat()) * 190f * 0.17f
        val rgb = colour and 0xFFFFFF
        for (k in field.indices) {
            var open = smooth((front - field[k]) / Softness + 0.5f)
            if (warmth > 0.01f) {
                val dx = (k % columns) * FrostCell - warmX
                val dy = (k / columns) * FrostCell - warmY
                val thin = exp(-(dx * dx + dy * dy) / 2600f) * warmth * (0.8f + field[k].mod(0.13f) * 2.4f)
                open = maxOf(open, min(0.86f, thin))
            }
            clear[k] = (open * 255f).toInt() shl 24
            // Wettest where it is just melting.
            water[k] = ((4f * open * (1f - open) * shine).toInt() shl 24) or rgb
        }
    }
}

/** One stroke of an ice fern: from, to, how wide and how clear. */
internal fun interface FernPen {
    fun stroke(fromX: Float, fromY: Float, toX: Float, toY: Float, width: Float, alpha: Float)
}

/** In winter a few ferns grow in from three edges of the pane. */
internal fun growFerns(width: Float, height: Float, seed: Int, pen: FernPen) {
    val dice = Dice(seed)

    fun fern(startX: Float, startY: Float, way: Float, length: Float, wide: Float, clear: Float, deep: Int, bend: Float) {
        val joints = maxOf(4, (length / 5f).toInt())
        val step = length / joints
        var x = startX
        var y = startY
        var turn = way
        for (i in 0 until joints) {
            val u = i / joints.toFloat()
            turn += bend / joints + (dice.next() - 0.5f) * 0.03f
            val nextX = x + cos(turn) * step
            val nextY = y + sin(turn) * step
            pen.stroke(x, y, nextX, nextY, wide * (1f - u * 0.75f), clear * (1f - u * 0.6f))
            if (deep > 0 && u > 0.04f) for (side in -1..1 step 2) if (dice.next() > 0.12f) {
                val twig = length * 0.34f * sin(PI.toFloat() * min(1f, u * 0.86f + 0.12f)) * (0.6f + dice.next() * 0.5f)
                fern(nextX, nextY, turn + side * (0.82f + dice.next() * 0.16f), twig, wide * 0.6f, clear * 0.7f, deep - 1, -side * 0.3f)
            }
            x = nextX
            y = nextY
        }
    }

    repeat(15) { i ->
        val u = if (dice.next() < 0.5f) dice.next() * 0.24f else 1f - dice.next() * 0.24f
        val deepDown = height * (0.45f + 0.55f * u)
        val (x, y, way) = when (i % 3) {
            0 -> Triple(u * width, height + 3f, -PI.toFloat() / 2f)
            1 -> Triple(-3f, deepDown, 0f)
            else -> Triple(width + 3f, deepDown, PI.toFloat())
        }
        fern(x, y, way + (dice.next() - 0.5f) * 1.1f, 34f + dice.next() * 62f, 1.1f, 0.5f, 2, (dice.next() - 0.5f) * 1.4f)
    }
}
