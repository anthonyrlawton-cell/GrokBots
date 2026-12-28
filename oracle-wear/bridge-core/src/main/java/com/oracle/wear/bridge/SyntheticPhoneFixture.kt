package com.oracle.wear.bridge

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Debug synthetic phone bridge. Holds a simulated gateway v0.5 with synthetic responses.
 * Never contacts a real PC. [syntheticPaired] is a fixture-only flag; the literal GET /status
 * value that means "paired" is unverified (blocker B-4) and is not hardcoded as confirmed.
 */
class SyntheticPhoneFixture(
    private val scope: CoroutineScope,
    private val link: BridgeLink,
    var watchNodeId: String,
    var scenario: FixtureScenario = FixtureScenario.HAPPY_PATH,
    var syntheticPaired: Boolean = true,
    var errorStage: FixtureErrorStage = FixtureErrorStage.CHAT,
    private val handshakeDelayMs: Long = 20L,
    private val stageDelayMs: Long = 30L
) : BridgeLink.Listener {

    val transcribeCount = AtomicInteger(0)
    val chatCount = AtomicInteger(0)
    val speakCount = AtomicInteger(0)
    val utteranceSendObserved = AtomicInteger(0)
    val debugLog = mutableListOf<String>()

    var epoch: String = "epoch-1"
        private set
    var authorizedWatchNodeId: String = watchNodeId
    var sessionHandle: String? = null
        private set
    var lastIssuedHandle: String? = null
        private set

    private val canceled = ConcurrentHashMap.newKeySet<String>()
    private val seenRequestIds = ConcurrentHashMap.newKeySet<String>()
    private var activeRequestId: String? = null

    fun start() {
        link.setListener(this)
        debugLog += "fixture_started"
    }

    fun stop() {
        link.setListener(null)
    }

    fun restart() {
        sessionHandle = null
        epoch = "epoch-${System.currentTimeMillis()}"
        canceled.clear()
        seenRequestIds.clear()
        activeRequestId = null
        debugLog += "fixture_restart epoch=$epoch"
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
        if (envelope.protocolVersion != BridgeLimits.PROTOCOL_VERSION && path != BridgeLimits.PATH_HELLO) {
            debugLog += "protocol_mismatch"
            return
        }
        when (path) {
            BridgeLimits.PATH_HELLO -> handleHello(senderNodeId, envelope)
            BridgeLimits.PATH_STATUS -> handleStatus(senderNodeId, envelope)
            BridgeLimits.PATH_CANCEL -> handleCancel(senderNodeId, envelope)
            else -> debugLog += "unknown_path:$path"
        }
    }

    private suspend fun handleHello(senderNodeId: String, envelope: BridgeEnvelope) {
        delay(handshakeDelayMs)
        if (scenario == FixtureScenario.PROTOCOL_MISMATCH) {
            replyHelloFailure(senderNodeId, "PROTOCOL_MISMATCH")
            return
        }
        if (envelope.protocolVersion != BridgeLimits.PROTOCOL_VERSION) {
            replyHelloFailure(senderNodeId, "PROTOCOL_MISMATCH")
            debugLog += "protocol_mismatch"
            return
        }
        if (scenario == FixtureScenario.UNAUTHORIZED_NODE || senderNodeId != authorizedWatchNodeId) {
            replyHelloFailure(senderNodeId, "UNAUTHORIZED_NODE")
            debugLog += "unauthorized_node"
            return
        }
        if (!syntheticPaired) {
            replyHelloFailure(senderNodeId, "UNAUTHORIZED_NODE")
            return
        }
        val handle = "sess-" + UUID.randomUUID().toString()
        sessionHandle = handle
        lastIssuedHandle = handle
        val ack = BridgeEnvelope(
            protocolVersion = BridgeLimits.PROTOCOL_VERSION,
            type = "hello_ack",
            senderNodeId = link.localNodeId,
            authorizedNodeId = authorizedWatchNodeId,
            sessionHandle = handle,
            requestId = null,
            payloadLength = 0,
            payloadFormat = BridgeLimits.FORMAT_JSON,
            extras = mapOf(
                "epoch" to epoch,
                "bridgeVersion" to "synthetic-m2a",
                "paired" to syntheticPaired,
                "syntheticPaired" to syntheticPaired
            )
        )
        link.sendMessage(senderNodeId, BridgeLimits.PATH_HELLO, ack.toJsonBytes())
        debugLog += "hello_ack"
    }

    private suspend fun replyHelloFailure(senderNodeId: String, code: String) {
        val ack = BridgeEnvelope(
            protocolVersion = if (scenario == FixtureScenario.PROTOCOL_MISMATCH) 2 else BridgeLimits.PROTOCOL_VERSION,
            type = "hello_ack",
            senderNodeId = link.localNodeId,
            authorizedNodeId = authorizedWatchNodeId,
            sessionHandle = null,
            requestId = null,
            payloadLength = 0,
            payloadFormat = BridgeLimits.FORMAT_JSON,
            extras = mapOf("ok" to false, "code" to code)
        )
        link.sendMessage(senderNodeId, BridgeLimits.PATH_HELLO, ack.toJsonBytes())
    }

    private suspend fun handleStatus(senderNodeId: String, envelope: BridgeEnvelope) {
        if (senderNodeId != authorizedWatchNodeId) {
            debugLog += "unauthorized_node"
            return
        }
        if (envelope.sessionHandle != sessionHandle) {
            debugLog += "unknown_session"
            sendUnknownSession(senderNodeId)
            return
        }
        val ack = BridgeEnvelope(
            protocolVersion = BridgeLimits.PROTOCOL_VERSION,
            type = "status_ack",
            senderNodeId = link.localNodeId,
            authorizedNodeId = authorizedWatchNodeId,
            sessionHandle = sessionHandle,
            requestId = null,
            payloadLength = 0,
            payloadFormat = BridgeLimits.FORMAT_JSON,
            extras = mapOf(
                "paired" to syntheticPaired,
                "syntheticPaired" to syntheticPaired,
                "epoch" to epoch,
                "busy" to false,
                "bridgeVersion" to "synthetic-m2a"
            )
        )
        link.sendMessage(senderNodeId, BridgeLimits.PATH_STATUS, ack.toJsonBytes())
    }

    private suspend fun handleCancel(senderNodeId: String, envelope: BridgeEnvelope) {
        if (senderNodeId != authorizedWatchNodeId) {
            debugLog += "unauthorized_node"
            return
        }
        val requestId = envelope.requestId
        if (!requestId.isNullOrBlank()) {
            canceled += requestId
            debugLog += "cancel_hint:$requestId"
        }
        // Cancel is local on the watch. The fixture does not claim the PC stopped work.
    }

    private suspend fun handleChannel(senderNodeId: String, path: String, payload: ByteArray) {
        val pathRequestId = BridgeLimits.requestIdFromUtterancePath(path)
        if (pathRequestId == null) {
            debugLog += "unknown_channel:$path"
            return
        }
        utteranceSendObserved.incrementAndGet()
        if (payload.size > BridgeLimits.MAX_UTTERANCE_BYTES + BridgeLimits.CHANNEL_METADATA_MAX_BYTES + 4) {
            sendError(pathRequestId, 400, null, "INVALID_INPUT")
            return
        }
        val framed = try {
            ChannelFraming.decode(payload, BridgeLimits.MAX_UTTERANCE_BYTES)
        } catch (cap: ChannelCapExceeded) {
            debugLog += "utterance_oversize:${cap.received}"
            sendError(pathRequestId, 400, null, "INVALID_INPUT")
            return
        } catch (_: Throwable) {
            sendError(pathRequestId, 400, null, "INVALID_INPUT")
            return
        }
        val meta = framed.metadata
        if (senderNodeId != authorizedWatchNodeId || scenario == FixtureScenario.UNAUTHORIZED_NODE) {
            debugLog += "unauthorized_node"
            return
        }
        if (meta.protocolVersion != BridgeLimits.PROTOCOL_VERSION) {
            sendError(pathRequestId, 400, null, "PROTOCOL_MISMATCH")
            debugLog += "protocol_mismatch"
            return
        }
        if (EnvelopeValidator.isActionCommand(meta)) {
            debugLog += "action_command_rejected"
            return
        }
        if (meta.sessionHandle != sessionHandle || scenario == FixtureScenario.UNKNOWN_SESSION) {
            debugLog += "unknown_session"
            sendUnknownSession(senderNodeId, pathRequestId)
            return
        }
        if (meta.requestId != pathRequestId || !BridgeLimits.isValidRequestId(pathRequestId)) {
            debugLog += "request_id_mismatch"
            sendError(pathRequestId, 400, null, "INVALID_INPUT")
            return
        }
        if (meta.payloadLength != null && meta.payloadLength != framed.payload.size) {
            sendError(pathRequestId, 400, null, "INVALID_INPUT")
            return
        }
        if (meta.payloadFormat != BridgeLimits.FORMAT_UTTERANCE) {
            sendError(pathRequestId, 400, null, "INVALID_INPUT")
            return
        }
        processUtterance(pathRequestId, framed.payload)
    }

    private suspend fun processUtterance(requestId: String, wav: ByteArray) {
        if (canceled.contains(requestId)) return
        if (activeRequestId != null && activeRequestId != requestId) {
            sendError(requestId, 409, "REQUEST_ID_CONFLICT", "REQUEST_ID_CONFLICT")
            return
        }
        if (!seenRequestIds.add(requestId) || scenario == FixtureScenario.HTTP_409_CONFLICT && errorStage == FixtureErrorStage.CHAT) {
            if (scenario == FixtureScenario.HTTP_409_CONFLICT) {
                maybeHttpError(requestId, FixtureErrorStage.CHAT)
                return
            }
        }
        activeRequestId = requestId

        val parsed = WavCodec.parseUtterance(wav)
        if (parsed is WavParseResult.Rejected) {
            sendError(requestId, 400, null, "INVALID_INPUT")
            activeRequestId = null
            return
        }

        if (scenario == FixtureScenario.TIMEOUT_TRANSCRIBE) {
            debugLog += "hold_transcribe:$requestId"
            return
        }

        delay(stageDelayMs)
        if (canceled.contains(requestId)) {
            maybeLateAfterCancel(requestId)
            return
        }

        if (maybeHttpError(requestId, FixtureErrorStage.TRANSCRIBE)) return

        transcribeCount.incrementAndGet()
        sendEvent(
            requestId,
            mapOf(
                "event" to "FinalTranscript",
                "text" to SyntheticAudio.TRANSCRIPT,
                "epoch" to epoch
            )
        )

        if (scenario == FixtureScenario.TIMEOUT_CHAT) {
            debugLog += "hold_chat:$requestId"
            return
        }
        if (scenario == FixtureScenario.DISCONNECT_MID_REQUEST) {
            debugLog += "disconnect_mid_request:$requestId"
            return
        }

        delay(stageDelayMs)
        if (canceled.contains(requestId)) {
            maybeLateAfterCancel(requestId)
            return
        }
        sendEvent(requestId, mapOf("event" to "Thinking", "epoch" to epoch))

        if (maybeHttpError(requestId, FixtureErrorStage.CHAT)) return

        chatCount.incrementAndGet()
        val reused = scenario == FixtureScenario.REUSED_ONCE || scenario == FixtureScenario.REUSED_TWICE
        val speechId = if (scenario == FixtureScenario.TEXT_ONLY) null else SyntheticAudio.SPEECH_ID
        sendEvent(
            requestId,
            mapOf(
                "event" to "ResponseReady",
                "text" to SyntheticAudio.REPLY,
                "reused" to reused,
                "speechId" to speechId,
                "serverMs" to stageDelayMs,
                "epoch" to epoch
            )
        )
        if (scenario == FixtureScenario.REUSED_TWICE) {
            delay(10)
            sendEvent(
                requestId,
                mapOf(
                    "event" to "ResponseReady",
                    "text" to SyntheticAudio.REPLY,
                    "reused" to true,
                    "speechId" to speechId,
                    "serverMs" to stageDelayMs,
                    "epoch" to epoch
                )
            )
        }

        if (speechId == null) {
            activeRequestId = null
            return
        }
        if (scenario == FixtureScenario.TIMEOUT_SPEAK) {
            debugLog += "hold_speak:$requestId"
            return
        }
        if (maybeHttpError(requestId, FixtureErrorStage.SPEAK) || scenario == FixtureScenario.SPEAK_FAIL) {
            sendEvent(
                requestId,
                mapOf(
                    "event" to "Error",
                    "code" to 503,
                    "reason" to "SPEAK_FAILED",
                    "epoch" to epoch
                )
            )
            activeRequestId = null
            return
        }

        delay(stageDelayMs)
        if (canceled.contains(requestId)) {
            maybeLateAfterCancel(requestId)
            return
        }
        speakCount.incrementAndGet()
        val replyWav = when (scenario) {
            FixtureScenario.REPLY_16K -> SyntheticAudio.replyWav16k()
            FixtureScenario.MALFORMED_WAV -> byteArrayOf(1, 2, 3, 4)
            else -> SyntheticAudio.replyWav24k()
        }
        if (scenario == FixtureScenario.MALFORMED_WAV) {
            speakCount.incrementAndGet()
            sendRawMalformedReply(requestId, replyWav)
        } else {
            sendReply(requestId, replyWav)
        }
        activeRequestId = null
    }

    private suspend fun maybeHttpError(requestId: String, stage: FixtureErrorStage): Boolean {
        if (errorStage != stage) return false
        val code = when (scenario) {
            FixtureScenario.HTTP_401 -> 401
            FixtureScenario.HTTP_409_EPOCH -> 409
            FixtureScenario.HTTP_409_CONFLICT -> 409
            FixtureScenario.HTTP_429 -> 429
            FixtureScenario.HTTP_400 -> 400
            FixtureScenario.HTTP_503 -> 503
            else -> return false
        }
        val reason = when (scenario) {
            FixtureScenario.HTTP_409_EPOCH -> "EPOCH_MISMATCH"
            FixtureScenario.HTTP_409_CONFLICT -> "REQUEST_ID_CONFLICT"
            else -> null
        }
        sendError(requestId, code, reason, code.toString())
        activeRequestId = null
        return true
    }

    private suspend fun maybeLateAfterCancel(requestId: String) {
        if (scenario != FixtureScenario.LATE_AFTER_CANCEL) return
        sendEvent(
            requestId,
            mapOf(
                "event" to "ResponseReady",
                "text" to SyntheticAudio.REPLY,
                "reused" to false,
                "speechId" to SyntheticAudio.SPEECH_ID,
                "epoch" to epoch
            )
        )
        sendReply(requestId, SyntheticAudio.replyWav24k())
        debugLog += "late_after_cancel:$requestId"
    }

    suspend fun emitLateReply(requestId: String) {
        sendEvent(
            requestId,
            mapOf(
                "event" to "ResponseReady",
                "text" to SyntheticAudio.REPLY,
                "speechId" to SyntheticAudio.SPEECH_ID,
                "epoch" to epoch
            )
        )
        sendReply(requestId, SyntheticAudio.replyWav24k())
    }

    private suspend fun sendReply(requestId: String, wav: ByteArray) {
        val parsedReply = WavCodec.parseReply(wav)
        val rate = (parsedReply as? WavParseResult.Ok)?.format?.sampleRateHz
            ?: BridgeLimits.SAMPLE_RATE_REPLY_HZ
        val meta = BridgeEnvelope(
            protocolVersion = BridgeLimits.PROTOCOL_VERSION,
            type = "reply_meta",
            senderNodeId = link.localNodeId,
            authorizedNodeId = authorizedWatchNodeId,
            sessionHandle = sessionHandle,
            requestId = requestId,
            payloadLength = wav.size,
            payloadFormat = if (rate == BridgeLimits.SAMPLE_RATE_UTTERANCE_HZ) {
                BridgeLimits.FORMAT_REPLY_16K
            } else {
                BridgeLimits.FORMAT_REPLY_24K
            }
        )
        val framed = ChannelFraming.encode(meta, wav)
        link.sendChannel(watchNodeId, BridgeLimits.replyPath(requestId), framed)
        debugLog += "reply:$requestId bytes=${wav.size}"
    }

    suspend fun sendRawReply(requestId: String, framedOrRaw: ByteArray, pathRequestId: String = requestId) {
        link.sendChannel(watchNodeId, BridgeLimits.replyPath(pathRequestId), framedOrRaw)
    }

    private suspend fun sendRawMalformedReply(requestId: String, wav: ByteArray) {
        val meta = BridgeEnvelope(
            protocolVersion = BridgeLimits.PROTOCOL_VERSION,
            type = "reply_meta",
            senderNodeId = link.localNodeId,
            authorizedNodeId = authorizedWatchNodeId,
            sessionHandle = sessionHandle,
            requestId = requestId,
            payloadLength = wav.size,
            payloadFormat = BridgeLimits.FORMAT_REPLY_24K
        )
        link.sendChannel(watchNodeId, BridgeLimits.replyPath(requestId), ChannelFraming.encode(meta, wav))
        debugLog += "malformed_reply:$requestId"
    }

    private suspend fun sendEvent(requestId: String, extras: Map<String, Any?>) {
        val envelope = BridgeEnvelope(
            protocolVersion = if (scenario == FixtureScenario.PROTOCOL_MISMATCH) 99 else BridgeLimits.PROTOCOL_VERSION,
            type = "event",
            senderNodeId = link.localNodeId,
            authorizedNodeId = authorizedWatchNodeId,
            sessionHandle = sessionHandle,
            requestId = requestId,
            payloadLength = 0,
            payloadFormat = BridgeLimits.FORMAT_JSON,
            extras = extras
        )
        val target = watchNodeId
        link.sendMessage(target, BridgeLimits.PATH_EVENT, envelope.toJsonBytes())
        debugLog += "event:${extras["event"]}:$requestId"
    }

    suspend fun sendActionCommand() {
        val envelope = BridgeEnvelope(
            protocolVersion = BridgeLimits.PROTOCOL_VERSION,
            type = "action",
            senderNodeId = link.localNodeId,
            authorizedNodeId = authorizedWatchNodeId,
            sessionHandle = sessionHandle,
            requestId = null,
            payloadLength = 0,
            payloadFormat = BridgeLimits.FORMAT_JSON,
            extras = mapOf("command" to "launch app")
        )
        link.sendMessage(watchNodeId, BridgeLimits.PATH_EVENT, envelope.toJsonBytes())
    }

    private suspend fun sendError(requestId: String, code: Int, reason: String?, mapped: String) {
        sendEvent(
            requestId,
            mapOf(
                "event" to "Error",
                "code" to code,
                "reason" to reason,
                "mapped" to mapped,
                "epoch" to epoch
            )
        )
    }

    private suspend fun sendUnknownSession(senderNodeId: String, requestId: String? = null) {
        val envelope = BridgeEnvelope(
            protocolVersion = BridgeLimits.PROTOCOL_VERSION,
            type = "event",
            senderNodeId = link.localNodeId,
            authorizedNodeId = authorizedWatchNodeId,
            sessionHandle = "stale-handle",
            requestId = requestId,
            payloadLength = 0,
            payloadFormat = BridgeLimits.FORMAT_JSON,
            extras = mapOf("event" to "Error", "code" to "UNKNOWN_SESSION")
        )
        link.sendMessage(senderNodeId, BridgeLimits.PATH_EVENT, envelope.toJsonBytes())
    }
}
