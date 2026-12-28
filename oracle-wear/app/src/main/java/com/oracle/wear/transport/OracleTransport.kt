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
    val isSimulated: Boolean,
    val authorizedNodeId: String? = null
)

enum class FailureCode {
    TIMEOUT,
    DISCONNECTED,
    EMPTY_INPUT,
    GATEWAY_ERROR,
    CANCELED,
    UNPAIRED_OR_REVOKED,
    EPOCH_MISMATCH,
    REQUEST_ID_CONFLICT,
    BUSY,
    INVALID_INPUT,
    PROCESSING_FAILURE,
    PROTOCOL_MISMATCH,
    UNAUTHORIZED_NODE
}

data class AudioFormatInfo(
    val sampleRateHz: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val audioFormatTag: Int,
    val dataOffset: Int,
    val dataSize: Int
)

sealed interface TransportEvent {
    data class PartialTranscript(val requestId: String, val text: String) : TransportEvent
    data class FinalTranscript(val requestId: String, val text: String) : TransportEvent
    data class Thinking(val requestId: String) : TransportEvent
    data class ResponseReady(
        val requestId: String,
        val responseText: String,
        val audioPayload: ByteArray?,
        val latencyMs: Long,
        val reused: Boolean = false,
        val speechId: String? = null,
        val audioFormat: AudioFormatInfo? = null,
        val readyCue: String? = null
    ) : TransportEvent {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ResponseReady) return false
            return requestId == other.requestId &&
                responseText == other.responseText &&
                latencyMs == other.latencyMs &&
                reused == other.reused &&
                speechId == other.speechId &&
                audioFormat == other.audioFormat &&
                readyCue == other.readyCue &&
                audioPayload.contentEquals(other.audioPayload)
        }

        override fun hashCode(): Int {
            var result = requestId.hashCode()
            result = 31 * result + responseText.hashCode()
            result = 31 * result + (audioPayload?.contentHashCode() ?: 0)
            result = 31 * result + latencyMs.hashCode()
            result = 31 * result + reused.hashCode()
            result = 31 * result + (speechId?.hashCode() ?: 0)
            result = 31 * result + (audioFormat?.hashCode() ?: 0)
            result = 31 * result + (readyCue?.hashCode() ?: 0)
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
    val handlesOwnTimeouts: Boolean
        get() = false
    val lastConnectFailure: FailureCode?
        get() = null
    val lastConnectUserMessage: String?
        get() = null

    suspend fun pair(): Result<PairingInfo>
    suspend fun unpair(): Result<Unit>
    suspend fun connect(): Result<Unit>
    suspend fun disconnect()

    /** Single-attempt send. Implementations MUST NOT auto-retry or replay on failure. */
    suspend fun sendUtterance(requestId: String, audioPcm16k: ByteArray): Result<Unit>

    /** Best-effort cancellation of an in-flight request or audio stream. */
    suspend fun cancel(requestId: String)

    fun restorePairing(info: PairingInfo) {}
}
