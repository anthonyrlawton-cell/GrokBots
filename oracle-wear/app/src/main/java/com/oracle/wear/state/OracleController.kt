package com.oracle.wear.state

import com.oracle.wear.audio.ClockPort
import com.oracle.wear.audio.MicCapture
import com.oracle.wear.audio.PcmAudio
import com.oracle.wear.audio.SpeechPlayer
import com.oracle.wear.audio.SystemClockPort
import com.oracle.wear.audio.VolumePort
import com.oracle.wear.bridge.BridgeLimits
import com.oracle.wear.bridge.UtteranceGuard
import com.oracle.wear.bridge.WavCodec
import com.oracle.wear.bridge.WavParseResult
import com.oracle.wear.config.OracleConfig
import com.oracle.wear.haptic.HapticCue
import com.oracle.wear.haptic.HapticPlayer
import com.oracle.wear.pairing.PairingStore
import com.oracle.wear.transport.FailureCode
import com.oracle.wear.transport.MockScenario
import com.oracle.wear.transport.OracleTransport
import com.oracle.wear.transport.PairingInfo
import com.oracle.wear.transport.SimulationTransport
import com.oracle.wear.transport.TransportConnectionState
import com.oracle.wear.transport.TransportEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class OracleController(
    private val scope: CoroutineScope,
    private val transport: OracleTransport,
    private val pairingStore: PairingStore,
    private val mic: MicCapture,
    private val speech: SpeechPlayer,
    private val haptics: HapticPlayer,
    private val volume: VolumePort,
    private val clock: ClockPort = SystemClockPort,
    private val requestTimeoutMs: Long = OracleConfig.REQUEST_TIMEOUT_MS,
    private val connectTimeoutMs: Long = OracleConfig.CONNECT_TIMEOUT_MS
) {
    private val workJob = SupervisorJob()
    private val workScope = CoroutineScope(scope.coroutineContext + workJob)
    private val mutex = Mutex()
    private val tracker = RequestTracker()
    private val _ui = MutableStateFlow(OracleUiModel(volumePercent = volume.mediaPercent()))
    val ui: StateFlow<OracleUiModel> = _ui.asStateFlow()

    private var lastUtterance: ByteArray? = null
    private var lastFailedRetryable = false
    private var micPermissionGranted = false
    private var connectJob: Job? = null
    private var requestTimeoutJob: Job? = null
    private var reconnectJob: Job? = null
    private var utteranceCapJob: Job? = null
    private var volumeDismissJob: Job? = null
    private var playbackJob: Job? = null
    private var started = false
    private val displayedReplyIds = HashSet<String>()
    val debugLog = mutableListOf<String>()

    val sendUtteranceCount: Int
        get() = (transport as? SimulationTransport)?.sendUtteranceCount
            ?: _ui.value.sendUtteranceCount

    fun start() {
        if (started) return
        started = true
        val stored = pairingStore.load()
        workScope.launch {
            transport.events.collect { event -> handleEvent(event) }
        }
        workScope.launch {
            transport.connectionState.collect { state -> handleConnection(state) }
        }
        workScope.launch {
            mic.rms.collect { rms ->
                if (_ui.value.phase == OraclePhase.LISTENING) {
                    _ui.update { it.copy(micRms = rms) }
                }
            }
        }
        workScope.launch {
            mic.capturedFrames.collect { frames ->
                if (_ui.value.phase == OraclePhase.LISTENING) {
                    val capped = frames.coerceAtMost(OracleConfig.MAX_UTTERANCE_FRAMES)
                    val remainingMs = ((OracleConfig.MAX_UTTERANCE_FRAMES - capped) * 1000L) /
                        OracleConfig.MIC_SAMPLE_RATE_HZ
                    val warn = remainingMs <= OracleConfig.LISTEN_WARN_REMAINING_MS && capped > 0
                    val countdown = if (warn) {
                        ((remainingMs + 999L) / 1000L).toInt().coerceIn(1, 3)
                    } else {
                        null
                    }
                    _ui.update {
                        it.copy(
                            listenFrames = capped,
                            listenProgress = capped / OracleConfig.MAX_UTTERANCE_FRAMES.toFloat(),
                            listenWarn = warn,
                            listenCountdownSec = countdown
                        )
                    }
                    if (capped >= OracleConfig.MAX_UTTERANCE_FRAMES) {
                        mutex.withLock {
                            if (_ui.value.phase == OraclePhase.LISTENING) finishListeningAndSendLocked()
                        }
                    }
                }
            }
        }
        workScope.launch {
            speech.envelope.collect { env ->
                if (_ui.value.phase == OraclePhase.SPEAKING) {
                    _ui.update { it.copy(playbackEnvelope = env) }
                }
            }
        }
        if (stored != null) {
            transport.restorePairing(stored)
            (transport as? SimulationTransport)?.restorePairing(stored)
            _ui.update {
                it.copy(
                    paired = true,
                    pairingInfo = stored,
                    transportLabel = stored.bridgeDisplayName,
                    isSimulatedTransport = stored.isSimulated
                )
            }
            beginConnect(userInitiated = false)
        } else {
            enterDisconnected(announce = true)
        }
    }

    fun setMicPermissionGranted(granted: Boolean) {
        micPermissionGranted = granted
    }

    fun setReducedMotion(enabled: Boolean) {
        _ui.update { it.copy(reducedMotion = enabled) }
    }

    fun setAmbient(ambient: Boolean) {
        _ui.update { it.copy(ambient = ambient) }
        if (ambient && _ui.value.phase == OraclePhase.LISTENING) {
            workScope.launch { mutex.withLock { cancelListeningLocked() } }
        }
    }

    fun onForeground() {
        _ui.update { it.copy(foreground = true) }
        val state = _ui.value
        if (state.paired &&
            (state.phase == OraclePhase.DISCONNECTED ||
                (state.phase == OraclePhase.ERROR && transport.connectionState.value != TransportConnectionState.CONNECTED))
        ) {
            _ui.update { it.copy(autoReconnectPaused = false, reconnectAttempt = 0) }
            scheduleReconnect(reset = true)
        }
    }

    fun onBackground() {
        _ui.update { it.copy(foreground = false) }
        reconnectJob?.cancel()
        workScope.launch {
            mutex.withLock {
                when (_ui.value.phase) {
                    OraclePhase.LISTENING -> cancelListeningLocked()
                    OraclePhase.THINKING -> cancelThinkingLocked()
                    OraclePhase.SPEAKING -> stopSpeechLocked()
                    else -> Unit
                }
            }
        }
    }

    fun onPrimaryCta() {
        workScope.launch {
            mutex.withLock {
                when (_ui.value.phase) {
                    OraclePhase.DISCONNECTED -> {
                        if (_ui.value.paired) connectLocked(userInitiated = true)
                        else openPairConfirmLocked()
                    }
                    OraclePhase.CONNECTING -> cancelConnectingLocked()
                    OraclePhase.READY -> startListeningLocked()
                    OraclePhase.LISTENING -> finishListeningAndSendLocked()
                    OraclePhase.THINKING -> cancelThinkingLocked()
                    OraclePhase.SPEAKING -> stopSpeechLocked()
                    OraclePhase.ERROR -> retryOrTalkLocked()
                }
            }
        }
    }

    fun onLeftFlank() {
        workScope.launch {
            mutex.withLock {
                when {
                    _ui.value.leftFlankIsCancel -> cancelListeningLocked()
                    _ui.value.leftFlankIsBridge -> openBridgeLocked()
                    else -> toggleMuteLocked()
                }
            }
        }
    }

    fun onVolumeOpen() {
        _ui.update { it.copy(volumeOverlayVisible = true, volumePercent = volume.mediaPercent()) }
        bumpVolumeDismiss()
    }

    fun onVolumeDismiss() {
        volumeDismissJob?.cancel()
        _ui.update { it.copy(volumeOverlayVisible = false) }
    }

    fun onVolumeStep(delta: Int) {
        val next = (_ui.value.volumePercent + delta).coerceIn(0, 100)
        volume.setMediaPercent(next)
        _ui.update { it.copy(volumePercent = volume.mediaPercent(), volumeOverlayVisible = true) }
        bumpVolumeDismiss()
    }

    fun onMuteToggle() {
        workScope.launch { mutex.withLock { toggleMuteLocked() } }
    }

    fun openBridge() {
        workScope.launch { mutex.withLock { openBridgeLocked() } }
    }

    fun openReader() {
        val text = _ui.value.transcript.isNotBlank() || _ui.value.responseText.isNotBlank()
        if (text) _ui.update { it.copy(screen = OracleScreen.READER) }
    }

    fun closeOverlayScreen() {
        _ui.update { it.copy(screen = OracleScreen.PRIMARY, volumeOverlayVisible = false) }
    }

    fun confirmPair() {
        workScope.launch {
            mutex.withLock {
                haptics.play(HapticCue.PAIR_CONFIRM)
                val result = transport.pair()
                val info = result.getOrNull()
                if (info == null) {
                    enterErrorLocked("Pairing failed", OracleConfig.COPY_NOT_RESENT, retryListening = true)
                    return@withLock
                }
                pairingStore.save(info)
                _ui.update {
                    it.copy(
                        paired = true,
                        pairingInfo = info,
                        transportLabel = info.bridgeDisplayName,
                        screen = OracleScreen.PRIMARY,
                        isSimulatedTransport = info.isSimulated
                    )
                }
                connectLocked(userInitiated = true)
            }
        }
    }

    fun confirmUnpair() {
        workScope.launch {
            mutex.withLock {
                haptics.play(HapticCue.PAIR_CONFIRM)
                abortActiveWorkLocked()
                transport.unpair()
                pairingStore.clear()
                lastUtterance = null
                reconnectJob?.cancel()
                _ui.update {
                    OracleUiModel(
                        phase = OraclePhase.DISCONNECTED,
                        volumePercent = volume.mediaPercent(),
                        reducedMotion = it.reducedMotion,
                        liveAnnouncement = "ORACLE unpaired",
                        liveAssertive = true,
                        isSimulatedTransport = transport.isSimulated,
                        transportLabel = transport.transportLabel
                    )
                }
            }
        }
    }

    fun requestUnpairConfirm() {
        _ui.update { it.copy(screen = OracleScreen.UNPAIR_CONFIRM) }
    }

    fun setMockScenario(scenario: MockScenario) {
        (transport as? SimulationTransport)?.setScenario(scenario)
        _ui.update { it.copy(mockScenario = scenario) }
    }

    var onSelectTransport: ((String) -> Unit)? = null

    fun selectTransport(kind: String) {
        onSelectTransport?.invoke(kind)
    }

    fun onMicPermissionResult(granted: Boolean) {
        micPermissionGranted = granted
        if (!granted) {
            workScope.launch {
                mutex.withLock {
                    enterErrorLocked(
                        OracleConfig.COPY_MIC_DENIED,
                        "Enable microphone in Settings",
                        retryListening = true
                    )
                }
            }
        } else {
            onPrimaryCta()
        }
    }

    fun needsMicPermission(): Boolean =
        !micPermissionGranted &&
            (_ui.value.phase == OraclePhase.READY ||
                (_ui.value.phase == OraclePhase.ERROR && _ui.value.retryGoesToListening) ||
                _ui.value.phase == OraclePhase.ERROR)

    private fun beginConnect(userInitiated: Boolean) {
        workScope.launch { mutex.withLock { connectLocked(userInitiated) } }
    }

    private suspend fun connectLocked(userInitiated: Boolean) {
        if (!_ui.value.paired && pairingStore.load() == null && transport.pairingInfo.value == null) {
            enterDisconnected(announce = true)
            return
        }
        reconnectJob?.cancel()
        _ui.update {
            it.copy(
                phase = OraclePhase.CONNECTING,
                screen = OracleScreen.PRIMARY,
                autoReconnectPaused = false,
                liveAnnouncement = "ORACLE connecting",
                liveAssertive = false,
                errorTitle = null,
                connectionLabel = "Reconnecting..."
            )
        }
        if (userInitiated) haptics.play(HapticCue.LIGHT_TAP)
        connectJob?.cancel()
        connectJob = workScope.launch {
            val timeout = launch {
                delay(connectTimeoutMs)
                mutex.withLock {
                    if (_ui.value.phase == OraclePhase.CONNECTING) {
                        transport.disconnect()
                        onConnectFailedLocked(userInitiated)
                    }
                }
            }
            val result = transport.connect()
            timeout.cancel()
            mutex.withLock {
                if (_ui.value.phase != OraclePhase.CONNECTING) return@withLock
                if (result.isSuccess && transport.connectionState.value == TransportConnectionState.CONNECTED) {
                    enterReadyLocked()
                } else {
                    onConnectFailedLocked(userInitiated)
                }
            }
        }
    }

    private suspend fun onConnectFailedLocked(userInitiated: Boolean) {
        val mapped = connectFailureCopy()
        if (mapped != null) {
            reconnectJob?.cancel()
            haptics.play(HapticCue.ERROR)
            _ui.update { it.copy(autoReconnectPaused = true) }
            enterErrorLocked(mapped, "Tap Connect to try again", retryListening = false)
            _ui.update {
                it.copy(
                    retryGoesToListening = false,
                    lastUtteranceAvailable = false,
                    inlineText = mapped,
                    liveAnnouncement = mapped
                )
            }
            return
        }
        if (userInitiated) {
            haptics.play(HapticCue.ERROR)
            enterErrorLocked("Connection failed", "Tap Connect to try again", retryListening = false)
            _ui.update { it.copy(retryGoesToListening = false, lastUtteranceAvailable = false) }
        } else {
            enterDisconnected(announce = true)
            scheduleReconnect(reset = false)
        }
    }

    private fun connectFailureCopy(): String? = transport.lastConnectUserMessage ?: when (transport.lastConnectFailure) {
        FailureCode.PROTOCOL_MISMATCH -> OracleConfig.COPY_BRIDGE_VERSION
        FailureCode.UNAUTHORIZED_NODE -> OracleConfig.COPY_UNAUTHORIZED_PHONE
        FailureCode.UNPAIRED_OR_REVOKED -> OracleConfig.COPY_401
        else -> null
    }

    private suspend fun cancelConnectingLocked() {
        connectJob?.cancel()
        transport.disconnect()
        haptics.play(HapticCue.CANCEL)
        _ui.update { it.copy(autoReconnectPaused = true) }
        enterDisconnected(announce = true)
    }

    private suspend fun startListeningLocked() {
        if (transport.connectionState.value != TransportConnectionState.CONNECTED) {
            enterDisconnected(announce = true)
            return
        }
        if (!micPermissionGranted) {
            enterErrorLocked(OracleConfig.COPY_MIC_DENIED, "Enable microphone in Settings", retryListening = true)
            return
        }
        val requestId = tracker.mint()
        try {
            mic.start()
        } catch (t: Throwable) {
            tracker.markTerminal(requestId)
            val copy = if (t.message == OracleConfig.COPY_MIC_FORMAT) {
                OracleConfig.COPY_MIC_FORMAT
            } else {
                OracleConfig.COPY_MIC_DENIED
            }
            enterErrorLocked(copy, t.message ?: "Microphone unavailable", retryListening = true)
            return
        }
        haptics.play(HapticCue.LISTEN_START)
        _ui.update {
            it.copy(
                phase = OraclePhase.LISTENING,
                activeRequestId = requestId,
                transcript = "",
                inlineText = OracleConfig.COPY_LISTENING,
                errorTitle = null,
                errorSubLabel = null,
                reconnectedWhileError = false,
                liveAnnouncement = "Listening",
                liveAssertive = false,
                micRms = 0f,
                listenFrames = 0,
                listenProgress = 0f,
                listenWarn = false,
                listenCountdownSec = null
            )
        }
        utteranceCapJob?.cancel()
        utteranceCapJob = workScope.launch {
            delay(OracleConfig.MAX_UTTERANCE_MS)
            mutex.withLock {
                if (_ui.value.phase == OraclePhase.LISTENING) finishListeningAndSendLocked()
            }
        }
    }

    private suspend fun finishListeningAndSendLocked() {
        utteranceCapJob?.cancel()
        val requestId = tracker.activeRequestId ?: return
        val pcmRaw = try {
            mic.stop()
        } catch (_: Throwable) {
            mic.abort()
            ByteArray(0)
        }
        val pcm = UtteranceGuard.capPcm(pcmRaw)
        haptics.play(HapticCue.LISTEN_SEND)
        if (PcmAudio.isEmptyOrSilent(pcm)) {
            tracker.markTerminal(requestId)
            lastUtterance = null
            enterErrorLocked(OracleConfig.COPY_EMPTY, "Tap to Talk", retryListening = true)
            return
        }
        lastUtterance = pcm
        lastFailedRetryable = true
        _ui.update {
            it.copy(
                phase = OraclePhase.THINKING,
                inlineText = it.transcript.ifBlank { OracleConfig.COPY_SENDING },
                liveAnnouncement = "Thinking",
                liveAssertive = false,
                lastUtteranceAvailable = true,
                sendUtteranceCount = it.sendUtteranceCount + 1
            )
        }
        val sendResult = transport.sendUtterance(requestId, pcm)
        if (sendResult.isFailure) {
            failSendLocked(requestId, sendResult)
            return
        }
        if (!transport.handlesOwnTimeouts) {
            armRequestTimeout(requestId)
        }
    }

    private suspend fun cancelListeningLocked() {
        utteranceCapJob?.cancel()
        val requestId = tracker.activeRequestId
        mic.abort()
        tracker.markTerminal(requestId)
        haptics.play(HapticCue.CANCEL)
        enterReadyLocked(keepResponse = true)
    }

    private suspend fun cancelThinkingLocked() {
        val requestId = tracker.activeRequestId
        requestTimeoutJob?.cancel()
        if (requestId != null) {
            tracker.markTerminal(requestId)
            transport.cancel(requestId)
        }
        haptics.play(HapticCue.CANCEL)
        enterReadyLocked(keepResponse = true)
    }

    private suspend fun stopSpeechLocked() {
        val started = clock.nowMs()
        speech.stop()
        playbackJob?.cancel()
        val haltMs = clock.nowMs() - started
        debugLog += "stop_speech_halt_ms=$haltMs"
        val requestId = tracker.activeRequestId
        if (requestId != null) {
            tracker.markTerminal(requestId)
            transport.cancel(requestId)
        }
        haptics.play(HapticCue.CANCEL)
        enterReadyLocked(keepResponse = true)
    }

    private suspend fun retryOrTalkLocked() {
        val ui = _ui.value
        if (!ui.paired) {
            openPairConfirmLocked()
            return
        }
        if (ui.requiresBridgeCta) {
            openBridgeLocked()
            return
        }
        if (transport.connectionState.value != TransportConnectionState.CONNECTED) {
            connectLocked(userInitiated = true)
            return
        }
        if (ui.retryGoesToListening || !ui.lastUtteranceAvailable || lastUtterance == null) {
            startListeningLocked()
            return
        }
        val pcm = lastUtterance ?: run {
            startListeningLocked()
            return
        }
        val requestId = tracker.mint()
        haptics.play(HapticCue.LISTEN_START)
        _ui.update {
            it.copy(
                phase = OraclePhase.THINKING,
                activeRequestId = requestId,
                errorTitle = null,
                errorSubLabel = null,
                reconnectedWhileError = false,
                liveAnnouncement = "Thinking",
                liveAssertive = false,
                sendUtteranceCount = it.sendUtteranceCount + 1
            )
        }
        val sendResult = transport.sendUtterance(requestId, pcm)
        if (sendResult.isFailure) {
            failSendLocked(requestId, sendResult)
            return
        }
        if (!transport.handlesOwnTimeouts) {
            armRequestTimeout(requestId)
        }
    }

    private suspend fun failSendLocked(requestId: String, sendResult: Result<Unit>) {
        val message = sendResult.exceptionOrNull()?.message.orEmpty()
        val invalid = message.isNotBlank() &&
            message != "not connected" &&
            !message.contains("unpaired", ignoreCase = true)
        if (invalid) {
            failActiveLocked(requestId, OracleConfig.COPY_INVALID_INPUT, OracleConfig.COPY_NOT_RESENT)
        } else {
            failActiveLocked(requestId, OracleConfig.COPY_CONNECTION_LOST, OracleConfig.COPY_NOT_RESENT)
        }
    }

    private fun armRequestTimeout(requestId: String) {
        requestTimeoutJob?.cancel()
        requestTimeoutJob = workScope.launch {
            delay(requestTimeoutMs)
            mutex.withLock {
                if (tracker.isActive(requestId) && _ui.value.phase == OraclePhase.THINKING) {
                    transport.cancel(requestId)
                    failActiveLocked(
                        requestId,
                        OracleConfig.COPY_TIMEOUT,
                        OracleConfig.COPY_NOT_RESENT
                    )
                }
            }
        }
    }

    private suspend fun handleEvent(event: TransportEvent) {
        mutex.withLock {
            val id = when (event) {
                is TransportEvent.PartialTranscript -> event.requestId
                is TransportEvent.FinalTranscript -> event.requestId
                is TransportEvent.Thinking -> event.requestId
                is TransportEvent.ResponseReady -> event.requestId
                is TransportEvent.RequestFailed -> event.requestId
            }
            if (event is TransportEvent.RequestFailed &&
                (event.code == FailureCode.PROTOCOL_MISMATCH || event.code == FailureCode.UNAUTHORIZED_NODE)
            ) {
                applyBridgeAuthFailureLocked(event)
                return
            }
            if (tracker.shouldDiscard(id)) {
                if (event is TransportEvent.ResponseReady || event is TransportEvent.RequestFailed) {
                    debugLog += "stale_response_dropped:$id"
                    _ui.update { it.copy(staleResponsesDropped = it.staleResponsesDropped + 1) }
                }
                return
            }
            when (event) {
                is TransportEvent.PartialTranscript -> {
                    // Milestone 2A: never display partial transcripts as recognized speech.
                    debugLog += "partial_ignored:$id"
                }
                is TransportEvent.FinalTranscript -> {
                    val trimmed = event.text.trim()
                    if (trimmed.isEmpty()) {
                        failActiveLocked(event.requestId, OracleConfig.COPY_EMPTY, "Tap to Talk")
                        return
                    }
                    if (trimmed.length > BridgeLimits.CHAT_TEXT_MAX) {
                        failActiveLocked(event.requestId, OracleConfig.COPY_TOO_LONG, OracleConfig.COPY_NOT_RESENT)
                        return
                    }
                    _ui.update {
                        it.copy(
                            transcript = trimmed,
                            inlineText = if (it.phase == OraclePhase.THINKING) trimmed else it.inlineText
                        )
                    }
                }
                is TransportEvent.Thinking -> {
                    if (_ui.value.phase == OraclePhase.LISTENING || _ui.value.phase == OraclePhase.THINKING) {
                        _ui.update { it.copy(phase = OraclePhase.THINKING, liveAnnouncement = "Thinking") }
                    }
                }
                is TransportEvent.ResponseReady -> onResponseLocked(event)
                is TransportEvent.RequestFailed -> {
                    if (event.code == FailureCode.CANCELED) return
                    if (event.code == FailureCode.UNPAIRED_OR_REVOKED) {
                        _ui.update { it.copy(requiresBridgeCta = true) }
                    }
                    failActiveLocked(
                        event.requestId,
                        event.userMessage.ifBlank { OracleConfig.COPY_CONNECTION_LOST },
                        if (event.code == FailureCode.EMPTY_INPUT) "Tap to Talk" else OracleConfig.COPY_NOT_RESENT
                    )
                }
            }
        }
    }

    private suspend fun onResponseLocked(event: TransportEvent.ResponseReady) {
        requestTimeoutJob?.cancel()
        if (event.reused && displayedReplyIds.contains(event.requestId)) {
            debugLog += "reused_duplicate_ignored:${event.requestId}"
            return
        }
        displayedReplyIds += event.requestId
        _ui.update {
            it.copy(
                responseText = event.responseText,
                lastLatencyMs = event.latencyMs,
                inlineText = event.responseText,
                readyCue = event.readyCue
            )
        }
        val wav = event.audioPayload
        val parsed = if (wav != null && WavCodec.looksLikeWav(wav)) WavCodec.parseReply(wav) else null
        val playable = when {
            wav == null -> null
            parsed is WavParseResult.Ok -> wav
            parsed is WavParseResult.Rejected -> null
            else -> wav
        }
        if (wav != null && playable == null) {
            tracker.markTerminal(event.requestId)
            enterReadyLocked(keepResponse = true, cue = OracleConfig.COPY_VOICE_UNAVAILABLE)
            return
        }
        if (_ui.value.muted || playable == null) {
            tracker.markTerminal(event.requestId)
            val cue = when {
                _ui.value.muted -> OracleConfig.COPY_MUTED_TEXT
                event.readyCue != null -> event.readyCue
                else -> null
            }
            enterReadyLocked(keepResponse = true, mutedCue = _ui.value.muted, cue = cue)
            return
        }
        haptics.play(HapticCue.SPEAK_START)
        _ui.update {
            it.copy(
                phase = OraclePhase.SPEAKING,
                liveAnnouncement = "Speaking",
                liveAssertive = false
            )
        }
        playbackJob?.cancel()
        playbackJob = workScope.launch {
            try {
                speech.play(playable)
            } finally {
                mutex.withLock {
                    if (_ui.value.phase == OraclePhase.SPEAKING && tracker.isActive(event.requestId)) {
                        tracker.markTerminal(event.requestId)
                        enterReadyLocked(keepResponse = true)
                    }
                }
            }
        }
    }

    private suspend fun handleConnection(state: TransportConnectionState) {
        mutex.withLock {
            val label = when (state) {
                TransportConnectionState.UNPAIRED -> "Unpaired"
                TransportConnectionState.DISCONNECTED -> "Offline"
                TransportConnectionState.CONNECTING -> "Reconnecting..."
                TransportConnectionState.CONNECTED -> "Connected"
            }
            _ui.update { it.copy(connectionLabel = label, paired = state != TransportConnectionState.UNPAIRED && (it.paired || pairingStore.load() != null || transport.pairingInfo.value != null)) }

            when (state) {
                TransportConnectionState.CONNECTED -> {
                    reconnectJob?.cancel()
                    _ui.update { it.copy(reconnectAttempt = 0) }
                    when (_ui.value.phase) {
                        OraclePhase.CONNECTING -> enterReadyLocked()
                        OraclePhase.ERROR -> {
                            _ui.update {
                                it.copy(
                                    reconnectedWhileError = true,
                                    errorSubLabel = OracleConfig.COPY_RECONNECTED_RETRY,
                                    liveAnnouncement = "Connection lost. Request not resent automatically."
                                )
                            }
                        }
                        OraclePhase.DISCONNECTED -> enterReadyLocked()
                        else -> Unit
                    }
                }
                TransportConnectionState.DISCONNECTED, TransportConnectionState.UNPAIRED -> {
                    onLinkDropLocked(unpaired = state == TransportConnectionState.UNPAIRED)
                }
                TransportConnectionState.CONNECTING -> Unit
            }
        }
    }

    private suspend fun onLinkDropLocked(unpaired: Boolean) {
        when (_ui.value.phase) {
            OraclePhase.LISTENING -> {
                mic.abort()
                val id = tracker.activeRequestId
                tracker.markTerminal(id)
                failActiveLocked(id, OracleConfig.COPY_CONNECTION_LOST, OracleConfig.COPY_NOT_RESENT)
                if (!unpaired) scheduleReconnect(reset = true)
            }
            OraclePhase.THINKING -> {
                val id = tracker.activeRequestId
                if (id != null) transport.cancel(id)
                failActiveLocked(id, OracleConfig.COPY_CONNECTION_LOST, OracleConfig.COPY_NOT_RESENT)
                if (!unpaired) scheduleReconnect(reset = true)
            }
            OraclePhase.SPEAKING -> {
                speech.stop()
                playbackJob?.cancel()
                tracker.markTerminal(tracker.activeRequestId)
                haptics.play(HapticCue.ERROR)
                if (unpaired) enterDisconnected(announce = true) else {
                    enterDisconnected(announce = true)
                    scheduleReconnect(reset = true)
                }
            }
            OraclePhase.READY -> {
                haptics.play(HapticCue.DISCONNECT)
                enterDisconnected(announce = true)
                if (!unpaired) scheduleReconnect(reset = true)
            }
            OraclePhase.CONNECTING -> {
                // connectLocked / timeout handles this
            }
            OraclePhase.ERROR -> {
                _ui.update {
                    it.copy(
                        reconnectedWhileError = false,
                        errorSubLabel = OracleConfig.COPY_NOT_RESENT,
                        connectionLabel = if (unpaired) "Unpaired" else "Offline"
                    )
                }
                if (!unpaired) scheduleReconnect(reset = false)
            }
            OraclePhase.DISCONNECTED -> {
                if (!unpaired) scheduleReconnect(reset = false)
            }
        }
        if (unpaired) {
            pairingStore.clear()
            _ui.update { it.copy(paired = false, pairingInfo = null) }
        }
    }

    private suspend fun applyBridgeAuthFailureLocked(event: TransportEvent.RequestFailed) {
        reconnectJob?.cancel()
        requestTimeoutJob?.cancel()
        if (tracker.isActive(event.requestId)) {
            tracker.markTerminal(event.requestId)
        }
        _ui.update { it.copy(autoReconnectPaused = true) }
        haptics.play(HapticCue.ERROR)
        enterErrorLocked(event.userMessage, "Tap Connect to try again", retryListening = false)
        _ui.update {
            it.copy(
                retryGoesToListening = false,
                lastUtteranceAvailable = false,
                inlineText = event.userMessage,
                liveAnnouncement = event.userMessage
            )
        }
    }

    private suspend fun failActiveLocked(requestId: String?, title: String, sub: String) {
        requestTimeoutJob?.cancel()
        if (requestId != null) {
            tracker.markTerminal(requestId)
            transport.cancel(requestId)
        }
        lastFailedRetryable = lastUtterance != null
        haptics.play(HapticCue.ERROR)
        enterErrorLocked(title, sub, retryListening = lastUtterance == null)
    }

    private fun enterErrorLocked(title: String, sub: String, retryListening: Boolean) {
        _ui.update {
            it.copy(
                phase = OraclePhase.ERROR,
                errorTitle = title,
                errorSubLabel = sub,
                inlineText = title,
                retryGoesToListening = retryListening,
                lastUtteranceAvailable = lastUtterance != null,
                requiresBridgeCta = it.requiresBridgeCta,
                liveAnnouncement = "$title. $sub",
                liveAssertive = true,
                activeRequestId = tracker.activeRequestId,
                micRms = 0f,
                playbackEnvelope = 0f
            )
        }
    }

    private fun enterReadyLocked(keepResponse: Boolean = false, mutedCue: Boolean = false, cue: String? = null) {
        val response = if (keepResponse) _ui.value.responseText else _ui.value.responseText
        val inline = when {
            mutedCue && response.isNotBlank() -> response
            response.isNotBlank() && keepResponse -> response
            else -> OracleConfig.COPY_TAP_PROMPT
        }
        val sub = cue ?: if (mutedCue) OracleConfig.COPY_MUTED_TEXT else null
        _ui.update {
            it.copy(
                phase = OraclePhase.READY,
                inlineText = if (sub != null && response.isNotBlank()) "$response · $sub" else inline,
                errorTitle = null,
                errorSubLabel = sub,
                requiresBridgeCta = false,
                readyCue = sub,
                listenCountdownSec = null,
                listenWarn = false,
                listenProgress = 0f,
                liveAnnouncement = "ORACLE ready",
                liveAssertive = false,
                activeRequestId = null,
                micRms = 0f,
                playbackEnvelope = 0f,
                connectionLabel = "Connected",
                reconnectedWhileError = false
            )
        }
        haptics.play(HapticCue.READY_TICK)
    }

    private fun enterDisconnected(announce: Boolean) {
        _ui.update {
            it.copy(
                phase = OraclePhase.DISCONNECTED,
                liveAnnouncement = if (it.paired) "ORACLE offline" else "ORACLE unpaired",
                liveAssertive = announce,
                connectionLabel = if (it.paired) "Offline" else "Unpaired",
                micRms = 0f,
                playbackEnvelope = 0f
            )
        }
    }

    private fun scheduleReconnect(reset: Boolean) {
        val ui = _ui.value
        if (!ui.paired || !ui.foreground || ui.autoReconnectPaused) return
        if (ui.phase == OraclePhase.ERROR) {
            // Reconnect may restore the link, but must never replay the failed request.
        }
        if (reset) _ui.update { it.copy(reconnectAttempt = 0) }
        if (_ui.value.reconnectAttempt >= OracleConfig.RECONNECT_MAX_ATTEMPTS) return
        reconnectJob?.cancel()
        reconnectJob = workScope.launch {
            val attempt = _ui.value.reconnectAttempt
            val delayMs = OracleConfig.RECONNECT_BACKOFF_MS.getOrElse(attempt) { OracleConfig.RECONNECT_BACKOFF_CAP_MS }
                .coerceAtMost(OracleConfig.RECONNECT_BACKOFF_CAP_MS)
            delay(delayMs)
            mutex.withLock {
                if (!_ui.value.foreground || !_ui.value.paired || _ui.value.autoReconnectPaused) return@withLock
                if (transport.connectionState.value == TransportConnectionState.CONNECTED) return@withLock
                _ui.update { it.copy(reconnectAttempt = it.reconnectAttempt + 1) }
                if (_ui.value.phase != OraclePhase.ERROR) {
                    connectLocked(userInitiated = false)
                } else {
                    // Stay in error; restore connectivity only.
                    transport.connect()
                }
            }
        }
    }

    private suspend fun abortActiveWorkLocked() {
        utteranceCapJob?.cancel()
        requestTimeoutJob?.cancel()
        playbackJob?.cancel()
        mic.abort()
        speech.stop()
        tracker.activeRequestId?.let {
            tracker.markTerminal(it)
            transport.cancel(it)
        }
    }

    private suspend fun toggleMuteLocked() {
        val muted = !_ui.value.muted
        if (muted && _ui.value.phase == OraclePhase.SPEAKING) {
            speech.stop()
            playbackJob?.cancel()
            tracker.markTerminal(tracker.activeRequestId)
            speech.setMuted(true)
            _ui.update { it.copy(muted = true) }
            enterReadyLocked(keepResponse = true, mutedCue = true)
        } else {
            speech.setMuted(muted)
            _ui.update { it.copy(muted = muted) }
        }
        haptics.play(HapticCue.LIGHT_TAP)
    }

    private fun openBridgeLocked() {
        _ui.update { it.copy(screen = OracleScreen.BRIDGE) }
    }

    private fun openPairConfirmLocked() {
        _ui.update { it.copy(screen = OracleScreen.PAIR_CONFIRM) }
    }

    private fun bumpVolumeDismiss() {
        volumeDismissJob?.cancel()
        volumeDismissJob = workScope.launch {
            delay(OracleConfig.VOLUME_OVERLAY_DISMISS_MS)
            _ui.update { it.copy(volumeOverlayVisible = false) }
        }
    }

    fun pairingSnapshot(): PairingInfo? = pairingStore.load()

    fun close() {
        workJob.cancel()
        mic.abort()
        speech.stop()
    }
}
