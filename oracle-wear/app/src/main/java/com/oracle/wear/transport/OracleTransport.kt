package com.oracle.wear.transport

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class TransportConnectionState {
    UNPAIRED,
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

data class PairingInfo(
    val pairingId: String,
    val bridgeDisplayName: String,
    val isSimulated: Boolean
)

enum class FailureCode {
    TIMEOUT,
    DISCONNECTED,
    EMPTY_INPUT,
    GATEWAY_ERROR,
    CANCELED
}

sealed interface TransportEvent {
    data class PartialTranscript(val requestId: String, val text: String) : TransportEvent
    data class FinalTranscript(val requestId: String, val text: String) : TransportEvent
    data class Thinking(val requestId: String) : TransportEvent
    data class ResponseReady(
        val requestId: String,
        val responseText: String,
        val audioPayload: ByteArray?,
        val latencyMs: Long
    ) : TransportEvent {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ResponseReady) return false
            return requestId == other.requestId &&
                responseText == other.responseText &&
                latencyMs == other.latencyMs &&
                audioPayload.contentEquals(other.audioPayload)
        }

        override fun hashCode(): Int {
            var result = requestId.hashCode()
            result = 31 * result + responseText.hashCode()
            result = 31 * result + (audioPayload?.contentHashCode() ?: 0)
            result = 31 * result + latencyMs.hashCode()
            return result
        }
    }

    data class RequestFailed(
        val requestId: String,
        val code: FailureCode,
        val userMessage: String
    ) : TransportEvent
}

/**
 * Replaceable thin-client boundary. UI and the state machine depend only on this interface.
 * Implementations MUST NOT auto-retry or replay a failed or in-flight request.
 */
interface OracleTransport {
    val connectionState: StateFlow<TransportConnectionState>
    val pairingInfo: StateFlow<PairingInfo?>
    val events: Flow<TransportEvent>
    val transportLabel: String
    val isSimulated: Boolean

    suspend fun pair(): Result<PairingInfo>
    suspend fun unpair(): Result<Unit>
    suspend fun connect(): Result<Unit>
    suspend fun disconnect()

    /** Single-attempt send. Implementations MUST NOT auto-retry or replay on failure. */
    suspend fun sendUtterance(requestId: String, audioPcm16k: ByteArray): Result<Unit>

    /** Best-effort cancellation of an in-flight request or audio stream. */
    suspend fun cancel(requestId: String)
}
