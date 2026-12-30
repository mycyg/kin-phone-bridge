package dev.kinbridge.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import dev.kinbridge.network.BridgeClient
import dev.kinbridge.network.ToyManualDeltaDto
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import dev.kinbridge.service.CompanionPatternRunner
import dev.kinbridge.service.CompanionUiState

class PatternEngineTest {
    @Test
    fun wavePatternHitsLowAtZeroAndHighAtHalfPeriod() {
        val spec = PatternSpec(type = "wave", high = 80, low = 20, periodMs = 4000, durationSec = 30)
        assertEquals(20, PatternEngine.evaluate(spec, elapsedMs = 0L, cap = 100))
        assertEquals(80, PatternEngine.evaluate(spec, elapsedMs = 2000L, cap = 100))
        assertEquals(50, PatternEngine.evaluate(spec, elapsedMs = 1000L, cap = 100))
    }

    @Test
    fun pulseAndClimbRespectSafetyCapAndDurationAutoZero() {
        val pulse = PatternSpec(type = "pulse", high = 90, low = 10, periodMs = 2000, durationSec = 10)
        assertEquals(40, PatternEngine.evaluate(pulse, elapsedMs = 200L, cap = 40))
        assertEquals(10, PatternEngine.evaluate(pulse, elapsedMs = 1200L, cap = 40))
        assertNull(PatternEngine.evaluate(pulse, elapsedMs = 10_000L, cap = 40))

        val climb = PatternSpec(type = "climb", high = 100, low = 0, periodMs = 10_000, durationSec = null)
        assertEquals(50, PatternEngine.evaluate(climb, elapsedMs = 5000L, cap = 100))
        val timed = climb.copy(durationSec = 20)
        assertEquals(40, PatternEngine.evaluate(timed, 9999, 40))
        assertEquals(40, PatternEngine.evaluate(timed, 19999, 40))
        assertNull(PatternEngine.evaluate(timed, 20000, 40))
        for (ms in listOf(0L, 5000L, 9999L, 19999L)) assertEquals(0, PatternEngine.evaluate(timed, ms, 0))
    }

    @Test fun manualDeltaKeepsRequiredPeakAndExplicitPatternClears() {
        val delta = ToyManualDeltaDto(patterns = mapOf("vibe" to PatternSpec("wave"), "ems" to null))
        val body = BridgeClient.json.encodeToString(delta)
        assertEquals(Json.parseToJsonElement("""{"patterns":{"vibe":{"type":"wave","high":50,"low":0,"period_ms":4000},"ems":null}}"""),
            Json.parseToJsonElement(body))
    }

    private class Recorder(val type: ToyType, val ch: ToyChannel) {
        val starts = mutableMapOf(ch to 100L)
        val writes = mutableListOf<String>()
        val priority = mutableListOf<Boolean>()
        val dirty = mutableListOf<Pair<ToyChannel, Boolean>>()
        val deltas = mutableListOf<String>()
        var state = CompanionUiState(toyType = type, suck = 60, vibe = 80, ems = 35,
            patterns = mapOf(ch to PatternSpec("pulse", high = 80, low = 50, durationSec = 1)),
            viotec = if (type == ToyType.SOSEXY) ViotecStateDto() else ViotecStateDto("mode", 2, 3, 4))
        val runner = CompanionPatternRunner(starts, { state }, { state = it(state) },
            setIntensity = { channel, value, _ -> writes.add("$channel=$value") },
            reclampBle = { writes.add("caps=${it.vibe}") },
            enqueueMode = { mode, mode1, gear, _, immediate ->
                priority.add(immediate)
                writes.add("mode=$mode/$mode1/$gear") },
            enqueueStrength = { strength, _, immediate ->
                priority.add(immediate)
                writes.add("strength=$strength") },
            stopAllNow = { writes.add("stop") },
            markDirty = { channel, viotec -> dirty.add(channel to viotec) },
            scheduleDelta = { deltas.add(it) }, log = {})
    }

    @Test fun expiryDispatchesZeroOrStopAndClearsTheActiveChannelOnce() {
        for (type in ToyType.entries) for (ch in ToyChannel.entries) {
            val viotec = type == ToyType.VIOTEC_V217
            if (viotec && ch != ToyChannel.VIBE) continue
            val r = Recorder(type, ch)
            r.runner.tick(1099L, type, ChannelCaps(), false, 1)
            assertEquals(emptyList<String>(), r.writes)
            assertEquals(100L, r.starts[ch])
            repeat(2) { r.runner.tick(1100L, type, ChannelCaps(), false, 1) }
            assertEquals(listOf(if (viotec) "stop" else "$ch=0"), r.writes)
            assertEquals(0, r.state.intensityOf(ch))
            assertEquals(ViotecStateDto(), r.state.viotec)
            assertNull(r.state.patterns[ch])
            assertNull(r.starts[ch])
            assertEquals(listOf(ch to viotec), r.dirty)
            assertEquals(listOf(if (viotec) "pattern_done_viotec" else "pattern_done_" + ch.wireKey), r.deltas)
        }
    }

    @Test fun connectedPulseDrivesClampedOutputAndExpiresEvenFromZero() {
        for (type in ToyType.entries) {
            val r = Recorder(type, ToyChannel.VIBE)
            r.state = r.state.copy(vibe = 0, ble = BleConnectionStatus(connected = true),
                patterns = mapOf(ToyChannel.VIBE to PatternSpec("pulse", 80, 0, 1000, 1)))
            for (now in listOf(100L, 600L, 1100L)) {
                r.runner.tick(now, type, ChannelCaps(vibe = 30), true, 1)
            }
            if (type == ToyType.SOSEXY) assertEquals(listOf("VIBE=30", "VIBE=0", "VIBE=0"), r.writes)
            else {
                assertEquals(listOf("strength=76", "strength=0", "stop"), r.writes)
                assertEquals(listOf(false, false), r.priority)
            }
            assertNull(r.state.patterns[ToyChannel.VIBE])
            assertEquals(1, r.deltas.size)
        }
    }

    @Test fun loweredCapsClampActivePatternsModesAndStrengthAndZeroClearsThem() {
        val ch = ToyChannel.VIBE
        val caps = ChannelCaps(10, 30, 5)
        for (type in ToyType.entries) {
            val r = Recorder(type, ch)
            r.runner.reclamp(caps, type)
            assertEquals(listOf(10, 30, 5), ToyChannel.entries.map(r.state::intensityOf))
            assertEquals(PatternSpec("pulse", 30, 30, durationSec = 1), r.state.patterns[ch])
            assertEquals(100L, r.starts[ch])
            assertEquals(listOf(if (type == ToyType.SOSEXY) "caps=30" else "mode=2/3/2"), r.writes)
            if (type == ToyType.VIOTEC_V217) {
                assertEquals(2, r.state.viotec.gear)
                assertEquals(listOf(true), r.priority)
            }
            r.runner.reclamp(caps.copy(vibe = 0), type)
            assertEquals(if (type == ToyType.SOSEXY) "caps=0" else "stop", r.writes.last())
            assertEquals(0, r.state.vibe)
            assertNull(r.state.patterns[ch])
            assertNull(r.starts[ch])
            assertEquals(ViotecStateDto(), r.state.viotec)
        }
        val r = Recorder(ToyType.VIOTEC_V217, ch)
        r.state = r.state.copy(viotec = ViotecStateDto("strength", strength = 200))
        r.runner.reclamp(caps, r.type)
        assertEquals(76, r.state.viotec.strength)
        assertEquals(listOf(true), r.priority)
        r.runner.reclamp(caps.copy(vibe = 0), r.type)
        assertEquals(listOf("strength=76", "stop"), r.writes)
        assertEquals(ViotecStateDto(), r.state.viotec)
        assertEquals(0, r.state.vibe)
    }
}
