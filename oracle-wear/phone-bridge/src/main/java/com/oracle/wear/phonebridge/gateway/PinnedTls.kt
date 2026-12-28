package com.oracle.wear.phonebridge.gateway

import java.net.InetAddress
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

class PinningTrustManager(
    private val pinBytes: ByteArray,
    private val pinKind: PinKind
) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
        throw CertificateException("client certs unused")
    }

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        if (chain.isEmpty()) throw CertificateException("empty chain")
        val leaf = chain[0]
        try {
            leaf.checkValidity()
        } catch (e: Exception) {
            throw CertificateException("cert invalid", e)
        }
        val actual = when (pinKind) {
            PinKind.LEAF_SHA256 -> sha256(leaf.encoded)
            PinKind.SPKI_SHA256 -> sha256(leaf.publicKey.encoded)
        }
        if (!MessageDigest.isEqual(actual, pinBytes)) {
            throw CertificateException("pin mismatch")
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    companion object {
        fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

        fun decodePin(pin: String): ByteArray {
            val raw = pin.removePrefix("sha256/").trim()
            return try {
                Base64.getDecoder().decode(raw)
            } catch (_: Throwable) {
                raw.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            }
        }
    }
}

data class PinnedTlsMaterial(
    val trustManager: PinningTrustManager,
    val socketFactory: SSLSocketFactory,
    val sslContext: SSLContext
)

object SanHostnameVerifier : HostnameVerifier {
    override fun verify(hostname: String, session: SSLSession): Boolean {
        val cert = try {
            session.peerCertificates.firstOrNull() as? X509Certificate ?: return false
        } catch (_: Throwable) {
            return false
        }
        val sans = cert.subjectAlternativeNames ?: return false
        val host = hostname.trim().removePrefix("[").removeSuffix("]")
        val hostIp = runCatching { InetAddress.getByName(host).address }.getOrNull()
        for (entry in sans) {
            if (entry.size < 2) continue
            val type = entry[0] as? Int ?: continue
            val value = entry[1] ?: continue
            when (type) {
                2 -> if (value is String && value.equals(host, ignoreCase = true)) return true
                7 -> {
                    val sanIp = when (value) {
                        is String -> runCatching { InetAddress.getByName(value).address }.getOrNull()
                        is ByteArray -> value
                        else -> null
                    }
                    if (hostIp != null && sanIp != null && hostIp.contentEquals(sanIp)) return true
                    if (value is String && value.equals(host, ignoreCase = true)) return true
                }
            }
        }
        return false
    }
}

object PinnedTls {
    fun create(config: GatewayConfig): PinnedTlsMaterial {
        val trust = PinningTrustManager(PinningTrustManager.decodePin(config.pin), config.pinKind)
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf(trust), null)
        return PinnedTlsMaterial(trust, ctx.socketFactory, ctx)
    }
}
