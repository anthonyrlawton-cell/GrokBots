package com.oracle.wear.phonebridge.gateway

import com.oracle.wear.bridge.StageTimeouts
import java.net.InetAddress
import java.net.URI

enum class PinKind { LEAF_SHA256, SPKI_SHA256 }

data class GatewayConfig(
    val baseUrl: String,
    val pin: String,
    val pinKind: PinKind = PinKind.LEAF_SHA256,
    val authHeaderName: String,
    val authHeaderValue: String,
    val timeouts: StageTimeouts = StageTimeouts.LIVE,
    val connectTimeoutMs: Long = 10_000L
) {
    fun validated(): GatewayConfig {
        GatewayConfigValidator.validate(this)
        return this
    }
}

fun interface GatewayConfigProvider {
    fun current(): GatewayConfig?
}

object GatewayConfigValidator {
    fun validate(config: GatewayConfig) {
        val uri = try {
            URI(config.baseUrl)
        } catch (_: Throwable) {
            throw GatewayConfigException(GatewayErrors.CONFIG_HOST_REJECTED, "bad url")
        }
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "https") {
            throw GatewayConfigException(GatewayErrors.CONFIG_CLEARTEXT_REJECTED, "https required")
        }
        val host = uri.host ?: throw GatewayConfigException(GatewayErrors.CONFIG_HOST_REJECTED, "missing host")
        if (!isAllowedHost(host)) {
            throw GatewayConfigException(GatewayErrors.CONFIG_HOST_REJECTED, "host rejected")
        }
        if (config.pin.isBlank()) {
            throw GatewayConfigException(GatewayErrors.CONFIG_PIN_REJECTED, "pin required")
        }
        if (config.authHeaderName.isBlank() || config.authHeaderValue.isBlank()) {
            throw GatewayConfigException(GatewayErrors.CONFIG_PIN_REJECTED, "auth required")
        }
    }

    fun isAllowedHost(host: String): Boolean {
        val trimmed = host.trim().removePrefix("[").removeSuffix("]")
        if (trimmed.equals("localhost", ignoreCase = true)) return true
        if (trimmed.contains(':')) {
            return isAllowedIpv6(trimmed)
        }
        val octets = trimmed.split('.')
        if (octets.size == 4 && octets.all { it.toIntOrNull() in 0..255 }) {
            val a = octets[0].toInt()
            val b = octets[1].toInt()
            if (a == 127) return true
            if (a == 10) return true
            if (a == 192 && b == 168) return true
            if (a == 172 && b in 16..31) return true
            return false
        }
        return false
    }

    private fun isAllowedIpv6(host: String): Boolean {
        return try {
            val addr = InetAddress.getByName(host)
            val bytes = addr.address
            if (bytes.size != 16) return false
            val loopback = bytes.dropLast(1).all { it == 0.toByte() } && bytes.last() == 1.toByte()
            val ula = (bytes[0].toInt() and 0xFE) == 0xFC
            loopback || ula
        } catch (_: Throwable) {
            false
        }
    }
}
