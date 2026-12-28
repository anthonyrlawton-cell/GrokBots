package com.oracle.wear.transport

import com.oracle.wear.bridge.BridgeEnvelope
import com.oracle.wear.bridge.BridgeLimits
import com.oracle.wear.bridge.BridgeLink
import com.oracle.wear.bridge.CapabilityDirectory
import com.oracle.wear.bridge.ChannelCapExceeded
import com.oracle.wear.bridge.ChannelFraming
import com.oracle.wear.bridge.EnvelopeRejectReason
import com.oracle.wear.bridge.EnvelopeValidator
import com.oracle.wear.bridge.StageTimeouts
import com.oracle.wear.bridge.WavCodec
import com.oracle.wear.bridge.WavParseResult
import com.oracle.wear.bridge.bool
import com.oracle.wear.bridge.int
import com.oracle.wear.bridge.long
import com.oracle.wear.bridge.str
import com.oracle.wear.config.OracleConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Watch-side adapter for the proposed Watch <-> Phone bridge.
 * Talks only to a synthetic debug fixture in Milestone 2A. Never holds PC secrets.
 * sessionHandle is opaque, in-memory, and is never a PC token.
 */
class PhoneBridgeOracleTransport(
    private val scope: CoroutineScope,
    private val link: BridgeLink,
    private val directory: CapabilityDirectory,
    startPaired: Boolean = false,
    initialAuthorizedNodeId: String? = null,
    private val timeouts: StageTimeouts = StageTimeouts.LIVE,
    private val handshakeTimeoutMs: Long = OracleConfig.CONNECT_TIMEOUT_MS
) : OracleTransport, BridgeLink.Listener {

    override val transportLabel: String = OracleConfig.BRIDGE_FIXTURE_DISPLAY_NAME
    override val isSimulated: Boolean = true
    override val handlesOwnTimeouts: Boolean = true

    private val _connectionState = MutableStateFlow(
        if (startPaired) TransportConnectionState.DISCONNECTED else TransportConnectionState.UNPAIRED
    )
    override val connectionState: StateFlow<TransportConnectionState> = _connectionState.asStateFlow()

    private val _pairingInfo = MutableStateFlow<PairingInfo?>(
        if (startPaired && initialAuthorizedNodeId != null) {
            fixturePairing(initialAuthorizedNodeId)
        } else {
            null
        }
    )
    override val pairingInfo: StateFlow<PairingInfo?> = _pairingInfo.asStateFlow()

    private val _events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 64)
    override val events: Flow<TransportEvent> = _events.asSharedFlow()

    val sendCount = AtomicInteger(0)
    val sentRequestIds = mutableListOf<String>()
    val debugLog = mutableListOf<String>()
    val staleDropped = AtomicInteger(0)

    @Volatile
    var sessionHandle: String? = null
        private set
    @Volatile
    var authorizedNodeId: String? = initialAuthorizedNodeId
        private set
    @Volatile
    var currentEpoch: String? = null
        private set
    @Volatile
    var lastConnectError: FailureCode? = null
        private set
    override val lastConnectFailure: FailureCode?
        get() = lastConnectError
    @Volatile
    var lastConnectCopy: String? = null
        private set
    override val lastConnectUserMessage: String?
        get() = lastConnectCopy

    private var helloWaiter: CompletableDeferred<BridgeEnvelope>? = null
    private var activeRequestId: String? = null
    private val terminal = ConcurrentHashMap.newKeySet<String>()
    private var pendingReplyText: String? = null
    private var pendingSpeechId: String? = null
    private var pendingReused: Boolean = false
    private var pendingLatency: Long = 0L
    private var displayedRequestId: String? = null
    private var transcribeJob: Job? = null
    private var chatJob: Job? = null
    private var speakJob: Job? = null
    private var requestStartedAt: Long = 0L
    private var utteranceWavAccepted: ByteArray? = null

    init {
        link.setListener(this)
    }

    override fun restorePairing(info: PairingInfo) {
        _pairingInfo.value = info
        authorizedNodeId = info.authorizedNodeId
        if (_connectionState.value == TransportConnectionState.UNPAIRED) {
            _connectionState.value = TransportConnectionState.DISCONNECTED
        }
    }

    override suspend fun pair(): Result<PairingInfo> {
        val nodes = directory.findCapableNodes()
        if (nodes.isEmpty()) {
            return Result.failure(IllegalStateException("no capable fixture node"))
        }
        if (nodes.size > 1) {
            return Result.failure(IllegalStateException("multiple capable nodes require explicit selection"))
        }
        val node = nodes.first()
        authorizedNodeId = node.nodeId
        val info = fixturePairing(node.nodeId)
        _pairingInfo.value = info
        _connectionState.value = TransportConnectionState.DISCONNECTED
        debugLog += "paired node=${node.nodeId.take(8)}"
        return Result.success(info)
    }

    suspend fun pairWithNode(nodeId: String): Result<PairingInfo> {
        authorizedNodeId = nodeId
        val info = fixturePairing(nodeId)
        _pairingInfo.value = info
        _connectionState.value = TransportConnectionState.DISCONNECTED
        return Result.success(info)
    }

    override suspend fun unpair(): Result<Unit> {
        cancelTimers()
        sessionHandle = null
        authorizedNodeId = null
        currentEpoch = null
        activeRequestId = null
        _pairingInfo.value = null
        _connectionState.value = TransportConnectionState.UNPAIRED
        debugLog += "unpaired"
        return Result.success(Unit)
    }

    override suspend fun connect(): Result<Unit> {
        val nodeId = authorizedNodeId ?: _pairingInfo.value?.authorizedNodeId
        if (nodeId.isNullOrBlank()) {
            _connectionState.value = TransportConnectionState.UNPAIRED
            return Result.failure(IllegalStateException("unpaired"))
        }
        authorizedNodeId = nodeId
        _connectionState.value = TransportConnectionState.CONNECTING
        lastConnectError = null
        val waiter = CompletableDeferred<BridgeEnvelope>()
        helloWaiter = waiter
        val hello = BridgeEnvelope.hello(link.localNodeId, nodeId)
        link.sendMessage(nodeId, BridgeLimits.PATH_HELLO, hello.toJsonBytes())
        val ack = withTimeoutOrNull(handshakeTimeoutMs) { waiter.await() }
        helloWaiter = null
        if (ack == null) {
            _connectionState.value = TransportConnectionState.DISCONNECTED
            lastConnectError = FailureCode.TIMEOUT
            return Result.failure(IllegalStateException("handshake timeout"))
        }
        if (ack.protocolVersion != BridgeLimits.PROTOCOL_VERSION) {
            lastConnectError = FailureCode.PROTOCOL_MISMATCH
            lastConnectCopy = OracleConfig.COPY_BRIDGE_VERSION
            _connectionState.value = TransportConnectionState.DISCONNECTED
            debugLog += "protocol_mismatch"
            return Result.failure(IllegalStateException(OracleConfig.COPY_BRIDGE_VERSION))
        }
        val code = ack.extras.str("code")
        if (ack.extras.bool("ok") == false || ack.sessionHandle.isNullOrBlank()) {
            lastConnectError = when (code) {
                "PROTOCOL_MISMATCH" -> FailureCode.PROTOCOL_MISMATCH
                "401", "STATUS_UNPAIRED" -> FailureCode.UNPAIRED_OR_REVOKED
                "UNAUTHORIZED_NODE" -> FailureCode.UNAUTHORIZED_NODE
                else -> FailureCode.GATEWAY_ERROR
            }
            _connectionState.value = TransportConnectionState.DISCONNECTED
            debugLog += "hello_rejected:$code"
            val copy = helloFailureCopy(code)
            lastConnectCopy = copy
            return Result.failure(IllegalStateException(copy))
        }
        sessionHandle = ack.sessionHandle
        currentEpoch = ack.extras.str("epoch")
        _connectionState.value = TransportConnectionState.CONNECTED
        debugLog += "connected"
        return Result.success(Unit)
    }

    override suspend fun disconnect() {
        cancelTimers()
        sessionHandle = null
        if (_pairingInfo.value == null) {
            _connectionState.value = TransportConnectionState.UNPAIRED
        } else {
            _connectionState.value = TransportConnectionState.DISCONNECTED
        }
        debugLog += "disconnected"
    }

    override suspend fun sendUtterance(requestId: String, audioPcm16k: ByteArray): Result<Unit> {
        sendCount.incrementAndGet()
        sentRequestIds += requestId
        debugLog += "sendUtterance:${requestId.take(8)}"
        if (!BridgeLimits.isValidRequestId(requestId)) {
            emitFailed(requestId, FailureCode.INVALID_INPUT, OracleConfig.COPY_INVALID_INPUT)
            return Result.failure(IllegalArgumentException("invalid requestId"))
        }
        if (_connectionState.value != TransportConnectionState.CONNECTED || sessionHandle == null) {
            emitFailed(requestId, FailureCode.DISCONNECTED, OracleConfig.COPY_CONNECTION_LOST)
            return Result.failure(IllegalStateException("not connected"))
        }
        val wav = if (WavCodec.looksLikeWav(audioPcm16k)) {
            audioPcm16k
        } else {
            WavCodec.encodeUtteranceWav(audioPcm16k)
        }
        when (val parsed = WavCodec.parseUtterance(wav)) {
            is WavParseResult.Rejected -> {
                emitFailed(requestId, FailureCode.INVALID_INPUT, OracleConfig.COPY_INVALID_INPUT)
                debugLog += "utterance_rejected:${parsed.reason}"
                return Result.failure(IllegalArgumentException(parsed.reason))
            }
            is WavParseResult.Ok -> utteranceWavAccepted = wav
        }
        if (wav.size > BridgeLimits.MAX_UTTERANCE_BYTES) {
            emitFailed(requestId, FailureCode.INVALID_INPUT, OracleConfig.COPY_INVALID_INPUT)
            return Result.failure(IllegalArgumentException("oversize utterance"))
        }
        activeRequestId = requestId
        pendingReplyText = null
        pendingSpeechId = null
        pendingReused = false
        displayedRequestId = null
        requestStartedAt = System.currentTimeMillis()
        val nodeId = authorizedNodeId ?: return Result.failure(IllegalStateException("no node"))
        val meta = BridgeEnvelope(
            protocolVersion = BridgeLimits.PROTOCOL_VERSION,
            type = "utterance_meta",
            senderNodeId = link.localNodeId,
            authorizedNodeId = nodeId,
            sessionHandle = sessionHandle,
            requestId = requestId,
            payloadLength = wav.size,
            payloadFormat = BridgeLimits.FORMAT_UTTERANCE
        )
        val framed = ChannelFraming.encode(meta, wav)
        armTranscribeTimeout(requestId)
        link.sendChannel(nodeId, BridgeLimits.utterancePath(requestId), framed)
        return Result.success(Unit)
    }

    override suspend fun cancel(requestId: String) {
        terminal += requestId
        if (activeRequestId == requestId) activeRequestId = null
        cancelTimers()
        debugLog += "cancel:${requestId.take(8)}"
        val nodeId = authorizedNodeId
        val handle = sessionHandle
        if (nodeId != null && handle != null) {
            val envelope = BridgeEnvelope(
                protocolVersion = BridgeLimits.PROTOCOL_VERSION,
                type = "cancel",
                senderNodeId = link.localNodeId,
                authorizedNodeId = nodeId,
                sessionHandle = handle,
                requestId = requestId,
                payloadLength = 0,
                payloadFormat = BridgeLimits.FORMAT_JSON
            )
            try {
                link.sendMessage(nodeId, BridgeLimits.PATH_CANCEL, envelope.toJsonBytes())
            } catch (_: Throwable) {
                debugLog += "cancel_hint_lost:${requestId.take(8)}"
            }
        }
    }

    override fun onMessage(senderNodeId: String, path: String, payload: ByteArray) {
        scope.launch { handleMessage(senderNodeId, path, payload) }
    }

    override fun onChannel(senderNodeId: String, path: String, payload: ByteArray) {
        scope.launch { handleReplyChannel(senderNodeId, path, payload) }
    }

    fun onLinkLost() {
        scope.launch {
            val id = activeRequestId
            cancelTimers()
            sessionHandle = null
            _connectionState.value = if (_pairingInfo.value == null) {
                TransportConnectionState.UNPAIRED
            } else {
                TransportConnectionState.DISCONNECTED
            }
            if (id != null) {
                terminal += id
                activeRequestId = null
                emitFailed(id, FailureCode.DISCONNECTED, OracleConfig.COPY_CONNECTION_LOST)
            }
        }
    }

    private suspend fun handleMessage(senderNodeId: String, path: String, payload: ByteArray) {
        val envelope = BridgeEnvelope.fromJson(payload)
        if (envelope == null) {
            debugLog += "bad_json"
            return
        }
        if (payload.size > BridgeLimits.CONTROL_MESSAGE_MAX_BYTES) {
            debugLog += "control_oversize"
            return
        }
        if (EnvelopeValidator.isActionCommand(envelope)) {
            debugLog += "action_command_rejected"
            return
        }
        val authorized = authorizedNodeId
        if (authorized != null && senderNodeId != authorized) {
            debugLog += "unauthorized_node"
            return
        }
        if (envelope.protocolVersion != BridgeLimits.PROTOCOL_VERSION) {
            debugLog += "protocol_mismatch"
            if (path == BridgeLimits.PATH_HELLO) {
                helloWaiter?.complete(envelope)
            } else {
                surfaceProtocolMismatch()
            }
            return
        }
        when (path) {
            BridgeLimits.PATH_HELLO -> helloWaiter?.complete(envelope)
            BridgeLimits.PATH_STATUS -> Unit
            BridgeLimits.PATH_EVENT -> handleEvent(envelope)
            else -> debugLog += "ignored_path:$path"
        }
    }

    private suspend fun handleEvent(envelope: BridgeEnvelope) {
        if (envelope.sessionHandle != sessionHandle) {
            debugLog += "unknown_session"
            if (sessionHandle != null && envelope.sessionHandle != null) {
                sessionHandle = null
                _connectionState.value = TransportConnectionState.DISCONNECTED
            }
            return
        }
        val requestId = envelope.requestId
        if (requestId.isNullOrBlank() || requestId != activeRequestId || terminal.contains(requestId)) {
            staleDropped.incrementAndGet()
            debugLog += "stale_response_dropped:${requestId?.take(8)}"
            if (!requestId.isNullOrBlank()) {
                _events.emit(
                    TransportEvent.RequestFailed(requestId, FailureCode.CANCELED, "stale")
                )
            }
            return
        }
        when (envelope.extras.str("event")) {
            "FinalTranscript" -> {
                transcribeJob?.cancel()
                val text = envelope.extras.str("text").orEmpty()
                _events.emit(TransportEvent.FinalTranscript(requestId, text))
                armChatTimeout(requestId)
            }
            "Thinking" -> {
                _events.emit(TransportEvent.Thinking(requestId))
            }
            "ResponseReady" -> onResponseText(requestId, envelope)
            "Error" -> onErrorEvent(requestId, envelope)
            else -> debugLog += "unknown_event"
        }
    }

    private suspend fun onResponseText(requestId: String, envelope: BridgeEnvelope) {
        chatJob?.cancel()
        val reused = envelope.extras.bool("reused") == true
        if (reused && displayedRequestId == requestId) {
            debugLog += "reused_duplicate_ignored:${requestId.take(8)}"
            return
        }
        if (reused && terminal.contains(requestId)) {
            staleDropped.incrementAndGet()
            debugLog += "stale_response_dropped:${requestId.take(8)}"
            return
        }
        val text = envelope.extras.str("text").orEmpty()
        val speechId = envelope.extras.str("speechId")
        pendingReplyText = text
        pendingSpeechId = speechId
        pendingReused = reused
        pendingLatency = envelope.extras.long("serverMs") ?: (System.currentTimeMillis() - requestStartedAt)
        if (speechId.isNullOrBlank()) {
            displayedRequestId = requestId
            terminal += requestId
            activeRequestId = null
            _events.emit(
                TransportEvent.ResponseReady(
                    requestId = requestId,
                    responseText = text,
                    audioPayload = null,
                    latencyMs = pendingLatency,
                    reused = reused,
                    speechId = null,
                    readyCue = OracleConfig.COPY_TEXT_ONLY
                )
            )
            return
        }
        armSpeakTimeout(requestId)
    }

    private suspend fun onErrorEvent(requestId: String, envelope: BridgeEnvelope) {
        cancelTimers()
        val codeValue = envelope.extras["code"]
        val reason = envelope.extras.str("reason")
        val speakFailed = reason == "SPEAK_FAILED" || reason == "SPEAK_TIMEOUT"
        if (speakFailed && !pendingReplyText.isNullOrBlank()) {
            displayedRequestId = requestId
            terminal += requestId
            activeRequestId = null
            _events.emit(
                TransportEvent.ResponseReady(
                    requestId = requestId,
                    responseText = pendingReplyText.orEmpty(),
                    audioPayload = null,
                    latencyMs = pendingLatency,
                    reused = pendingReused,
                    speechId = pendingSpeechId,
                    readyCue = if (reason == "SPEAK_TIMEOUT") {
                        OracleConfig.COPY_VOICE_TIMEOUT
                    } else {
                        OracleConfig.COPY_VOICE_UNAVAILABLE
                    }
                )
            )
            return
        }
        val mapped = mapFailure(codeValue, reason)
        if (mapped.first == FailureCode.UNPAIRED_OR_REVOKED) {
            sessionHandle = null
        }
        terminal += requestId
        activeRequestId = null
        emitFailed(requestId, mapped.first, mapped.second)
    }

    private suspend fun handleReplyChannel(senderNodeId: String, path: String, payload: ByteArray) {
        val pathRequestId = BridgeLimits.requestIdFromReplyPath(path)
        if (pathRequestId == null) {
            debugLog += "unknown_reply_path"
            return
        }
        val authorized = authorizedNodeId
        if (authorized != null && senderNodeId != authorized) {
            debugLog += "unauthorized_node"
            return
        }
        if (payload.size > BridgeLimits.MAX_REPLY_BYTES + BridgeLimits.CHANNEL_METADATA_MAX_BYTES + 4) {
            debugLog += "reply_oversize:${payload.size}"
            finishSpeakWithoutAudio(pathRequestId, OracleConfig.COPY_VOICE_UNAVAILABLE)
            return
        }
        val framed = try {
            ChannelFraming.decode(payload, BridgeLimits.MAX_REPLY_BYTES)
        } catch (cap: ChannelCapExceeded) {
            debugLog += "reply_oversize:${cap.received}"
            finishSpeakWithoutAudio(pathRequestId, OracleConfig.COPY_VOICE_UNAVAILABLE)
            return
        } catch (_: Throwable) {
            finishSpeakWithoutAudio(pathRequestId, OracleConfig.COPY_VOICE_UNAVAILABLE)
            return
        }
        val meta = framed.metadata
        val check = EnvelopeValidator.validateControl(
            envelope = meta,
            actualSenderNodeId = senderNodeId,
            storedAuthorizedNodeId = authorizedNodeId,
            knownSessionHandle = sessionHandle,
            requireSession = true,
            actualPayloadLength = framed.payload.size,
            maxBytes = BridgeLimits.MAX_REPLY_BYTES + BridgeLimits.CHANNEL_METADATA_MAX_BYTES + 4,
            rawSize = payload.size
        )
        if (!check.accepted) {
            debugLog += check.logName ?: "reply_rejected"
            if (check.reason == EnvelopeRejectReason.PROTOCOL_MISMATCH) {
                surfaceProtocolMismatch()
            }
            if (check.reason == EnvelopeRejectReason.STALE_REQUEST) {
                staleDropped.incrementAndGet()
            }
            return
        }
        if (meta.requestId != pathRequestId) {
            debugLog += "request_id_mismatch"
            return
        }
        if (pathRequestId != activeRequestId || terminal.contains(pathRequestId)) {
            staleDropped.incrementAndGet()
            debugLog += "stale_response_dropped:${pathRequestId.take(8)}"
            return
        }
        speakJob?.cancel()
        when (val parsed = WavCodec.parseReply(framed.payload)) {
            is WavParseResult.Rejected -> {
                debugLog += "reply_wav_rejected:${parsed.reason}"
                finishSpeakWithoutAudio(pathRequestId, OracleConfig.COPY_VOICE_UNAVAILABLE)
            }
            is WavParseResult.Ok -> {
                val declared = meta.payloadFormat
                val expected = parsed.format.payloadFormat
                if (declared != expected) {
                    debugLog += "payload_format_mismatch"
                    finishSpeakWithoutAudio(pathRequestId, OracleConfig.COPY_VOICE_UNAVAILABLE)
                    return
                }
                displayedRequestId = pathRequestId
                terminal += pathRequestId
                activeRequestId = null
                _events.emit(
                    TransportEvent.ResponseReady(
                        requestId = pathRequestId,
                        responseText = pendingReplyText.orEmpty(),
                        audioPayload = framed.payload,
                        latencyMs = pendingLatency,
                        reused = pendingReused,
                        speechId = pendingSpeechId,
                        audioFormat = AudioFormatInfo(
                            sampleRateHz = parsed.format.sampleRateHz,
                            channels = parsed.format.channels,
                            bitsPerSample = parsed.format.bitsPerSample,
                            audioFormatTag = parsed.format.audioFormatTag,
                            dataOffset = parsed.format.dataOffset,
                            dataSize = parsed.format.dataSize
                        )
                    )
                )
            }
        }
    }

    private suspend fun finishSpeakWithoutAudio(requestId: String, cue: String) {
        if (requestId != activeRequestId && displayedRequestId != requestId) {
            if (terminal.contains(requestId) || requestId != activeRequestId) {
                staleDropped.incrementAndGet()
                debugLog += "stale_response_dropped:${requestId.take(8)}"
                return
            }
        }
        val text = pendingReplyText
        if (text.isNullOrBlank()) {
            terminal += requestId
            activeRequestId = null
            emitFailed(requestId, FailureCode.PROCESSING_FAILURE, OracleConfig.COPY_PROCESSING_FAILURE)
            return
        }
        displayedRequestId = requestId
        terminal += requestId
        activeRequestId = null
        speakJob?.cancel()
        _events.emit(
            TransportEvent.ResponseReady(
                requestId = requestId,
                responseText = text,
                audioPayload = null,
                latencyMs = pendingLatency,
                reused = pendingReused,
                speechId = pendingSpeechId,
                readyCue = cue
            )
        )
    }

    private fun armTranscribeTimeout(requestId: String) {
        transcribeJob?.cancel()
        transcribeJob = scope.launch {
            delay(timeouts.transcribeMs)
            if (activeRequestId == requestId) {
                cancel(requestId)
                emitFailed(requestId, FailureCode.TIMEOUT, OracleConfig.COPY_TRANSCRIBE_TIMEOUT)
            }
        }
    }

    private fun armChatTimeout(requestId: String) {
        chatJob?.cancel()
        chatJob = scope.launch {
            delay(timeouts.chatMs)
            if (activeRequestId == requestId) {
                cancel(requestId)
                emitFailed(requestId, FailureCode.TIMEOUT, OracleConfig.COPY_CHAT_TIMEOUT)
            }
        }
    }

    private fun armSpeakTimeout(requestId: String) {
        speakJob?.cancel()
        speakJob = scope.launch {
            delay(timeouts.speakMs)
            if (activeRequestId == requestId) {
                finishSpeakWithoutAudio(requestId, OracleConfig.COPY_VOICE_TIMEOUT)
                cancel(requestId)
            }
        }
    }

    private suspend fun surfaceProtocolMismatch() {
        lastConnectError = FailureCode.PROTOCOL_MISMATCH
        cancelTimers()
        sessionHandle = null
        val id = activeRequestId
        if (id != null) {
            terminal += id
            activeRequestId = null
            emitFailed(id, FailureCode.PROTOCOL_MISMATCH, OracleConfig.COPY_BRIDGE_VERSION)
        } else {
            _events.emit(
                TransportEvent.RequestFailed(
                    requestId = "protocol-mismatch",
                    code = FailureCode.PROTOCOL_MISMATCH,
                    userMessage = OracleConfig.COPY_BRIDGE_VERSION
                )
            )
        }
        _connectionState.value = if (_pairingInfo.value == null) {
            TransportConnectionState.UNPAIRED
        } else {
            TransportConnectionState.DISCONNECTED
        }
    }

    private fun cancelTimers() {
        transcribeJob?.cancel()
        chatJob?.cancel()
        speakJob?.cancel()
    }

    private suspend fun emitFailed(requestId: String, code: FailureCode, message: String) {
        _events.emit(TransportEvent.RequestFailed(requestId, code, message))
        debugLog += "failed:${requestId.take(8)}:$code"
    }

    private fun mapFailure(codeValue: Any?, reason: String?): Pair<FailureCode, String> {
        val numeric = when (codeValue) {
            is Int -> codeValue
            is Long -> codeValue.toInt()
            is String -> codeValue.toIntOrNull()
            else -> null
        }
        return when (numeric) {
            401 -> FailureCode.UNPAIRED_OR_REVOKED to OracleConfig.COPY_401
            409 -> if (reason == "REQUEST_ID_CONFLICT") {
                FailureCode.REQUEST_ID_CONFLICT to OracleConfig.COPY_409_CONFLICT
            } else {
                FailureCode.EPOCH_MISMATCH to OracleConfig.COPY_409_EPOCH
            }
            429 -> FailureCode.BUSY to OracleConfig.COPY_429
            400 -> FailureCode.INVALID_INPUT to OracleConfig.COPY_INVALID_INPUT
            503 -> FailureCode.PROCESSING_FAILURE to OracleConfig.COPY_PROCESSING_FAILURE
            else -> when (codeValue?.toString()) {
                "PROTOCOL_MISMATCH" -> FailureCode.PROTOCOL_MISMATCH to OracleConfig.COPY_BRIDGE_VERSION
                "UNAUTHORIZED_NODE" -> FailureCode.UNAUTHORIZED_NODE to OracleConfig.COPY_UNAUTHORIZED_PHONE
                "TIMEOUT" -> FailureCode.TIMEOUT to OracleConfig.COPY_CHAT_TIMEOUT
                "STATUS_UNPAIRED" -> FailureCode.UNPAIRED_OR_REVOKED to OracleConfig.COPY_401
                "STATUS_VERSION_MISMATCH" -> FailureCode.GATEWAY_ERROR to OracleConfig.COPY_GATEWAY_VERSION
                "STATUS_EPOCH_INVALID", "STATUS_MALFORMED" -> FailureCode.GATEWAY_ERROR to OracleConfig.COPY_SESSION_UNAVAILABLE
                "TLS_PIN_MISMATCH", "TLS_CERT_INVALID" -> FailureCode.GATEWAY_ERROR to OracleConfig.COPY_TLS_FAILED
                "GATEWAY_REDIRECT_REJECTED" -> FailureCode.GATEWAY_ERROR to OracleConfig.COPY_UNEXPECTED_ERROR
                "CONNECTION_LOST" -> FailureCode.DISCONNECTED to OracleConfig.COPY_CONNECTION_LOST
                "EMPTY_INPUT" -> FailureCode.EMPTY_INPUT to OracleConfig.COPY_EMPTY
                "TOO_LONG" -> FailureCode.INVALID_INPUT to OracleConfig.COPY_TOO_LONG
                else -> FailureCode.GATEWAY_ERROR to OracleConfig.COPY_UNEXPECTED_ERROR
            }
        }
    }

    private fun helloFailureCopy(code: String?): String = when (code) {
        "PROTOCOL_MISMATCH" -> OracleConfig.COPY_BRIDGE_VERSION
        "401", "STATUS_UNPAIRED" -> OracleConfig.COPY_401
        "STATUS_VERSION_MISMATCH" -> OracleConfig.COPY_GATEWAY_VERSION
        "STATUS_EPOCH_INVALID", "STATUS_MALFORMED" -> OracleConfig.COPY_SESSION_UNAVAILABLE
        "TLS_PIN_MISMATCH", "TLS_CERT_INVALID" -> OracleConfig.COPY_TLS_FAILED
        "UNAUTHORIZED_NODE" -> OracleConfig.COPY_UNAUTHORIZED_PHONE
        else -> OracleConfig.COPY_UNAUTHORIZED_PHONE
    }

    private fun fixturePairing(nodeId: String): PairingInfo = PairingInfo(
        pairingId = "bridge-" + UUID.randomUUID().toString(),
        bridgeDisplayName = OracleConfig.BRIDGE_FIXTURE_DISPLAY_NAME,
        isSimulated = true,
        authorizedNodeId = nodeId
    )
}
