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
        val caps = ChannelCaps(suck = 90, vibe = 100, ems = 40)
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
}
