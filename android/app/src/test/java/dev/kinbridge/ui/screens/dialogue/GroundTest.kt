package dev.kinbridge.ui.screens.dialogue

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.DialogueDetent
import dev.kinbridge.ui.glass.ShellSpace
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where everything lies on a phone of 400 by 900 dp with one pixel to each. */
class GroundTest {
    private class Keyboard(var high: Int = 0) : WindowInsets {
        override fun getBottom(density: Density) = high
        override fun getTop(density: Density) = 0
        override fun getLeft(density: Density, layoutDirection: LayoutDirection) = 0
        override fun getRight(density: Density, layoutDirection: LayoutDirection) = 0
    }

    private val scope = MainScope()
    private val keyboard = Keyboard()
    private val reach = Reach(scope, LazyListState())
    private val ground = Ground(reach, Density(1f), keyboard, ShellSpace(head = 40.dp, dockFoot = 20.dp)).apply { measure(IntSize(400, 900)) }

    @After fun over() = scope.cancel()

    private fun pullTo(top: Float) = reach.follow(top - reach.top)

    @Test fun closedItIsTheFieldOverTheDock() {
        assertEquals(DialogueDetent.PEEK, reach.detent)
        assertEquals("on the dock, with a gap", 900f - 88f, ground.bottom, 0.01f)
        assertEquals(60f, ground.bottom - ground.top, 0.01f)
        assertEquals(14f to 386f, ground.left to ground.right)
        assertEquals(0f, reach.open, 0f)
    }

    @Test fun halfWayItIsAPaneAndOverAllTheScreenItHasNoEdge() {
        pullTo(reach.stops.half)
        assertEquals(1f to 0f, reach.open to reach.past)
        assertEquals(8f, ground.left, 0.01f)
        pullTo(reach.stops.whole)
        assertEquals(1f, reach.past, 0f)
        assertTrue(ground.left < 0f && ground.top < 0f && ground.right > 400f && ground.bottom > 900f)
        assertEquals("words begin below the clock", 42f, ground.headTop, 0.01f)
    }

    @Test fun whatIsWrittenIsAsWideAtEveryHeight() {
        val wide = ground.width
        for (top in listOf(700f, 500f, 436f, 200f, 42f)) {
            pullTo(top)
            assertEquals(wide, ground.width, 0.001f)
        }
    }

    @Test fun theFieldSitsOnTheKeyboard() {
        pullTo(reach.stops.whole)
        val before = ground.fieldBottom
        keyboard.high = 300
        assertEquals(900f - 300f - 8f, ground.fieldBottom, 0.01f)
        assertTrue("and what was said goes up with it", ground.hidden > 0f && ground.fieldBottom < before)
    }

    @Test fun aLetterOfManyLinesGrowsUpwards() {
        val foot = ground.fieldBottom
        ground.fieldIs(120f)
        assertEquals(foot, ground.fieldBottom, 0.01f)
        assertEquals(foot - 120f, ground.fieldTop, 0.01f)
        assertEquals("the glass goes along", 132f, ground.bottom - ground.top, 0.01f)
    }

    @Test fun pastItsEndsItGivesWayLessAndLess() {
        pullTo(reach.stops.whole)
        reach.follow(-100f)
        val first = reach.stops.whole - reach.top
        reach.follow(-100f)
        val second = reach.stops.whole - reach.top
        assertTrue(first in 1f..99f && second - first < first)
    }

    @Test fun onATabletItStaysAPane() {
        ground.measure(IntSize(1000, 900))
        pullTo(reach.stops.whole)
        assertTrue(ground.left > 0f && ground.right < 1000f)
        assertEquals(640f - 16f, ground.width, 0.01f)
    }
}
