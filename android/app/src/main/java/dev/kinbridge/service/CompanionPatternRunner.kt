package dev.kinbridge.service

import dev.kinbridge.ble.ChannelCaps
import dev.kinbridge.ble.PatternEngine
import dev.kinbridge.ble.PatternSpec
import dev.kinbridge.ble.ToyChannel
import dev.kinbridge.ble.ToyType
import dev.kinbridge.ble.ViotecProtocol
import dev.kinbridge.ble.ViotecStateDto

internal fun PatternSpec.limitedTo(cap: Int): PatternSpec? {
    if (cap == 0) return null
    val newHigh = minOf(high, cap)
    return copy(high = newHigh, low = minOf(low, newHigh))
}

internal class CompanionPatternRunner(
    private val starts: MutableMap<ToyChannel, Long>,
    private val state: () -> CompanionUiState,
    private val update: ((CompanionUiState) -> CompanionUiState) -> Unit,
    private val setIntensity: (ToyChannel, Int, ChannelCaps) -> Unit,
    private val reclampBle: (ChannelCaps) -> Unit,
    private val enqueueMode: (Int, Int, Int, Int?, Boolean) -> Unit,
    private val enqueueStrength: (Int, Int?, Boolean) -> Unit,
    private val stopAllNow: () -> Unit,
    private val markDirty: (ToyChannel, Boolean) -> Unit,
    private val scheduleDelta: (String) -> Unit,
    private val log: (String) -> Unit,
) {
    fun reclamp(caps: ChannelCaps, type: ToyType) {
        val before = state()
        val current = before.viotec
        val next = when {
            type == ToyType.SOSEXY -> {
                reclampBle(caps)
                current
            }
            !current.isRunning() -> current
            caps.vibe == 0 -> ViotecStateDto()
            current.kind == "mode" -> current.copy(gear = ViotecProtocol.clampGear(current.gear, caps.vibe))
            else -> current.copy(strength = ViotecProtocol.clampStrength(current.strength, caps.vibe))
        }
        update { s ->
            s.copy(
                caps = caps, viotec = next,
                suck = s.suck.coerceIn(0, caps.suck),
                vibe = s.vibe.coerceIn(0, caps.vibe),
                ems = s.ems.coerceIn(0, caps.ems),
                patterns = s.patterns.mapValues { (ch, spec) ->
                    val cap = caps.capFor(ch)
                    if (cap == 0) starts.remove(ch)
                    spec?.limitedTo(cap)
                },
            )
        }
        val stoppedPattern = type == ToyType.VIOTEC_V217 && caps.vibe == 0 && before.patterns[ToyChannel.VIBE] != null
        if (next != current || stoppedPattern) when (next.kind) {
            "mode" -> enqueueMode(next.mode, next.mode1, next.gear, next.durationMs, true)
            "strength" -> enqueueStrength(next.strength, next.durationMs, true)
            else -> stopAllNow()
        }
    }

    fun tick(now: Long, type: ToyType, caps: ChannelCaps, strengthStyle: Boolean, defaultMode: Int) {
        val viotec = type == ToyType.VIOTEC_V217
        for (ch in ToyChannel.entries) {
            if (viotec && ch != ToyChannel.VIBE) continue
            val cur = state()
            val spec = cur.patterns[ch] ?: continue
            val start = starts.getOrPut(ch) { now }
            val target = PatternEngine.evaluate(spec, now - start, caps.capFor(ch))
            // Expiry must replace the reconnect target even while Bluetooth is unavailable.
            if (target != null && (!cur.ble.connected || target == cur.intensityOf(ch))) continue
            val value = target ?: 0
            val command = when {
                !viotec -> {
                    setIntensity(ch, value, caps)
                    cur.viotec
                }
                target == null -> {
                    stopAllNow()
                    ViotecStateDto()
                }
                value == 0 -> {
                    if (cur.viotec.kind == "strength") enqueueStrength(0, 1000, false)
                    else enqueueMode(0, 0, 1, 1000, false)
                    ViotecStateDto()
                }
                strengthStyle -> {
                    val strength = ViotecProtocol.intensityToStrength(value, caps.vibe)
                    enqueueStrength(strength, 1000, false)
                    ViotecStateDto(kind = "strength", strength = strength, durationMs = 1000)
                }
                else -> {
                    val mode = cur.viotec.mode.takeIf { it in 1..9 } ?: defaultMode
                    val gear = ViotecProtocol.intensityToGear(value)
                    enqueueMode(mode, cur.viotec.mode1, gear, 1100, false)
                    ViotecStateDto(kind = "mode", mode = mode, mode1 = cur.viotec.mode1, gear = gear, durationMs = 1100)
                }
            }
            update { s ->
                val patterns = if (target == null) s.patterns + (ch to null) else s.patterns
                when (ch) {
                    ToyChannel.SUCK -> s.copy(suck = value, patterns = patterns)
                    ToyChannel.VIBE -> s.copy(vibe = value, viotec = command, patterns = patterns)
                    ToyChannel.EMS -> s.copy(ems = value, patterns = patterns)
                }
            }
            if (target == null) {
                starts.remove(ch)
                log(if (viotec) "VIOTEC 波形限时结束，发送双停止帧" else ch.labelCn + "波形限时结束，自动归零")
                markDirty(ch, viotec)
                scheduleDelta(if (viotec) "pattern_done_viotec" else "pattern_done_" + ch.wireKey)
            }
        }
    }
}
