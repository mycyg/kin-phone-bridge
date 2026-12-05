package dev.kinbridge.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeartRateParserTest {
    @Test
    fun parsesUint8AndUint16HeartRateMeasurementPackets() {
        // Flag bit 0 = 0 -> uint8 HR at byte[1]
        assertEquals(86, HeartRateBroadcastClient.parseHeartRateMeasurement(byteArrayOf(0x00, 86)))
        // Flag bit 0 = 1 -> uint16 little-endian HR at byte[1..2] (132 = 0x0084)
        assertEquals(132, HeartRateBroadcastClient.parseHeartRateMeasurement(byteArrayOf(0x01, 0x84.toByte(), 0x00)))
        // Out-of-range or short payloads return null
        assertNull(HeartRateBroadcastClient.parseHeartRateMeasurement(byteArrayOf(0x00)))
        assertNull(HeartRateBroadcastClient.parseHeartRateMeasurement(byteArrayOf(0x00, 0x05)))
    }
}
