package com.oracle.wear.phonebridge

import com.oracle.wear.bridge.BridgeEnvelope
import com.oracle.wear.bridge.BridgeLimits
import com.oracle.wear.bridge.BridgeLink
import com.oracle.wear.bridge.ChannelCapExceeded
import com.oracle.wear.bridge.ChannelFraming
import com.oracle.wear.bridge.EnvelopeValidator
import com.oracle.wear.phonebridge.gateway.GatewayCallResult
import com.oracle.wear.phonebridge.gateway.GatewayConfig
import com.oracle.wear.phonebridge.gateway.GatewayConfigProvider
import com.oracle.wear.phonebridge.gateway.GatewayErrors
import com.oracle.wear.phonebridge.gateway.OracleGatewayClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Protocol runtime for the production phone bridge. Uses MessageClient/ChannelClient
 * via [BridgeLink]. Never persists audio, transcripts, or replies.
 */
class PhoneBridgeRuntime(
    private val scope: CoroutineScope,
    private val link: BridgeLink,
    private val configProvider: GatewayConfigProvider,
    var watchNodeId: String = ""
) : BridgeLink.Listener {
    val session = PhoneBridgeSessionManager()
    val debugLog = mutableListOf<String>()
    @Volatile
    var client: OracleGatewayClient? = null
        private set
    private val runner = PhoneBridgeTurnRunner(
        link = link,
        session = session,
        clientProvider = { client },
        watchNodeId = { watchNodeId.ifBlank { session.authorizedWatchNodeId.orEmpty() } },
        log = { debugLog += it }
    )

    fun start() {
        link.setListener(this)
        debugLog += "bridge_started"
    }

    fun stop() {
        link.setListener(null)
        client?.close()
        client = null
        runner.buffers.release()
    }

    fun authorizeWatch(nodeId: String) {
        session.authorize(nodeId)
        watchNodeId = nodeId
        debugLog += "authorized_watch"
    }

    fun configure(config: GatewayConfig) {
        client?.close()
        client = OracleGatewayClient(config)
        debugLog += "gateway_configured"
    }

    fun configureFromProvider() {
        val config = configProvider.current() ?: return
        configure(config)
    }

    override fun onMessage(senderNodeId: String, path: String, payload: ByteArray) {
        scope.launch { handleMessage(senderNodeId, path, payload) }
    }

    override fun onChannel(senderNodeId: String, path: String, payload: ByteArray) {
        scope.launch { handleChannel(senderNodeId, path, payload) }
    }

    private suspend fun handleMessage(senderNodeId: String, path: String, payload: ByteArray) {
        if (payload.size > BridgeLimits.CONTROL_MESSAGE_MAX_BYTES) {
            debugLog += "control_oversize"
            return
        }
        val envelope = BridgeEnvelope.fromJson(payload)
        if (envelope == null) {
            debugLog += "bad_json"
            return
        }
        if (EnvelopeValidator.isActionCommand(envelope)) {
            debugLog += "action_command_rejected"
            return
        }
        if (!session.isAuthorized(senderNodeId)) {
            debugLog += "unauthorized_node"
            if (path == BridgeLimits.PATH_HELLO) {
                replyHelloFailure(senderNodeId, "UNAUTHORIZED_NODE")
            }
            return
        }
        when (path) {
            BridgeLimits.PATH_HELLO -> handleHello(senderNodeId, envelope)
            BridgeLimits.PATH_STATUS -> handleStatus(senderNodeId, envelope)
            BridgeLimits.PATH_CANCEL -> handleCancel(senderNodeId, envelope)
            else -> debugLog += "unknown_path"
        }
    }

    private suspend fun handleHello(senderNodeId: String, envelope: BridgeEnvelope) {
        if (envelope.protocolVersion != BridgeLimits.PROTOCOL_VERSION) {
            replyHelloFailure(senderNodeId, "PROTOCOL_MISMATCH")
            debugLog += "protocol_mismatch"
            return
        }
        val gw = ensureClient()
        if (gw == null) {
            replyHelloFailure(senderNodeId, "GATEWAY_ERROR")
            return
        }
        when (val status = gw.getStatus()) {
            is GatewayCallResult.Ok -> {
                session.epoch = status.value.epoch
                val handle = session.issueHandle()
                val ack = BridgeEnvelope(
                    protocolVersion = BridgeLimits.PROTOCOL_VERSION,
                    type = "hello_ack",
                    senderNodeId = link.localNodeId,
                    authorizedNodeId = session.authorizedWatchNodeId,
                    sessionHandle = handle,
                    requestId = null,
                    payloadLength = 0,
                    payloadFormat = BridgeLimits.FORMAT_JSON,
                    extras = mapOf(
                        "epoch" to status.value.epoch,
                        "bridgeVersion" to "m2b-phone-bridge",
                        "paired" to true
                    )
                )
                link.sendMessage(senderNodeId, BridgeLimits.PATH_HELLO, ack.toJsonBytes())
                debugLog += "hello_ack"
            }
            is GatewayCallResult.Http -> {
                if (status.status == 401) session.markExpired()
                replyHelloFailure(senderNodeId, status.status.toString())
            }
            is GatewayCallResult.Transport -> replyHelloFailure(senderNodeId, status.code)
        }
    }

    private suspend fun handleStatus(senderNodeId: String, envelope: BridgeEnvelope) {
        if (!session.isKnownSession(envelope.sessionHandle)) {
            debugLog += "unknown_session"
            return
        }
        val gw = ensureClient() ?: return
        val extras = when (val status = gw.getStatus()) {
            is GatewayCallResult.Ok -> {
                session.epoch = status.value.epoch
                mapOf(
                    "paired" to true,
                    "epoch" to status.value.epoch,
                    "busy" to (session.activeRequestId != null),
                    "bridgeVersion" to "m2b-phone-bridge"
                )
            }
            else -> mapOf(
                "paired" to false,
                "epoch" to session.epoch,
                "busy" to false,
                "bridgeVersion" to "m2b-phone-bridge"
            )
        }
        val ack = BridgeEnvelope(
            protocolVersion = BridgeLimits.PROTOCOL_VERSION,
            type = "status_ack",
            senderNodeId = link.localNodeId,
            authorizedNodeId = session.authorizedWatchNodeId,
            sessionHandle = session.sessionHandle,
            requestId = null,
            payloadLength = 0,
            payloadFormat = BridgeLimits.FORMAT_JSON,
            extras = extras
        )
        link.sendMessage(senderNodeId, BridgeLimits.PATH_STATUS, ack.toJsonBytes())
    }

    private suspend fun handleCancel(senderNodeId: String, envelope: BridgeEnvelope) {
        val requestId = envelope.requestId
        if (!requestId.isNullOrBlank()) {
            session.cancel(requestId)
            client?.cancel(requestId)
            runner.buffers.release()
            debugLog += "cancel_hint:${requestId.take(8)}"
        }
    }

    private suspend fun handleChannel(senderNodeId: String, path: String, payload: ByteArray) {
        val pathRequestId = BridgeLimits.requestIdFromUtterancePath(path) ?: run {
            debugLog += "unknown_channel"
            return
        }
        if (!session.isAuthorized(senderNodeId)) {
            debugLog += "unauthorized_node"
            return
        }
        if (payload.size > BridgeLimits.MAX_UTTERANCE_BYTES + BridgeLimits.CHANNEL_METADATA_MAX_BYTES + 4) {
            runner.sendError(pathRequestId, 400, "INVALID_INPUT")
            return
        }
        val framed = try {
            ChannelFraming.decode(payload, BridgeLimits.MAX_UTTERANCE_BYTES)
        } catch (cap: ChannelCapExceeded) {
            debugLog += "utterance_oversize:${cap.received}"
            runner.sendError(pathRequestId, 400, "INVALID_INPUT")
            return
        } catch (_: Throwable) {
            runner.sendError(pathRequestId, 400, "INVALID_INPUT")
            return
        }
        val meta = framed.metadata
        if (meta.protocolVersion != BridgeLimits.PROTOCOL_VERSION) {
            runner.sendError(pathRequestId, "PROTOCOL_MISMATCH", "PROTOCOL_MISMATCH")
            debugLog += "protocol_mismatch"
            return
        }
        if (EnvelopeValidator.isActionCommand(meta)) {
            debugLog += "action_command_rejected"
            return
        }
        if (!session.isKnownSession(meta.sessionHandle)) {
            debugLog += "unknown_session"
            return
        }
        if (meta.requestId != pathRequestId || !BridgeLimits.isValidRequestId(pathRequestId)) {
            debugLog += "request_id_mismatch"
            runner.sendError(pathRequestId, 400, "INVALID_INPUT")
            return
        }
        if (meta.payloadFormat != BridgeLimits.FORMAT_UTTERANCE) {
            runner.sendError(pathRequestId, 400, "INVALID_INPUT")
            return
        }
        if (session.isTerminal(pathRequestId)) {
            debugLog += "stale_response_dropped:${pathRequestId.take(8)}"
            return
        }
        if (!session.beginTurn(pathRequestId)) {
            runner.sendError(pathRequestId, 429, null)
            return
        }
        runner.runTurn(pathRequestId, framed.payload)
    }

    private suspend fun replyHelloFailure(senderNodeId: String, code: String) {
        val ack = BridgeEnvelope(
            protocolVersion = if (code == "PROTOCOL_MISMATCH") 2 else BridgeLimits.PROTOCOL_VERSION,
            type = "hello_ack",
            senderNodeId = link.localNodeId,
            authorizedNodeId = session.authorizedWatchNodeId,
            sessionHandle = null,
            requestId = null,
            payloadLength = 0,
            payloadFormat = BridgeLimits.FORMAT_JSON,
            extras = mapOf("ok" to false, "code" to code)
        )
        link.sendMessage(senderNodeId, BridgeLimits.PATH_HELLO, ack.toJsonBytes())
    }

    private fun ensureClient(): OracleGatewayClient? {
        client?.let { return it }
        val config = configProvider.current() ?: return null
        configure(config)
        return client
    }
}
