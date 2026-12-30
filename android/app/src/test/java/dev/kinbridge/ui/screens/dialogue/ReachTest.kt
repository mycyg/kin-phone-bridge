package dev.kinbridge.ui.screens.dialogue

import dev.kinbridge.ui.DialogueDetent.FULL
import dev.kinbridge.ui.DialogueDetent.HALF
import dev.kinbridge.ui.DialogueDetent.PEEK
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the pane of the conversation comes to rest, on a screen of 800 dp with one pixel to each. */
class ReachTest {
    private val stops = Stops(field = 700f, half = 390f, whole = 40f)
    private fun landing(top: Float, speed: Float = 0f, from: dev.kinbridge.ui.DialogueDetent) = landing(top, speed, from, stops, density = 1f)

    @Test fun aTouchChangesNothing() {
        for (at in listOf(PEEK, HALF, FULL)) assertEquals(at, landing(stops.of(at), from = at))
        assertEquals(HALF, landing(400f, from = HALF))
    }

    @Test fun aThirdOfTheWayIsMeant() {
        assertEquals(HALF, landing(590f, from = PEEK))
        assertEquals(PEEK, landing(650f, from = PEEK))
        assertEquals(FULL, landing(270f, from = HALF))
    }

    @Test fun aFlickGoesOneFurther() {
        assertEquals(HALF, landing(690f, -500f, PEEK))
        assertEquals(FULL, landing(380f, -500f, HALF))
        assertEquals(PEEK, landing(400f, 500f, HALF))
        assertEquals("nothing lies above the whole screen", FULL, landing(40f, -900f, FULL))
    }

    @Test fun aStrongThrowPassesTheMiddle() {
        assertEquals(FULL, landing(640f, -3400f, PEEK))
        assertEquals(PEEK, landing(120f, 3400f, FULL))
    }
}
