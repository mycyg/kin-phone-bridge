package dev.kinbridge.ui.glass

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellTest {
    @Test fun theDockStandsClearOfTheKeysOfTheSystem() {
        assertEquals(56.dp, dockFoot(bar = 48.dp, keys = 48.dp))
        assertEquals("a gesture bar may show below it", 18.dp, dockFoot(bar = 24.dp, keys = 0.dp))
        assertEquals(14.dp, dockFoot(bar = 0.dp, keys = 0.dp))
    }

    @Test fun fieldAndDockKeepTheirDistance() {
        val space = ShellSpace(dockFoot = 20.dp)
        assertEquals(8.dp, space.fieldFoot - space.dockTop)
        assertTrue(space.foot > space.dockTop)
        assertTrue(space.fieldTop > space.fieldFoot)
    }

    @Test fun herPlaceIsAtTheEndOfTheDock() {
        val phone = berth(393.dp, 873.dp, ShellSpace(dockFoot = 56.dp))
        assertEquals(393f - 14f - 29f, phone.x, 1.5f)
        assertEquals(873f - 56f - 29f, phone.y, 1.5f)
        val tablet = berth(1000.dp, 800.dp, ShellSpace(dockFoot = 14.dp))
        assertEquals("the dock does not grow on for ever", 500f + 237f - 29f, tablet.x, 1.5f)
    }

    @Test fun theLensLandsWhereItWasHeadingFor() {
        assertEquals(1, landing(middle = 1.6f, speed = 0f, count = 4))
        assertEquals(2, landing(middle = 1.6f, speed = 9f, count = 4))
        assertEquals(0, landing(middle = 1.6f, speed = -20f, count = 4))
        assertEquals(3, landing(middle = 3.9f, speed = 60f, count = 4))
    }

    @Test fun whatIsPulledTooFarGivesLessAndLess() {
        val first = rubber(10f, 100f)
        val second = rubber(20f, 100f) - first
        assertTrue(first in 4f..6f)
        assertTrue(second < first)
        assertEquals(-first, rubber(-10f, 100f), 1e-4f)
        assertEquals(0f, rubber(0f, 100f), 0f)
        assertTrue("never further than its measure", rubber(100_000f, 100f) < 100f)
    }

    @Test fun theBrightRimIsOnTheSideOfTheSun() {
        assertEquals(180f, computeRimAngleDeg(0.5f, 0.1f), 0.01f)
        assertTrue("sun on the left", computeRimAngleDeg(0.2f, 0.3f) < 180f)
        assertTrue("sun on the right", computeRimAngleDeg(0.8f, 0.3f) > 180f)
    }

    @Test fun daylightGoesInSteps() {
        assertEquals(0f, daylightAt(-20.0), 0f)
        assertEquals(1f, daylightAt(30.0), 0f)
        assertTrue(daylightAt(-1.0) in 0.3f..0.7f)
        assertEquals(daylightAt(-1.0), daylightAt(-1.01), 0f)
    }

    @Test fun aRimStaysConcentricOnAPill() {
        assertEquals(28f, insetRadius(999f, Size(300f, 58f), 1f), 0.01f)
        assertEquals(19f, insetRadius(20f, Size(300f, 58f), 1f), 0.01f)
        assertEquals(0f, insetRadius(1f, Size(300f, 58f), 4f), 0f)
    }

    @Test fun anEmptyMenuDoesNotOpen() {
        val menus = MenuState()
        menus.open("此刻", emptyList())
        assertNull(menus.menu)
        menus.open("此刻", listOf(MenuItem("写给她")))
        assertNotNull(menus.menu)
        menus.close()
        assertNull(menus.menu)
    }

    @Test fun sayingTheSameTwiceSaysItOnce() {
        val notices = ToastHostState()
        assertEquals(notices.show("记下了"), notices.show("记下了"))
        assertNotEquals(notices.show("记下了"), notices.show("没有网"))
        assertEquals("没有网", notices.current?.text)
    }

    @Test fun onlyTwoMessagesAtOnceAndTheThirdSettlesTheFirst() {
        val notices = ToastHostState()
        val settled = ArrayList<String>()
        for (name in listOf("一", "二", "三")) notices.offer(name, onGone = { settled += name }) { settled += "$name 撤销" }
        assertEquals(listOf("一"), settled)
        assertEquals("三", notices.current?.text)
        notices.clear()
        assertEquals(listOf("一", "二", "三"), settled)
    }

    @Test fun whatWasTakenBackIsNotSettledAsWell() {
        val notices = ToastHostState()
        val heard = ArrayList<String>()
        notices.offer("移走了", onGone = { heard += "移走" }) { heard += "放回" }
        notices.act(notices.current!!)
        assertEquals(listOf("放回"), heard)
        assertNull(notices.current)
    }

    @Test fun everySignCanBeRead() {
        val signs = listOf(
            GlassIcons.Presence, GlassIcons.Almanac, GlassIcons.Studio, GlassIcons.Settings, GlassIcons.Back, GlassIcons.ChevronRight, GlassIcons.More, GlassIcons.Voice,
        )
        for (sign in signs) assertTrue(sign.name, sign.root.size > 0)
    }
}
