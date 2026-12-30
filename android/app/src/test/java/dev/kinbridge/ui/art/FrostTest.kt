package dev.kinbridge.ui.art

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrostTest {
    private fun clearIn(field: ThawField, progress: Float, warmth: Float = 0f): IntArray {
        val clear = IntArray(field.columns * field.rows)
        field.melt(progress, 40f, 40f, warmth, 0xFFFFFF, clear, IntArray(clear.size))
        return IntArray(clear.size) { clear[it] ushr 24 }
    }

    private fun share(clear: IntArray) = clear.sum() / (255f * clear.size)

    @Test fun itIsWholeAtFirstAndGoneAtLast() {
        val field = ThawField(120f, 160f, seed = 1, wayX = 0.6f, wayY = 0.8f)
        assertEquals(0f, share(clearIn(field, 0f)), 0.01f)
        assertEquals(1f, share(clearIn(field, 1f)), 0.01f)
    }

    @Test fun itMeltsFromTheSideOfTheSun() {
        val field = ThawField(120f, 160f, seed = 1, wayX = 1f, wayY = 0f)
        val clear = clearIn(field, 0.5f)
        var left = 0
        var right = 0
        for (k in clear.indices) if (k % field.columns < field.columns / 2) left += clear[k] else right += clear[k]
        assertTrue("$left against $right", left > right * 4)
    }

    @Test fun moreAndMoreOfItIsClear() {
        val field = ThawField(90f, 90f, seed = 3, wayX = -0.5f, wayY = 0.8f)
        var before = -1f
        for (i in 0..20) {
            val now = share(clearIn(field, i / 20f))
            assertTrue(now >= before)
            before = now
        }
    }

    @Test fun panesInARowMeltAsOneSheet() {
        val first = ThawField(100f, 140f, 1, 1f, 0f, PaneInRow(0f, 316f))
        val last = ThawField(100f, 140f, 2, 1f, 0f, PaneInRow(216f, 316f))
        assertTrue(share(clearIn(first, 0.45f)) > 0.8f)
        assertTrue(share(clearIn(last, 0.45f)) < 0.1f)
    }

    @Test fun aWarmFingerThinsItButOpensNothing() {
        val field = ThawField(120f, 160f, seed = 1, wayX = 0.6f, wayY = 0.8f)
        val warmed = clearIn(field, 0f, warmth = 0.9f)
        assertTrue(warmed.max() in 60..219)
        assertTrue("only near the finger", share(warmed) < 0.35f)
    }

    @Test fun iceGrowsTheSameEveryTime() {
        fun strokes(seed: Int) = ArrayList<Float>().apply { growFerns(120f, 160f, seed) { x, y, toX, toY, wide, clear -> addAll(listOf(x, y, toX, toY, wide, clear)) } }.toFloatArray()
        val once = strokes(4)
        assertTrue("there is something of it", once.size > 6 * 200)
        assertArrayEquals(once, strokes(4), 0f)
        assertTrue(!once.contentEquals(strokes(5)))
    }
}
