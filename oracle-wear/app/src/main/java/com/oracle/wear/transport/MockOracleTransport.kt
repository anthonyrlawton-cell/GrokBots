package com.oracle.wear.transport

import com.oracle.wear.audio.PcmAudio
import com.oracle.wear.bridge.SyntheticAudio
import com.oracle.wear.bridge.UtteranceGuard
import com.oracle.wear.bridge.WavCodec
import com.oracle.wear.config.OracleConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Isolated in-process Mock Gateway. Zero network calls, zero production endpoints.
 * Implements MOCK-01 through MOCK-07 deterministically.
 */
class MockOracleTransport(
    private val scope: CoroutineScope,
    initialScenario: MockScenario = MockScenario.HAPPY_PATH,
    startPaired: Boolean = false,
    private val handshakeDelayMs: Long = OracleConfig.MOCK_CONNECT_HANDSHAKE_MS
) : OracleTransport, SimulationTransport {

    override val transportLabel: String = OracleConfig.MOCK_BRIDGE_DISPLAY_NAME
    override val isSimulated: Boolean = true

    private val _connectionState = MutableStateFlow(
        if (startPaired) TransportConnectionState.DISCONNECTED else TransportConnectionState.UNPAIRED
    )
    override val connectionState: StateFlow<TransportConnectionState> = _connectionState.asStateFlow()

    private val _pairingInfo = MutableStateFlow<PairingInfo?>(
        if (startPaired) simulatedPairing() else null
    )
    override val pairingInfo: StateFlow<PairingInfo?> = _pairingInfo.asStateFlow()

    private val _events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 64)
    override val events: Flow<TransportEvent> = _events.asSharedFlow()
    val eventLog: SharedFlow<TransportEvent> = _events.asSharedFlow()

    @Volatile
    override var scenario: MockScenario = initialScenario
        private set

    private val sendCount = AtomicInteger(0)
    override val sendUtteranceCount: Int
        get() = sendCount.get()
    val cancelCount = AtomicInteger(0)
    val sentRequestIds = mutableListOf<String>()
    val canceledRequestIds = mutableListOf<String>()
    val debugEvents = mutableListOf<String>()

    private val inFlight = ConcurrentHashMap<String, Job>()
    private val canceled = ConcurrentHashMap.newKeySet<String>()
    private var dropJob: Job? = null

    override fun setScenario(scenario: MockScenario) {
        this.scenario = scenario
        debugEvents += "scenario=${scenario.id}"
    }

    override fun restorePairing(info: PairingInfo) {
        _pairingInfo.value = info
        if (_connectionState.value == TransportConnectionState.UNPAIRED) {
            _connectionState.value = TransportConnectionState.DISCONNECTED
        }
        debugEvents += "restore_pairing"
    }

    override suspend fun pair(): Result<PairingInfo> {
        val info = simulatedPairing()
        _pairingInfo.value = info
        _connectionState.value = TransportConnectionState.DISCONNECTED
        debugEvents += "paired"
        return Result.success(info)
    }

    override suspend fun unpair(): Result<Unit> {
        dropJob?.cancel()
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
        canceled.clear()
        _pairingInfo.value = null
        _connectionState.value = TransportConnectionState.UNPAIRED
        debugEvents += "unpaired"
        return Result.success(Unit)
    }

    override suspend fun connect(): Result<Unit> {
        if (_pairingInfo.value == null) {
            _connectionState.value = TransportConnectionState.UNPAIRED
            return Result.failure(IllegalStateException("unpaired"))
        }
        _connectionState.value = TransportConnectionState.CONNECTING
        delay(handshakeDelayMs)
        if (_pairingInfo.value == null) {
            _connectionState.value = TransportConnectionState.UNPAIRED
            return Result.failure(IllegalStateException("unpaired"))
        }
        _connectionState.value = TransportConnectionState.CONNECTED
        debugEvents += "connected"
        return Result.success(Unit)
    }

    override suspend fun disconnect() {
        if (_pairingInfo.value == null) {
            _connectionState.value = TransportConnectionState.UNPAIRED
        } else if (_connectionState.value != TransportConnectionState.UNPAIRED) {
            _connectionState.value = TransportConnectionState.DISCONNECTED
        }
        debugEvents += "disconnected"
    }

    override suspend fun sendUtterance(requestId: String, audioPcm16k: ByteArray): Result<Unit> {
        sendCount.incrementAndGet()
        sentRequestIds += requestId
        debugEvents += "sendUtterance:$requestId"

        if (_connectionState.value != TransportConnectionState.CONNECTED) {
            emitFailed(requestId, FailureCode.DISCONNECTED, OracleConfig.COPY_CONNECTION_LOST)
            return Result.failure(IllegalStateException("not connected"))
        }

        canceled.remove(requestId)
        val job = scope.launch {
            runScenario(requestId, audioPcm16k)
        }
        inFlight[requestId] = job
        job.invokeOnCompletion { inFlight.remove(requestId, job) }
        return Result.success(Unit)
    }

    override suspend fun cancel(requestId: String) {
        cancelCount.incrementAndGet()
        canceledRequestIds += requestId
        canceled += requestId
        inFlight.remove(requestId)?.cancel()
        debugEvents += "cancel:$requestId"
        _events.emit(TransportEvent.RequestFailed(requestId, FailureCode.CANCELED, "Canceled"))
    }

    /** Test helper: emit a late packet after cancel to prove stale discard. */
    suspend fun emitLateResponse(requestId: String) {
        _events.emit(
            TransportEvent.ResponseReady(
                requestId = requestId,
                responseText = OracleConfig.MOCK_RESPONSE,
                audioPayload = WavCodec.encodeUtteranceWav(PcmAudio.sineTone()),
                latencyMs = OracleConfig.MOCK_03_THINKING_HOLD_MS
            )
        )
        debugEvents += "late_response:$requestId"
    }

    private suspend fun runScenario(requestId: String, audioPcm16k: ByteArray) {
        when (scenario) {
            MockScenario.HAPPY_PATH -> respondAfter(requestId, OracleConfig.MOCK_01_LATENCY_MS)
            MockScenario.HIGH_LATENCY -> respondAfter(requestId, OracleConfig.MOCK_02_LATENCY_MS)
            MockScenario.CANCEL_HOLD -> respondAfter(requestId, OracleConfig.MOCK_03_THINKING_HOLD_MS)
            MockScenario.DROP_MID_REQUEST -> dropMidRequest(requestId)
            MockScenario.FORCE_TIMEOUT -> {
                emitPartialAndThinking(requestId)
                // Never respond. Client timeout must fail the request.
            }
            MockScenario.PAIRING -> respondAfter(requestId, OracleConfig.MOCK_01_LATENCY_MS)
            MockScenario.GATEWAY_ERROR -> {
                emitPartialAndThinking(requestId)
                delay(OracleConfig.MOCK_01_LATENCY_MS)
                if (canceled.contains(requestId)) return
                emitFailed(requestId, FailureCode.GATEWAY_ERROR, OracleConfig.MOCK_GATEWAY_ERROR)
            }
            MockScenario.EMPTY_SPEECH -> {
                // Empty speech is rejected locally by the client before sendUtterance.
                // If a silent payload still arrives, fail closed without inventing a reply.
                if (UtteranceGuard.isRejected(audioPcm16k) || PcmAudio.isEmptyOrSilent(audioPcm16k)) {
                    emitFailed(requestId, FailureCode.EMPTY_INPUT, OracleConfig.COPY_EMPTY)
                } else {
                    respondAfter(requestId, OracleConfig.MOCK_01_LATENCY_MS)
                }
            }
        }
    }

    private suspend fun respondAfter(requestId: String, latencyMs: Long) {
        emitPartialAndThinking(requestId)
        delay(latencyMs)
        if (canceled.contains(requestId)) {
            debugEvents += "suppressed_after_cancel:$requestId"
            return
        }
        if (_connectionState.value != TransportConnectionState.CONNECTED) {
            emitFailed(requestId, FailureCode.DISCONNECTED, OracleConfig.COPY_CONNECTION_LOST)
            return
        }
        _events.emit(TransportEvent.FinalTranscript(requestId, OracleConfig.MOCK_TRANSCRIPT))
        _events.emit(
            TransportEvent.ResponseReady(
                requestId = requestId,
                responseText = OracleConfig.MOCK_RESPONSE,
                audioPayload = WavCodec.encodeUtteranceWav(
                    SyntheticAudio.sinePcm(
                        durationMs = OracleConfig.MOCK_SPEECH_DURATION_MS,
                        sampleRateHz = OracleConfig.MIC_SAMPLE_RATE_HZ
                    )
                ),
                latencyMs = latencyMs,
                speechId = "mock-speech"
            )
        )
        debugEvents += "response:$requestId latencyMs=$latencyMs"
    }

    private suspend fun dropMidRequest(requestId: String) {
        emitPartialAndThinking(requestId)
        delay(OracleConfig.MOCK_04_DROP_AFTER_MS)
        if (canceled.contains(requestId)) return
        _connectionState.value = TransportConnectionState.DISCONNECTED
        emitFailed(requestId, FailureCode.DISCONNECTED, OracleConfig.COPY_CONNECTION_LOST)
        debugEvents += "drop:$requestId"
        dropJob = scope.launch {
            delay(OracleConfig.MOCK_04_RECONNECT_AFTER_MS)
            if (_pairingInfo.value != null) {
                _connectionState.value = TransportConnectionState.CONNECTING
                delay(handshakeDelayMs)
                if (_pairingInfo.value != null) {
                    _connectionState.value = TransportConnectionState.CONNECTED
                    debugEvents += "mock_reconnected"
                }
            }
        }
    }

    private suspend fun emitPartialAndThinking(requestId: String) {
        // Milestone 2A: no fake partial transcripts. Thinking is informational only.
        _events.emit(TransportEvent.Thinking(requestId))
    }

    private suspend fun emitFailed(requestId: String, code: FailureCode, message: String) {
        _events.emit(TransportEvent.RequestFailed(requestId, code, message))
        debugEvents += "failed:$requestId:$code"
    }

    private fun simulatedPairing(): PairingInfo = PairingInfo(
        pairingId = "mock-" + UUID.randomUUID().toString(),
        bridgeDisplayName = OracleConfig.MOCK_BRIDGE_DISPLAY_NAME,
        isSimulated = true
    )
}
