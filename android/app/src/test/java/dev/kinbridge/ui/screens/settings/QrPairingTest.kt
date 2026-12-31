package dev.kinbridge.ui.screens.settings

import com.google.zxing.BarcodeFormat
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.*
import org.junit.Test

class QrPairingTest {
    private val code = "0123456789abcd_-0123456789abcd_-"

    @Test fun cameraAndAlbumPreservePairingText() {
        val text = """{"url":"https://kin.example","pairingCode":"$code","pin":"abc"}"""
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 320, 320)
        val pixels = IntArray(320 * 320) { if (matrix[it % 320, it / 320]) 0 else 0xffffff }
        val y = ByteArray(pixels.size) { pixels[it].toByte() }
        for (source in listOf(RGBLuminanceSource(320, 320, pixels),
            PlanarYUVLuminanceSource(y, 320, 320, 0, 0, 320, 320, false))) {
            assertEquals(text, decodeQrFromLuminance(source)?.let(::extractPairingPayload))
        }
    }

    @Test fun rotatedCameraFramesWithPaddingAndAnOffsetDecodeWithoutMovingTheBuffer() {
        val qr = QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, 240, 240)
        for (stride in listOf(1, 2)) {
            val row = 240 * stride + 12
            val buffer = java.nio.ByteBuffer.allocate(row * 240 + 4).apply { position(4) }
            for (y in 0..239) for (x in 0..239)
                buffer.put(4 + y * row + x * stride, if (qr[y, 239 - x]) 0 else -1)
            assertEquals(code, decodeQrPlane(buffer, 240, 240, row, stride))
            assertEquals(4, buffer.position())
            buffer.limit(buffer.limit() - row)
            assertNull(decodeQrPlane(buffer, 240, 240, row, stride))
        }
    }

    @Test fun acceptsRelayCodesAndRejectsUnrelatedImages() {
        assertEquals(code, extractPairingPayload(" $code "))
        assertNull(extractPairingPayload("https://example.org"))
        assertNull(extractPairingPayload("""{"url":"http://example.org","code":"$code"}"""))
        assertNull(extractPairingPayload("""{"url":"https://example.org"}"""))
        assertNull(decodeQrFromLuminance(RGBLuminanceSource(80, 80, IntArray(6400))))
    }
}
