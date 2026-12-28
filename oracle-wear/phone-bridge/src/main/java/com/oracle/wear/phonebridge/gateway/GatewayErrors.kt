package com.oracle.wear.phonebridge.gateway

object GatewayErrors {
    const val CONFIG_CLEARTEXT_REJECTED = "CONFIG_CLEARTEXT_REJECTED"
    const val CONFIG_HOST_REJECTED = "CONFIG_HOST_REJECTED"
    const val CONFIG_PIN_REJECTED = "CONFIG_PIN_REJECTED"
    const val GATEWAY_REDIRECT_REJECTED = "GATEWAY_REDIRECT_REJECTED"
    const val TLS_PIN_MISMATCH = "TLS_PIN_MISMATCH"
    const val TLS_CERT_INVALID = "TLS_CERT_INVALID"
    const val STATUS_MALFORMED = "STATUS_MALFORMED"
    const val STATUS_UNPAIRED = "STATUS_UNPAIRED"
    const val STATUS_VERSION_MISMATCH = "STATUS_VERSION_MISMATCH"
    const val STATUS_EPOCH_INVALID = "STATUS_EPOCH_INVALID"
    const val SPEAK_FAILED = "SPEAK_FAILED"
    const val SPEAK_TIMEOUT = "SPEAK_TIMEOUT"
    const val EPOCH_MISMATCH = "EPOCH_MISMATCH"
    const val REQUEST_ID_CONFLICT = "REQUEST_ID_CONFLICT"

    const val COPY_TLS = "Secure connection to ORACLE failed"
    const val COPY_VERSION = "ORACLE gateway version mismatch"
    const val COPY_SESSION = "ORACLE session unavailable"
    const val COPY_401 = "ORACLE session expired — re-authorize on phone"
    const val COPY_UNEXPECTED = "ORACLE returned an unexpected error"
    const val COPY_CONNECTION_LOST = "Connection lost"
}

class GatewayConfigException(val code: String, message: String) : IllegalArgumentException(message)

sealed class GatewayCallResult<out T> {
    data class Ok<T>(val value: T, val httpStatus: Int = 200) : GatewayCallResult<T>()
    data class Http(val status: Int, val reason: String? = null) : GatewayCallResult<Nothing>()
    data class Transport(val code: String, val timedOut: Boolean = false) : GatewayCallResult<Nothing>()
}
