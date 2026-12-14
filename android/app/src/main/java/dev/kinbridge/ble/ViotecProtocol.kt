package dev.kinbridge.ble

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.math.roundToInt

enum class ToyType(
    val wireKey: String,
    val displayName: String,
    val shortName: String,
) {
    SOSEXY("sosexy", "啵啵贝 Pro (BLE GATT)", "啵啵贝 Pro"),
    VIOTEC_V217("viotec_v217", "VIOTEC V217 / 洛蒂 (BLE 广播)", "VIOTEC V217");

    companion object {
        fun fromWire(key: String?): ToyType =
            entries.firstOrNull { it.wireKey.equals(key?.trim(), ignoreCase = true) } ?: SOSEXY
    }
}

@Serializable
data class ViotecStateDto(
    val kind: String = "stop", // "mode" | "strength" | "stop"
    val mode: Int = 0,         // 0..9 (0 = stop)
    val mode1: Int = 0,        // 0..9 (motor 2)
    val gear: Int = 1,         // 1..5
    val strength: Int = 0,     // 0..255 (slider mode)
    @SerialName("duration_ms") val durationMs: Int? = null,
) {
    fun isRunning(): Boolean = when (kind) {
        "mode" -> mode > 0 || mode1 > 0
        "strength" -> strength > 0
        else -> false
    }

    fun summaryCn(): String = when {
        !isRunning() -> "已停止"
        kind == "strength" -> "滑屏强度 $strength/255"
        mode1 > 0 -> "模式 $mode / 马达2:$mode1 · 档位 $gear"
        else -> "模式 $mode · 档位 $gear"
    }
}

/**
 * VIOTEC V217 / Lotye (洛蒂) non-connectable BLE advertisement protocol.
 *
 * Verified via Android HCI snoop log against WeChat mini-program wxa1a3497785ceaf3c:
 * - Advertisement type: legacy, non-connectable (connectable=false), scannable, single 128-bit service UUID.
 * - 16-byte payload is encoded in reversed byte order into a standard 8-4-4-4-12 UUID string
 *   so that the little-endian wire AD 0x07 bytes match the raw payload byte-for-byte.
 *
 * Mode payload (16 bytes):
 *   1A A1 00 00 00 00 00 00 [mode:0..9] [mode1:0..9] [gear:1..5] [t0] [t1] [t2] [model=01] [bed_id=00]
 *
 * Strength payload (16 bytes):
 *   1A A1 00 00 00 00 00 00 F0 F0 [strength:0..255] [t0] [t1] [t2] [model=01] [bed_id=00]
 */
object ViotecProtocol {
    const val ADV_MAGIC: Int = 0x1A
    const val ADV_CMD: Int = 0xA1
    const val DEFAULT_MODE_DURATION_MS: Int = 2000
    const val DEFAULT_STRENGTH_DURATION_MS: Int = 1000
    const val MIN_DURATION_MS: Int = 100
    const val MAX_DURATION_MS: Int = 180_000

    fun buildModePayload(
        mode: Int,
        mode1: Int = 0,
        gear: Int = 1,
        timerSeconds: Int = 0,
        model: Int = 1,
        bedId: Int = 0,
    ): ByteArray {
        require(mode in 0..9) { "mode must be 0..9, got $mode" }
        require(mode1 in 0..9) { "mode1 must be 0..9, got $mode1" }
        require(gear in 1..5) { "gear must be 1..5, got $gear" }
        require(timerSeconds in 0..0xFFFFFF) { "timerSeconds must be 0..0xFFFFFF, got $timerSeconds" }
        require(model in 0..0xFF) { "model must be 0..255, got $model" }
        require(bedId in 0..0xFF) { "bedId must be 0..255, got $bedId" }
        return byteArrayOf(
            ADV_MAGIC.toByte(),
            ADV_CMD.toByte(),
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            mode.toByte(),
            mode1.toByte(),
            gear.toByte(),
            (timerSeconds and 0xFF).toByte(),
            ((timerSeconds ushr 8) and 0xFF).toByte(),
            ((timerSeconds ushr 16) and 0xFF).toByte(),
            model.toByte(),
            bedId.toByte(),
        )
    }

    fun buildStrengthPayload(
        strength: Int,
        timerSeconds: Int = 0,
        model: Int = 1,
        bedId: Int = 0,
    ): ByteArray {
        require(strength in 0..255) { "strength must be 0..255, got $strength" }
        require(timerSeconds in 0..0xFFFFFF) { "timerSeconds must be 0..0xFFFFFF, got $timerSeconds" }
        require(model in 0..0xFF) { "model must be 0..255, got $model" }
        require(bedId in 0..0xFF) { "bedId must be 0..255, got $bedId" }
        return byteArrayOf(
            ADV_MAGIC.toByte(),
            ADV_CMD.toByte(),
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0xF0.toByte(),
            0xF0.toByte(),
            strength.toByte(),
            (timerSeconds and 0xFF).toByte(),
            ((timerSeconds ushr 8) and 0xFF).toByte(),
            ((timerSeconds ushr 16) and 0xFF).toByte(),
            model.toByte(),
            bedId.toByte(),
        )
    }

    fun stopModePayload(): ByteArray = buildModePayload(mode = 0, mode1 = 0, gear = 1)

    fun stopStrengthPayload(): ByteArray = buildStrengthPayload(strength = 0)

    /**
     * Reverse 16-byte payload and format as 8-4-4-4-12 uppercase UUID string.
     * Matches viotec_protocol.service_uuid_from_advert_payload().
     */
    fun serviceUuidStringFromPayload(payload: ByteArray): String {
        require(payload.size == 16) { "advertisement payload must be exactly 16 bytes, got ${payload.size}" }
        val sb = StringBuilder(32)
        for (i in 15 downTo 0) {
            sb.append("%02X".format(payload[i].toInt() and 0xFF))
        }
        val hex = sb.toString()
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20, 32)}"
    }

    fun serviceUuidFromPayload(payload: ByteArray): UUID =
        UUID.fromString(serviceUuidStringFromPayload(payload))

    fun payloadToHex(payload: ByteArray): String =
        payload.joinToString("") { "%02X".format(it.toInt() and 0xFF) }

    fun clampDurationMs(durationMs: Int?, defaultMs: Int): Int =
        (durationMs ?: defaultMs).coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)

    /** Map 0..100 intensity percentage to gear 0..5 (0 means stop). */
    fun intensityToGear(intensity: Int): Int {
        val clamped = intensity.coerceIn(0, 100)
        if (clamped == 0) return 0
        return (((clamped - 1) / 20) + 1).coerceIn(1, 5)
    }

    fun gearToIntensity(gear: Int): Int = gear.coerceIn(0, 5) * 20

    /** Max gear permitted by a 0..100% safety cap (returns 0 if cap == 0). */
    fun maxGearForCap(capPercent: Int): Int = intensityToGear(capPercent.coerceIn(0, 100))

    /** Clamp requested gear (1..5) against a 0..100% safety cap; returns 0 if cap == 0. */
    fun clampGear(gear: Int, capPercent: Int): Int {
        val maxGear = maxGearForCap(capPercent)
        if (maxGear == 0) return 0
        return gear.coerceIn(1, maxGear)
    }

    /** Map 0..100 intensity percentage to 0..255 strength, enforcing capPercent (0..100). */
    fun intensityToStrength(intensity: Int, capPercent: Int = 100): Int {
        val clamped = intensity.coerceIn(0, capPercent.coerceIn(0, 100))
        return ((clamped * 255.0) / 100.0).roundToInt().coerceIn(0, 255)
    }

    /** Clamp 0..255 strength against a 0..100% safety cap. */
    fun clampStrength(strength: Int, capPercent: Int): Int {
        val maxStrength = intensityToStrength(capPercent, 100)
        return strength.coerceIn(0, maxStrength)
    }

    fun strengthToIntensity(strength: Int): Int =
        ((strength.coerceIn(0, 255) * 100.0) / 255.0).roundToInt().coerceIn(0, 100)
}
