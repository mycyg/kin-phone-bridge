package dev.kinbridge.ble

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SosexyProtocolTest {
    @Test
    fun buildsExact12ByteFramesForAllThreeMotors() {
        // Suction 50% (0x32)
        assertArrayEquals(
            byteArrayOf(0x01, 0x01, 0x00, 0x02, 0x00, 0x07, 0x11, 0x32, 0x00, 0x08, 0x11, 0x01),
            SosexyProtocol.buildFrame(ToyChannel.SUCK, 50),
        )
        // Vibration 30% (0x1E)
        assertArrayEquals(
            byteArrayOf(0x01, 0x01, 0x00, 0x02, 0x00, 0x01, 0x11, 0x1E, 0x00, 0x02, 0x11, 0x01),
            SosexyProtocol.buildFrame(ToyChannel.VIBE, 30),
        )
        // EMS 20% (0x14)
        assertArrayEquals(
            byteArrayOf(0x01, 0x01, 0x00, 0x02, 0x00, 0x03, 0x11, 0x14, 0x00, 0x04, 0x11, 0x01),
            SosexyProtocol.buildFrame(ToyChannel.EMS, 20),
        )
        // Out-of-range intensities clamp to 0..100
        assertEquals(0x00.toByte(), SosexyProtocol.buildFrame(ToyChannel.VIBE, -10)[7])
        assertEquals(0x64.toByte(), SosexyProtocol.buildFrame(ToyChannel.VIBE, 150)[7])
    }

    @Test
    fun enforcesLocalSafetyCapsPerChannel() {
        assertEquals(100, ChannelCaps().suck)
        assertEquals(100, ChannelCaps().vibe)
        assertEquals(40, ChannelCaps().ems)
        val caps = ChannelCaps(suck = 90, vibe = 70, ems = 40)
        assertEquals(70, SosexyProtocol.clampIntensity(ToyChannel.VIBE, 95, caps))
        assertEquals(40, SosexyProtocol.clampIntensity(ToyChannel.EMS, 80, caps))
        assertEquals(90, SosexyProtocol.clampIntensity(ToyChannel.SUCK, 95, caps))
        assertEquals(0, SosexyProtocol.clampIntensity(ToyChannel.VIBE, -5, caps))
    }

    @Test
    fun matchesKnownDeviceBroadcastNames() {
        assertTrue(SosexyProtocol.matchesDeviceName("SOSEXY"))
        assertTrue(SosexyProtocol.matchesDeviceName("SOSEXY Pro"))
        assertTrue(SosexyProtocol.matchesDeviceName("Bubblebei"))
        assertFalse(SosexyProtocol.matchesDeviceName("Xiaomi Watch S5"))
        assertFalse(SosexyProtocol.matchesDeviceName(null))
    }

    @Test fun lowerCapsReplaceActiveAndQueuedFramesBeforeKeepaliveAndReconnect() {
        var pumps = 0
        val queue = BleOutputQueue(SosexyProtocol) { pumps++ }
        fun drain(): List<Pair<Int, Int>> {
            val written = mutableListOf<Pair<Int, Int>>()
            while (queue.dispatchNext { written.add(it[5].toInt() to it[7].toInt()) } != null) continue
            return written
        }
        queue.setChannelIntensity(ToyChannel.VIBE, 80, ChannelCaps())
        assertEquals(listOf(1 to 80), drain())
        queue.setChannelIntensity(ToyChannel.EMS, 35, ChannelCaps())
        queue.reclampActiveOutputs(ChannelCaps(vibe = 20, ems = 10))
        assertEquals(3, pumps)
        val immediate = drain()
        assertEquals(2, immediate.size)
        assertEquals(mapOf(1 to 20, 3 to 10), immediate.toMap())
        repeat(2) {
            queue.flushTargets()
            val frames = drain()
            assertEquals(3, frames.size)
            assertEquals(mapOf(1 to 20, 3 to 10, 7 to 0), frames.toMap())
        }
        queue.setChannelIntensity(ToyChannel.SUCK, 60, ChannelCaps(vibe = 0, ems = 5))
        assertEquals(mapOf(1 to 0, 3 to 5, 7 to 60), drain().toMap())
        queue.reclampActiveOutputs(ChannelCaps())
        queue.flushTargets()
        assertEquals(mapOf(1 to 0, 3 to 5, 7 to 60), drain().toMap())
    }
}
