package dev.kinbridge.ui.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MovingGlassTest {
    private fun veil(speed: Float) =
        GlassPane(0f, 400f, 300f, 500f, 32f, GlassBody.Veil, edge = 100f, speed = speed, movedAt = System.nanoTime())

    private fun written(vararg panes: GlassPane): Pair<FloatArray, FloatArray> {
        val state = GlassSceneState()
        panes.forEachIndexed { i, pane -> state.put(i, pane) }
        val rects = FloatArray(16)
        val bodies = FloatArray(12)
        assertEquals(panes.size, state.writePanes(1f, rects, FloatArray(4), bodies))
        return rects to bodies
    }

    @Test fun aVeilRunsAheadOnlyWhileItsPaneMoves() {
        val pane = veil(2000f).copy(movedAt = 0L)
        assertEquals(70f, pane.lead(now = 20_000_000L), 0.01f)
        assertEquals(-70f, pane.copy(speed = -2000f).lead(now = 20_000_000L), 0.01f)
        assertEquals(0f, pane.lead(now = 80_000_000L), 0f)
    }

    @Test fun aHurryingVeilNeverStandsOutAboveItsPane() {
        for (speed in listOf(-6000f, -1500f, 1500f, 6000f)) {
            val (rects, bodies) = written(veil(speed))
            assertTrue("at $speed", rects[1] >= 400f)
            assertTrue("at $speed", -bodies[0] > 100f)
        }
    }

    @Test fun aVeilIsToldFromOtherGlassByItsSign() {
        val card = GlassPane(0f, 0f, 300f, 200f, 28f, GlassBody.Card)
        val (_, bodies) = written(card, veil(0f))
        assertEquals(GlassBody.Card.density, bodies[0], 0f)
        assertEquals(-100f, bodies[3], 0.01f)
    }
}
