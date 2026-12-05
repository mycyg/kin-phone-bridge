package dev.kinbridge.ble

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class ToyChannel(val wireKey: String, val labelCn: String) {
    SUCK("suck", "吮吸"),
    VIBE("vibe", "震动"),
    EMS("ems", "微电流");

    companion object {
        fun fromWire(key: String): ToyChannel? = entries.firstOrNull { it.wireKey == key }
    }
}

@Serializable
data class ChannelCaps(
    val suck: Int = 100,
    val vibe: Int = 100,
    val ems: Int = 40,
) {
    fun capFor(channel: ToyChannel): Int = when (channel) {
        ToyChannel.SUCK -> suck
        ToyChannel.VIBE -> vibe
        ToyChannel.EMS -> ems
    }.coerceIn(0, 100)
}

@Serializable
data class PatternSpec(
    val type: String, // wave | pulse | climb
    val high: Int = 50,
    val low: Int = 0,
    @SerialName("period_ms") val periodMs: Int = 4000,
    @SerialName("duration_sec") val durationSec: Int? = null,
)

interface ToyProtocol {
    val serviceUuid: String
    val writeCharUuid: String
    val notifyCharUuid: String
    fun matchesDeviceName(name: String?): Boolean
    fun buildFrame(channel: ToyChannel, intensity: Int): ByteArray
}

/**
 * FUNF 啵啵贝 / 啵啵贝 Pro (SOSEXY) 12-byte BLE GATT protocol.
 *
 * Frame layout:
 *   01 01 00 02 00 [M1] 11 [INTENSITY 0x00..0x64] 00 [M2] 11 01
 *
 * Motors:
 *   vibe -> (0x01, 0x02)
 *   ems  -> (0x03, 0x04)
 *   suck -> (0x07, 0x08)
 */
object SosexyProtocol : ToyProtocol {
    override val serviceUuid = "0000ee01-0000-1000-8000-00805f9b34fb"
    override val writeCharUuid = "0000ee03-0000-1000-8000-00805f9b34fb"
    override val notifyCharUuid = "0000ee02-0000-1000-8000-00805f9b34fb"
    const val CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb"

    override fun matchesDeviceName(name: String?): Boolean {
        val n = name?.trim()?.lowercase() ?: return false
        return n.startsWith("sosexy") || n.startsWith("bubblebei")
    }

    fun clampIntensity(channel: ToyChannel, requested: Int, caps: ChannelCaps): Int =
        requested.coerceIn(0, caps.capFor(channel))

    override fun buildFrame(channel: ToyChannel, intensity: Int): ByteArray {
        val clamped = intensity.coerceIn(0, 100)
        val (m1, m2) = when (channel) {
            ToyChannel.VIBE -> 0x01 to 0x02
            ToyChannel.EMS -> 0x03 to 0x04
            ToyChannel.SUCK -> 0x07 to 0x08
        }
        return byteArrayOf(
            0x01, 0x01, 0x00, 0x02, 0x00,
            m1.toByte(),
            0x11,
            clamped.toByte(),
            0x00,
            m2.toByte(),
            0x11,
            0x01,
        )
    }
}
