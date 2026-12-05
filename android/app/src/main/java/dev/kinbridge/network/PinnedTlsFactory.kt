package dev.kinbridge.network

import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/**
 * Leaf-certificate SHA-256 pin verification for bare-IP self-signed HTTPS VPS deployments.
 *
 * When a pin is configured, ONLY the exact leaf certificate matching that 32-byte SHA-256 digest
 * is accepted during the TLS handshake (before any HTTP headers or Bearer tokens are transmitted).
 */
object PinnedTlsFactory {
    fun parseSha256Pin(raw: String): ByteArray? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("sha256/")) {
            val b64 = trimmed.removePrefix("sha256/").trim()
            return try {
                val decoded = Base64.getDecoder().decode(b64)
                if (decoded.size == 32) decoded else null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        val hex = trimmed
            .replace(Regex("^sha256:", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[:\\s-]"), "")
            .lowercase()
        if (!Regex("^[0-9a-f]{64}$").matches(hex)) return null
        return ByteArray(32) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    data class PinnedTlsConfig(
        val socketFactory: SSLSocketFactory,
        val trustManager: X509TrustManager,
        val hostnameVerifier: HostnameVerifier,
    )

    fun create(pinRaw: String): PinnedTlsConfig {
        val expected = parseSha256Pin(pinRaw)
            ?: throw IllegalArgumentException("无效的 SHA-256 证书指纹（支持 sha256/<base64> 或 64 位十六进制）")

        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
                throw CertificateException("Client certificates not used")
            }

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                if (chain.isEmpty()) throw CertificateException("Empty server certificate chain")
                val leaf = chain[0]
                val digest = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
                if (!MessageDigest.isEqual(digest, expected)) {
                    throw CertificateException("VPS TLS certificate SHA-256 pin mismatch")
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf(trustManager), SecureRandom())
        // Pin verification already uniquely binds the exact leaf certificate (and key) of this VPS IP.
        val verifier = HostnameVerifier { _, session ->
            val certs = runCatching { session.peerCertificates }.getOrNull() ?: return@HostnameVerifier false
            val leaf = certs.firstOrNull() as? X509Certificate ?: return@HostnameVerifier false
            val digest = MessageDigest.getInstance("SHA-256").digest(leaf.encoded)
            MessageDigest.isEqual(digest, expected)
        }
        return PinnedTlsConfig(sslContext.socketFactory, trustManager, verifier)
    }
}
