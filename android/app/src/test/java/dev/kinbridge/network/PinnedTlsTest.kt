package dev.kinbridge.network

import org.junit.Assert.*
import java.net.InetAddress
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.net.ssl.*
import javax.security.auth.x500.X500Principal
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

    // A minimal v1 certificate signed by a fresh P-256 key. No private material leaves memory.
    private class Fixture {
        private fun der(tag: Int, data: ByteArray): ByteArray {
            val length = when {
                data.size < 128 -> byteArrayOf(data.size.toByte())
                data.size < 256 -> byteArrayOf(0x81.toByte(), data.size.toByte())
                else -> byteArrayOf(0x82.toByte(), (data.size ushr 8).toByte(), data.size.toByte())
            }
            return byteArrayOf(tag.toByte()) + length + data
        }

        private val key = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val cert: X509Certificate
        val pin: String
        init {
            val name = X500Principal("CN=localhost").encoded
            val algorithm = der(0x30, der(6, byteArrayOf(42, -122, 72, -50, 61, 4, 3, 2)))
            val validity = der(0x30, der(23, "200101000000Z".toByteArray()) + der(23, "491231235959Z".toByteArray()))
            val body = der(0x30, der(2, byteArrayOf(1)) + algorithm + name + validity + name + key.public.encoded)
            val signature = Signature.getInstance("SHA256withECDSA").run {
                initSign(key.private)
                update(body)
                sign()
            }
            val encoded = der(0x30, body + algorithm + der(3, byteArrayOf(0) + signature))
            cert = CertificateFactory.getInstance("X.509").generateCertificate(encoded.inputStream()) as X509Certificate
            cert.verify(key.public)
            pin = "sha256/" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(encoded))
        }

        fun server(): SSLContext {
            val keys = KeyStore.getInstance("PKCS12").apply {
                load(null, null)
                setKeyEntry("local", key.private, charArrayOf(), arrayOf(cert))
            }
            val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(keys, charArrayOf())
            }
            return SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
        }
    }

    @Test fun trustRequiresThePinnedLeaf() {
        val fixture = Fixture()
        val trust = PinnedTlsFactory.create(fixture.pin).trustManager
        trust.checkServerTrusted(arrayOf(fixture.cert), "EC")
        val other = Fixture().cert
        assertThrows(CertificateException::class.java) { trust.checkServerTrusted(arrayOf(other, fixture.cert), "EC") }
        assertThrows(CertificateException::class.java) { trust.checkServerTrusted(emptyArray(), "EC") }
    }

    @Test fun localTlsHandshakeVerifiesThePresentedCertificate() {
        val fixture = Fixture()
        val loopback = InetAddress.getLoopbackAddress()
        val server = fixture.server()
        for (matches in listOf(true, false)) {
            val client = PinnedTlsFactory.create(if (matches) fixture.pin else Fixture().pin)
            server.serverSocketFactory.createServerSocket(0, 1, loopback).use { listener ->
                listener.soTimeout = 5000
                val peer = CompletableFuture.supplyAsync {
                    (listener.accept() as SSLSocket).use { socket ->
                        socket.soTimeout = 5000
                        runCatching { socket.startHandshake() }
                    }
                }
                (client.socketFactory.createSocket(loopback, listener.localPort) as SSLSocket).use { socket ->
                    socket.soTimeout = 5000
                    if (matches) {
                        socket.startHandshake()
                        assertEquals(fixture.cert, socket.session.peerCertificates.first())
                    } else {
                        val failure = assertThrows(SSLHandshakeException::class.java) { socket.startHandshake() }
                        assertTrue(failure.cause is CertificateException)
                    }
                }
                val handshake = peer.get(6, TimeUnit.SECONDS)
                if (matches) handshake.getOrThrow()
            }
        }
    }
}
