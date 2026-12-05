package dev.kinbridge.network

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class PinnedTlsTest {
    @Test
    fun parsesBothHexAndBase64Sha256Pins() {
        val rawBytes = ByteArray(32) { i -> i.toByte() }
        val hex = rawBytes.joinToString("") { "%02x".format(it) }
        val colonHex = rawBytes.joinToString(":") { "%02X".format(it) }
        val b64Pin = "sha256/" + Base64.getEncoder().encodeToString(rawBytes)

        assertArrayEquals(rawBytes, PinnedTlsFactory.parseSha256Pin(hex))
        assertArrayEquals(rawBytes, PinnedTlsFactory.parseSha256Pin("sha256:$colonHex"))
        assertArrayEquals(rawBytes, PinnedTlsFactory.parseSha256Pin(b64Pin))
        assertNull(PinnedTlsFactory.parseSha256Pin("not-a-valid-pin"))
        assertNull(PinnedTlsFactory.parseSha256Pin("sha256/AAAA"))
    }
}
