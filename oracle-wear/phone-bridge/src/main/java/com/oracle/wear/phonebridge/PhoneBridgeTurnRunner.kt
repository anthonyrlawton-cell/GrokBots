package com.oracle.wear.phonebridge

import com.oracle.wear.bridge.BridgeEnvelope
import com.oracle.wear.bridge.BridgeLimits
import com.oracle.wear.bridge.BridgeLink
import com.oracle.wear.bridge.ChannelFraming
import com.oracle.wear.bridge.WavCodec
import com.oracle.wear.bridge.WavParseResult
import com.oracle.wear.phonebridge.audio.BoundedBuffers
import com.oracle.wear.phonebridge.gateway.ChatResponse
import com.oracle.wear.phonebridge.gateway.GatewayCallResult
import com.oracle.wear.phonebridge.gateway.GatewayErrors
import com.oracle.wear.phonebridge.gateway.OracleGatewayClient

/**
 * Runs one turn: /status → /transcribe → /chat → optional /speak. Never retries.
 */
class PhoneBridgeTurnRunner(
    private val link: BridgeLink,
    private val session: PhoneBridgeSessionManager,
    private val clientProvider: () -> OracleGatewayClient?,
    private val watchNodeId: () -> String,
    private val log: (String) -> Unit
) {
    val buffers = BoundedBuffers()

    suspend fun runTurn(requestId: String, wav: ByteArray) {
        val client = clientProvider()
        if (client == null) {
            sendError(requestId, "GATEWAY_ERROR", GatewayErrors.COPY_UNEXPECTED)
            session.markTerminal(requestId)
            buffers.release()
            return
        }
        try {
            buffers.holdUtterance(wav)
            if (session.isCanceled(requestId)) return
            log("stage=status id=${requestId.take(8)}")
            when (val status = client.getStatus()) {
                is GatewayCallResult.Ok -> {
                    session.epoch = status.value.epoch
                }
                is GatewayCallResult.Http -> {
                    emitHttp(requestId, status.status, status.reason)
                    return
                }
                is GatewayCallResult.Transport -> {
                    emitTransport(requestId, status.code)
                    return
                }
            }
            if (session.isCanceled(requestId)) return
            if (WavCodec.parseUtterance(wav) is WavParseResult.Rejected) {
                sendError(requestId, 400, null)
                return
            }
            log("stage=transcribe id=${requestId.take(8)}")
            val transcript = when (val result = client.transcribe(requestId, wav)) {
                is GatewayCallResult.Ok -> result.value.text
                is GatewayCallResult.Http -> {
                    emitHttp(requestId, result.status, result.reason)
                    return
                }
                is GatewayCallResult.Transport -> {
                    emitTransport(requestId, result.code)
                    return
                }
            }
            if (session.isCanceled(requestId)) {
                log("stale_response_dropped:${requestId.take(8)}")
                return
            }
            val trimmed = transcript.trim()
            if (trimmed.isEmpty()) {
                sendError(requestId, "EMPTY_INPUT", null)
                return
            }
            if (trimmed.length > BridgeLimits.CHAT_TEXT_MAX) {
                sendError(requestId, "TOO_LONG", null)
                return
            }
            sendEvent(requestId, mapOf("event" to "FinalTranscript", "text" to trimmed, "epoch" to session.epoch))
            sendEvent(requestId, mapOf("event" to "Thinking", "epoch" to session.epoch))
            if (session.isCanceled(requestId)) return
            val epoch = session.epoch
            if (epoch.isNullOrBlank()) {
                sendError(requestId, GatewayErrors.STATUS_EPOCH_INVALID, null)
                return
            }
            log("stage=chat id=${requestId.take(8)}")
            val chat = when (val result = client.chat(requestId, trimmed, epoch)) {
                is GatewayCallResult.Ok -> result.value
                is GatewayCallResult.Http -> {
                    if (result.status == 409 && result.reason == GatewayErrors.EPOCH_MISMATCH) {
                        session.invalidateEpoch()
                    }
                    emitHttp(requestId, result.status, result.reason)
                    return
                }
                is GatewayCallResult.Transport -> {
                    emitTransport(requestId, result.code)
                    return
                }
            }
            if (session.isCanceled(requestId)) {
                log("stale_response_dropped:${requestId.take(8)}")
                return
            }
            finishChat(client, requestId, chat)
        } finally {
            session.markTerminal(requestId)
            buffers.release()
        }
    }

    private suspend fun finishChat(client: OracleGatewayClient, requestId: String, chat: ChatResponse) {
        val speechId = chat.usableSpeechId
        if (speechId == null) {
            if (chat.speechIdPresent && chat.speechIdRaw != null && chat.speechIdRaw !is String) {
                log("speech_id_invalid_type")
            }
            sendEvent(
                requestId,
                mapOf(
                    "event" to "ResponseReady",
                    "text" to chat.reply,
                    "reused" to chat.reused,
                    "speechId" to null,
                    "voiceStatus" to "TEXT_ONLY",
                    "serverMs" to chat.serverMs,
                    "epoch" to session.epoch
                )
            )
            return
        }
        sendEvent(
            requestId,
            mapOf(
                "event" to "ResponseReady",
                "text" to chat.reply,
                "reused" to chat.reused,
                "speechId" to speechId,
                "voiceStatus" to "PENDING",
                "serverMs" to chat.serverMs,
                "epoch" to session.epoch
            )
        )
        if (session.isCanceled(requestId)) return
        log("stage=speak id=${requestId.take(8)}")
        when (val spoken = client.speak(requestId, speechId)) {
            is GatewayCallResult.Ok -> {
                if (session.isCanceled(requestId)) {
                    log("stale_response_dropped:${requestId.take(8)}")
                    return
                }
                buffers.holdReply(spoken.value)
                sendReply(requestId, spoken.value)
            }
            is GatewayCallResult.Http -> {
                sendEvent(
                    requestId,
                    mapOf(
                        "event" to "Error",
                        "code" to spoken.status,
                        "reason" to GatewayErrors.SPEAK_FAILED,
                        "epoch" to session.epoch
                    )
                )
                if (spoken.status == 401) session.markExpired()
            }
            is GatewayCallResult.Transport -> {
                val reason = if (spoken.timedOut || spoken.code == GatewayErrors.SPEAK_TIMEOUT || spoken.code == "TIMEOUT") {
                    GatewayErrors.SPEAK_TIMEOUT
                } else {
                    GatewayErrors.SPEAK_FAILED
                }
                sendEvent(
                    requestId,
                    mapOf(
                        "event" to "Error",
                        "code" to 503,
                        "reason" to reason,
                        "epoch" to session.epoch
                    )
                )
            }
        }
    }

    private suspend fun emitHttp(requestId: String, status: Int, reason: String?) {
        sendError(requestId, status, reason)
        if (status == 401) session.markExpired()
    }

    private suspend fun emitTransport(requestId: String, code: String) {
        sendError(requestId, code, code)
    }

    suspend fun sendError(requestId: String, code: Any, reason: String?) {
        sendEvent(
            requestId,
            mapOf(
                "event" to "Error",
                "code" to code,
                "reason" to reason,
                "epoch" to session.epoch
            )
        )
    }

    private suspend fun sendEvent(requestId: String, extras: Map<String, Any?>) {
        if (session.isCanceled(requestId) && extras["event"] != "Error") {
            log("stale_response_dropped:${requestId.take(8)}")
            return
        }
        val envelope = BridgeEnvelope(
            protocolVersion = BridgeLimits.PROTOCOL_VERSION,
            type = "event",
            senderNodeId = link.localNodeId,
            authorizedNodeId = session.authorizedWatchNodeId,
            sessionHandle = session.sessionHandle,
            requestId = requestId,
            payloadLength = 0,
            payloadFormat = BridgeLimits.FORMAT_JSON,
            extras = extras
        )
        link.sendMessage(watchNodeId(), BridgeLimits.PATH_EVENT, envelope.toJsonBytes())
        log("event:${extras["event"]}:${requestId.take(8)}")
    }

    private suspend fun sendReply(requestId: String, wav: ByteArray) {
        val parsed = WavCodec.parseReply(wav) as? WavParseResult.Ok ?: return
        val meta = BridgeEnvelope(
            protocolVersion = BridgeLimits.PROTOCOL_VERSION,
            type = "reply_meta",
            senderNodeId = link.localNodeId,
            authorizedNodeId = session.authorizedWatchNodeId,
            sessionHandle = session.sessionHandle,
            requestId = requestId,
            payloadLength = wav.size,
            payloadFormat = parsed.format.payloadFormat
        )
        link.sendChannel(watchNodeId(), BridgeLimits.replyPath(requestId), ChannelFraming.encode(meta, wav))
        log("reply:${requestId.take(8)} bytes=${wav.size}")
    }
}
