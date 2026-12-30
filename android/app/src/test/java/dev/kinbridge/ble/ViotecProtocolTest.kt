package dev.kinbridge.ble

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.runTest

class ViotecProtocolTest {
    private fun hex(s: String): ByteArray {
        val clean = s.replace(" ", "")
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    @Test
    fun matchesOfficialCapturedModeFramesAndUuids() {
        val start = ViotecProtocol.buildModePayload(mode = 1, mode1 = 0, gear = 1)
        val stop = ViotecProtocol.stopModePayload()
        val gear5 = ViotecProtocol.buildModePayload(mode = 0, mode1 = 0, gear = 5)

        assertArrayEquals(hex("1AA10000000000000100010000000100"), start)
        assertArrayEquals(hex("1AA10000000000000000010000000100"), stop)
        assertArrayEquals(hex("1AA10000000000000000050000000100"), gear5)

        assertEquals(
            "00010000-0001-0001-0000-00000000A11A",
            ViotecProtocol.serviceUuidStringFromPayload(start),
        )
        assertEquals(
            "00010000-0001-0000-0000-00000000A11A",
            ViotecProtocol.serviceUuidStringFromPayload(stop),
        )
    }

    @Test
    fun matchesOfficialCapturedStrengthFramesAndUuids() {
        val mid = ViotecProtocol.buildStrengthPayload(0x6A)
        val zero = ViotecProtocol.stopStrengthPayload()

        assertArrayEquals(hex("1AA1000000000000F0F06A0000000100"), mid)
        assertArrayEquals(hex("1AA1000000000000F0F0000000000100"), zero)

        assertEquals(
            "00010000-006A-F0F0-0000-00000000A11A",
            ViotecProtocol.serviceUuidStringFromPayload(mid),
        )
        assertEquals(
            "00010000-0000-F0F0-0000-00000000A11A",
            ViotecProtocol.serviceUuidStringFromPayload(zero),
        )
    }

    @Test
    fun encodesMotor2AndLittleEndianTimerCorrectly() {
        val payload = ViotecProtocol.buildModePayload(mode = 2, mode1 = 3, gear = 4, timerSeconds = 300)
        assertEquals(16, payload.size)
        // 300 = 0x00012C -> little-endian bytes 2C 01 00
        assertArrayEquals(hex("1AA10000000000000203042C01000100"), payload)
        val uuidStr = ViotecProtocol.serviceUuidStringFromPayload(payload)
        assertEquals(36, uuidStr.length)
        assertEquals(listOf(8, 4, 4, 4, 12), uuidStr.split("-").map { it.length })
        assertEquals(uuidStr.lowercase(), ViotecProtocol.serviceUuidFromPayload(payload).toString())
    }

    @Test
    fun rejectsInvalidParameters() {
        fun assertThrowsArg(block: () -> Unit) {
            var threw = false
            try {
                block()
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue(threw)
        }
        assertThrowsArg { ViotecProtocol.buildModePayload(mode = -1, gear = 1) }
        assertThrowsArg { ViotecProtocol.buildModePayload(mode = 10, gear = 1) }
        assertThrowsArg { ViotecProtocol.buildModePayload(mode = 1, mode1 = 10, gear = 1) }
        assertThrowsArg { ViotecProtocol.buildModePayload(mode = 1, gear = 0) }
        assertThrowsArg { ViotecProtocol.buildModePayload(mode = 1, gear = 6) }
        assertThrowsArg { ViotecProtocol.buildModePayload(mode = 1, gear = 1, timerSeconds = 0x1000000) }
        assertThrowsArg { ViotecProtocol.buildStrengthPayload(-1) }
        assertThrowsArg { ViotecProtocol.buildStrengthPayload(256) }
        assertThrowsArg { ViotecProtocol.serviceUuidStringFromPayload(ByteArray(15)) }
    }

    @Test
    fun enforcesSafetyCapsOnGearAndStrength() {
        assertEquals(0, ViotecProtocol.intensityToGear(0))
        assertEquals(1, ViotecProtocol.intensityToGear(1))
        assertEquals(1, ViotecProtocol.intensityToGear(20))
        assertEquals(3, ViotecProtocol.intensityToGear(60))
        assertEquals(5, ViotecProtocol.intensityToGear(100))

        assertEquals(3, ViotecProtocol.clampGear(5, 60))
        assertEquals(0, ViotecProtocol.clampGear(2, 0))
        assertEquals(153, ViotecProtocol.clampStrength(255, 60))
        assertEquals(0, ViotecProtocol.clampStrength(120, 0))

        assertFalse(ViotecStateDto().isRunning())
        assertTrue(ViotecStateDto(kind = "mode", mode = 1, gear = 1).isRunning())
        assertTrue(ViotecStateDto(kind = "strength", strength = 40).isRunning())
    }

    @Test fun stopAlwaysSendsBothFramesInOrderThenStopsAdvertising() = runTest {
        for (firstOk in listOf(true, false, null)) {
            val events = mutableListOf<Pair<List<Byte>, Int>>()
            val controller = ViotecAdvertController(this, { frame, duration ->
                events += frame.toList() to duration
                if (events.size == 1) firstOk ?: error("advertiser unavailable") else true
            }, { events += emptyList<Byte>() to 0 })
            controller.stopAllNow()
            assertEquals(listOf(
                hex("1AA10000000000000000010000000100").toList() to 2000,
                hex("1AA1000000000000F0F0000000000100").toList() to 1000,
                emptyList<Byte>() to 0,
            ), events)
        }
    }

    @Test fun allTimerBytesAndPercentageBoundariesMatchTheWireContract() {
        val mode = ViotecProtocol.buildModePayload(1, timerSeconds = 0x010203)
        val strength = ViotecProtocol.buildStrengthPayload(1, timerSeconds = 0x010203)
        for (frame in listOf(mode, strength)) assertArrayEquals(byteArrayOf(3, 2, 1), frame.copyOfRange(11, 14))
        for ((cap, gear) in listOf(0 to 0, 1 to 1, 19 to 1, 20 to 1, 21 to 2, 30 to 2, 39 to 2,
            40 to 2, 41 to 3, 60 to 3, 99 to 5, 100 to 5)) {
            assertEquals(gear, ViotecProtocol.clampGear(5, cap))
        }
        for (cap in 0..100) {
            assertEquals(cap * 255 / 100, ViotecProtocol.clampStrength(255, cap))
            for (value in 0..100) {
                assertEquals(minOf(value, cap) * 255 / 100, ViotecProtocol.intensityToStrength(value, cap))
            }
        }
        assertEquals(76, ViotecProtocol.intensityToStrength(100, 30))
        assertEquals(153, ViotecProtocol.intensityToStrength(100, 60))
        assertEquals(255, ViotecProtocol.intensityToStrength(100, 100))
    }

    @Test fun reducedStrengthPreemptsTheRunningAndQueuedAdvertisements() = runTest {
        val strengths = mutableListOf<Int>()
        val controller = ViotecAdvertController(this, { frame, _ ->
            strengths.add(frame[10].toInt() and 255)
            true
        }, {})
        controller.enqueueStrength(200, 180_000)
        testScheduler.runCurrent()
        controller.enqueueStrength(190)
        controller.enqueueStrength(76, immediate = true)
        testScheduler.runCurrent()
        assertEquals(listOf(200, 76), strengths)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(200, 76), strengths)
    }

    @Test fun stopPreemptsTheHoldPeriodOfAnActiveAdvertisement() = runTest {
        val frames = mutableListOf<List<Byte>>()
        val controller = ViotecAdvertController(this, { frame, _ ->
            frames.add(frame.toList())
            true
        }, {})
        controller.enqueueStrength(180, durationMs = 180_000)
        yield()
        assertEquals(1, frames.size)
        val stop = launch { controller.stopAllNow() }
        testScheduler.runCurrent()
        assertEquals(hex("1AA10000000000000000010000000100").toList(), frames.last())
        stop.join()
        assertEquals(listOf(
            hex("1AA1000000000000F0F0B40000000100").toList(),
            hex("1AA10000000000000000010000000100").toList(),
            hex("1AA1000000000000F0F0000000000100").toList(),
        ), frames)
    }
}
