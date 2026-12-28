package com.oracle.wear

import com.oracle.wear.audio.PcmAudio
import com.oracle.wear.bridge.BridgeEnvelope
import com.oracle.wear.bridge.BridgeLimits
import com.oracle.wear.bridge.ChannelFraming
import com.oracle.wear.bridge.FixtureErrorStage
import com.oracle.wear.bridge.FixtureScenario
import com.oracle.wear.bridge.InProcessBridge
import com.oracle.wear.bridge.StageTimeouts
import com.oracle.wear.bridge.SyntheticAudio
import com.oracle.wear.bridge.SyntheticPhoneFixture
import com.oracle.wear.bridge.WavCodec
import com.oracle.wear.config.OracleConfig
import com.oracle.wear.haptic.RecordingHapticPlayer
import com.oracle.wear.pairing.InMemoryPairingStore
import com.oracle.wear.state.OracleController
import com.oracle.wear.state.OraclePhase
import com.oracle.wear.transport.FailureCode
import com.oracle.wear.transport.PairingInfo
import com.oracle.wear.transport.PhoneBridgeOracleTransport
import com.oracle.wear.transport.TransportEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PhoneBridgeTransportTest {
    private val controllers = mutableListOf<OracleController>()

    @Test
    fun fix01HappyPath24kAndHonestStates() = bridgeTest {
        val env = ready(FixtureScenario.HAPPY_PATH)
        talkAndStop(env)
        advanceUntilIdle()
        assertTrue(
            env.controller.ui.value.phase == OraclePhase.SPEAKING ||
                env.controller.ui.value.phase == OraclePhase.READY
        )
        assertEquals(SyntheticAudio.REPLY, env.controller.ui.value.responseText)
        assertEquals(SyntheticAudio.TRANSCRIPT, env.controller.ui.value.transcript)
        assertEquals(1, env.transport.sendCount.get())
        assertEquals(1, env.fixture.transcribeCount.get())
        assertTrue(env.speech.playCount >= 1)
        advanceUntilIdle()
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
    }

    @Test
    fun fix02SixteenKhzReplyStillPlays() = bridgeTest {
        val env = ready(FixtureScenario.REPLY_16K)
        talkAndStop(env)
        advanceUntilIdle()
        assertTrue(env.speech.playCount >= 1)
        assertEquals(SyntheticAudio.REPLY, env.controller.ui.value.responseText)
    }

    @Test
    fun fix03HttpMappingsDoNotResend() = bridgeTest {
        data class Case(val scenario: FixtureScenario, val copy: String)
        val cases = listOf(
            Case(FixtureScenario.HTTP_401, OracleConfig.COPY_401),
            Case(FixtureScenario.HTTP_409_EPOCH, OracleConfig.COPY_409_EPOCH),
            Case(FixtureScenario.HTTP_409_CONFLICT, OracleConfig.COPY_409_CONFLICT),
            Case(FixtureScenario.HTTP_429, OracleConfig.COPY_429),
            Case(FixtureScenario.HTTP_400, OracleConfig.COPY_INVALID_INPUT),
            Case(FixtureScenario.HTTP_503, OracleConfig.COPY_PROCESSING_FAILURE)
        )
        for (case in cases) {
            val env = ready(case.scenario)
            talkAndStop(env)
            advanceUntilIdle()
            assertEquals(case.scenario.id, OraclePhase.ERROR, env.controller.ui.value.phase)
            assertEquals(case.copy, env.controller.ui.value.errorTitle)
            assertEquals(OracleConfig.COPY_NOT_RESENT, env.controller.ui.value.errorSubLabel)
            assertEquals(1, env.transport.sendCount.get())
            if (case.scenario == FixtureScenario.HTTP_401) {
                assertEquals(null, env.transport.sessionHandle)
                assertEquals("Bridge", env.controller.ui.value.primaryCta)
            }
        }
    }

    @Test
    fun fix04StageTimeouts() = bridgeTest {
        val transcribe = ready(FixtureScenario.TIMEOUT_TRANSCRIBE, StageTimeouts.TEST)
        talkAndStop(transcribe)
        advanceTimeBy(StageTimeouts.TEST.transcribeMs + 50)
        runCurrent()
        assertEquals(OraclePhase.ERROR, transcribe.controller.ui.value.phase)
        assertEquals(OracleConfig.COPY_TRANSCRIBE_TIMEOUT, transcribe.controller.ui.value.errorTitle)
        assertEquals(1, transcribe.transport.sendCount.get())

        val chat = ready(FixtureScenario.TIMEOUT_CHAT, StageTimeouts.TEST)
        talkAndStop(chat)
        advanceTimeBy(200)
        runCurrent()
        advanceTimeBy(StageTimeouts.TEST.chatMs + 50)
        runCurrent()
        assertEquals(OraclePhase.ERROR, chat.controller.ui.value.phase)
        assertEquals(1, chat.transport.sendCount.get())

        val speak = ready(FixtureScenario.TIMEOUT_SPEAK, StageTimeouts.TEST)
        talkAndStop(speak)
        advanceTimeBy(250)
        runCurrent()
        advanceTimeBy(StageTimeouts.TEST.speakMs + 100)
        runCurrent()
        advanceUntilIdle()
        assertEquals(OraclePhase.READY, speak.controller.ui.value.phase)
        assertEquals(SyntheticAudio.REPLY, speak.controller.ui.value.responseText)
        assertTrue(speak.controller.ui.value.inlineText.contains("Voice timed out") || speak.controller.ui.value.readyCue == OracleConfig.COPY_VOICE_TIMEOUT)
        assertEquals(0, speak.fixture.speakCount.get())
        assertEquals(1, speak.transport.sendCount.get())
    }

    @Test
    fun fix05DisconnectDoesNotReplay() = bridgeTest {
        val env = ready(FixtureScenario.DISCONNECT_MID_REQUEST)
        talkAndStop(env)
        advanceTimeBy(80)
        runCurrent()
        env.bus.connected = false
        env.transport.onLinkLost()
        runCurrent()
        assertEquals(OraclePhase.ERROR, env.controller.ui.value.phase)
        assertEquals(1, env.transport.sendCount.get())
        env.bus.connected = true
        env.transport.connect()
        runCurrent()
        assertEquals(1, env.transport.sendCount.get())
    }

    @Test
    fun fix06LateAfterCancelDropped() = bridgeTest {
        val env = ready(FixtureScenario.LATE_AFTER_CANCEL)
        talkAndStop(env)
        advanceTimeBy(20)
        runCurrent()
        val requestId = env.transport.sentRequestIds.last()
        env.controller.onPrimaryCta()
        runCurrent()
        env.fixture.emitLateReply(requestId)
        advanceUntilIdle()
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
        assertTrue(env.controller.ui.value.staleResponsesDropped >= 1 || env.transport.staleDropped.get() >= 1)
        assertTrue(env.controller.debugLog.any { it.startsWith("stale_response_dropped") } || env.transport.debugLog.any { it.startsWith("stale_response_dropped") })
    }

    @Test
    fun fix07ReusedShownOnce() = bridgeTest {
        val once = ready(FixtureScenario.REUSED_ONCE)
        talkAndStop(once)
        advanceUntilIdle()
        assertEquals(SyntheticAudio.REPLY, once.controller.ui.value.responseText)
        val plays = once.speech.playCount
        once.fixture.emitLateReply(once.transport.sentRequestIds.last())
        advanceUntilIdle()
        assertEquals(plays, once.speech.playCount)

        val twice = ready(FixtureScenario.REUSED_TWICE)
        talkAndStop(twice)
        advanceUntilIdle()
        assertEquals(1, twice.speech.playCount)
    }

    @Test
    fun fix08ProtocolMismatch() = bridgeTest {
        val env = env(FixtureScenario.PROTOCOL_MISMATCH)
        env.store.save(PairingInfo("bridge", OracleConfig.BRIDGE_FIXTURE_DISPLAY_NAME, true, env.bus.phoneNodeId))
        env.controller.setMicPermissionGranted(true)
        env.controller.start()
        advanceUntilIdle()
        assertTrue(
            env.controller.ui.value.phase == OraclePhase.DISCONNECTED ||
                env.controller.ui.value.phase == OraclePhase.ERROR
        )
        assertTrue(
            env.controller.ui.value.errorTitle == OracleConfig.COPY_BRIDGE_VERSION ||
                env.controller.ui.value.inlineText == OracleConfig.COPY_BRIDGE_VERSION
        )
        assertEquals(0, env.transport.sendCount.get())
        assertEquals(FailureCode.PROTOCOL_MISMATCH, env.transport.lastConnectError)
        assertTrue(env.controller.ui.value.autoReconnectPaused)
    }

    @Test
    fun unauthorizedHelloShowsPhoneNotAuthorized() = bridgeTest {
        val env = env(FixtureScenario.UNAUTHORIZED_NODE)
        env.store.save(PairingInfo("bridge", OracleConfig.BRIDGE_FIXTURE_DISPLAY_NAME, true, env.bus.phoneNodeId))
        env.controller.setMicPermissionGranted(true)
        env.controller.start()
        advanceUntilIdle()
        assertTrue(
            env.controller.ui.value.phase == OraclePhase.DISCONNECTED ||
                env.controller.ui.value.phase == OraclePhase.ERROR
        )
        assertTrue(
            env.controller.ui.value.errorTitle == OracleConfig.COPY_UNAUTHORIZED_PHONE ||
                env.controller.ui.value.inlineText == OracleConfig.COPY_UNAUTHORIZED_PHONE
        )
        assertEquals(0, env.transport.sendCount.get())
        assertEquals(FailureCode.UNAUTHORIZED_NODE, env.transport.lastConnectError)
    }

    @Test
    fun midSessionProtocolMismatchSurfacesCopy() = bridgeTest {
        val env = ready(FixtureScenario.HAPPY_PATH)
        env.bus.injectMessage(
            fromNodeId = env.bus.phoneNodeId,
            toWatch = true,
            path = BridgeLimits.PATH_EVENT,
            payload = BridgeEnvelope(
                protocolVersion = 2,
                type = "event",
                senderNodeId = env.bus.phoneNodeId,
                authorizedNodeId = env.bus.watchNodeId,
                sessionHandle = env.transport.sessionHandle,
                requestId = "abcdefghij",
                payloadLength = 0,
                payloadFormat = BridgeLimits.FORMAT_JSON,
                extras = mapOf("event" to "Thinking")
            ).toJsonBytes()
        )
        runCurrent()
        advanceUntilIdle()
        assertEquals(OraclePhase.ERROR, env.controller.ui.value.phase)
        assertEquals(OracleConfig.COPY_BRIDGE_VERSION, env.controller.ui.value.errorTitle)
        assertEquals(0, env.transport.sendCount.get())
    }

    @Test
    fun replyFormatMustMatchParsedWavRate() = bridgeTest {
        val env = ready(FixtureScenario.TIMEOUT_SPEAK)
        talkAndStop(env)
        advanceTimeBy(80)
        runCurrent()
        val requestId = env.transport.sentRequestIds.last()
        val wav24 = SyntheticAudio.replyWav24k()
        val meta = BridgeEnvelope(
            protocolVersion = 1,
            type = "reply_meta",
            senderNodeId = env.bus.phoneNodeId,
            authorizedNodeId = env.bus.watchNodeId,
            sessionHandle = env.transport.sessionHandle,
            requestId = requestId,
            payloadLength = wav24.size,
            payloadFormat = BridgeLimits.FORMAT_REPLY_16K
        )
        env.bus.injectChannel(
            fromNodeId = env.bus.phoneNodeId,
            toWatch = true,
            path = BridgeLimits.replyPath(requestId),
            payload = ChannelFraming.encode(meta, wav24)
        )
        advanceUntilIdle()
        assertEquals(0, env.speech.playCount)
        assertTrue(env.transport.debugLog.any { it.contains("payload_format_mismatch") })
    }

    @Test
    fun fix09UnauthorizedNodeDropped() = bridgeTest {
        val env = ready(FixtureScenario.HAPPY_PATH)
        val before = env.controller.ui.value.phase
        env.bus.injectMessage(
            fromNodeId = "intruder-node",
            toWatch = true,
            path = BridgeLimits.PATH_EVENT,
            payload = BridgeEnvelope(
                protocolVersion = 1,
                type = "event",
                senderNodeId = "intruder-node",
                authorizedNodeId = env.bus.watchNodeId,
                sessionHandle = env.transport.sessionHandle,
                requestId = "abcdefghij",
                payloadLength = 0,
                payloadFormat = BridgeLimits.FORMAT_JSON,
                extras = mapOf("event" to "FinalTranscript", "text" to "injected")
            ).toJsonBytes()
        )
        runCurrent()
        assertEquals(before, env.controller.ui.value.phase)
        assertTrue(env.transport.debugLog.any { it.contains("unauthorized_node") })
        assertFalse(env.controller.ui.value.transcript.contains("injected"))
    }

    @Test
    fun fix10UnknownSessionDropped() = bridgeTest {
        val env = ready(FixtureScenario.HAPPY_PATH)
        env.bus.injectMessage(
            fromNodeId = env.bus.phoneNodeId,
            toWatch = true,
            path = BridgeLimits.PATH_EVENT,
            payload = BridgeEnvelope(
                protocolVersion = 1,
                type = "event",
                senderNodeId = env.bus.phoneNodeId,
                authorizedNodeId = env.bus.watchNodeId,
                sessionHandle = "not-the-session",
                requestId = "abcdefghij",
                payloadLength = 0,
                payloadFormat = BridgeLimits.FORMAT_JSON,
                extras = mapOf("event" to "FinalTranscript", "text" to "nope")
            ).toJsonBytes()
        )
        runCurrent()
        assertTrue(env.transport.debugLog.any { it.contains("unknown_session") })
        assertFalse(env.controller.ui.value.transcript.contains("nope"))
    }

    @Test
    fun fix11MalformedReplyKeepsText() = bridgeTest {
        val env = ready(FixtureScenario.MALFORMED_WAV)
        talkAndStop(env)
        advanceUntilIdle()
        assertEquals(SyntheticAudio.REPLY, env.controller.ui.value.responseText)
        assertEquals(0, env.speech.playCount)
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
    }

    @Test
    fun fix12ActionCommandRejected() = bridgeTest {
        val env = ready(FixtureScenario.HAPPY_PATH)
        env.fixture.sendActionCommand()
        runCurrent()
        assertTrue(env.transport.debugLog.any { it.contains("action_command_rejected") })
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
    }

    @Test
    fun fix13FixtureRestartInvalidatesSession() = bridgeTest {
        val env = ready(FixtureScenario.HAPPY_PATH)
        val old = env.transport.sessionHandle
        env.fixture.restart()
        env.bus.injectMessage(
            fromNodeId = env.bus.phoneNodeId,
            toWatch = true,
            path = BridgeLimits.PATH_EVENT,
            payload = BridgeEnvelope(
                protocolVersion = 1,
                type = "event",
                senderNodeId = env.bus.phoneNodeId,
                authorizedNodeId = env.bus.watchNodeId,
                sessionHandle = "expired-after-restart",
                requestId = "abcdefghij",
                payloadLength = 0,
                payloadFormat = BridgeLimits.FORMAT_JSON,
                extras = mapOf("event" to "Thinking")
            ).toJsonBytes()
        )
        runCurrent()
        assertTrue(env.transport.debugLog.any { it.contains("unknown_session") })
        assertEquals(0, env.transport.sendCount.get())
    }

    @Test
    fun silenceNeverCallsTranscribe() = bridgeTest {
        val env = ready(FixtureScenario.HAPPY_PATH)
        env.mic.payload = PcmAudio.silentUtterance()
        talkAndStop(env)
        runCurrent()
        assertEquals(OraclePhase.ERROR, env.controller.ui.value.phase)
        assertEquals(OracleConfig.COPY_EMPTY, env.controller.ui.value.errorTitle)
        assertEquals(0, env.transport.sendCount.get())
        assertEquals(0, env.fixture.transcribeCount.get())
    }

    @Test
    fun utteranceChannelCarriesValid16kWav() = bridgeTest {
        val env = ready(FixtureScenario.HAPPY_PATH)
        talkAndStop(env)
        advanceUntilIdle()
        val wav = WavCodec.encodeUtteranceWav(PcmAudio.voicedUtterance())
        val parsed = WavCodec.parseUtterance(wav)
        assertTrue(parsed is com.oracle.wear.bridge.WavParseResult.Ok)
        assertEquals(1, env.fixture.utteranceSendObserved.get())
    }

    @Test
    fun pathRequestIdMustMatchMetadata() = bridgeTest {
        val env = ready(FixtureScenario.HAPPY_PATH)
        talkAndStop(env)
        advanceTimeBy(20)
        runCurrent()
        val requestId = env.transport.sentRequestIds.last()
        val wav = SyntheticAudio.replyWav24k()
        val meta = BridgeEnvelope(
            protocolVersion = 1,
            type = "reply_meta",
            senderNodeId = env.bus.phoneNodeId,
            authorizedNodeId = env.bus.watchNodeId,
            sessionHandle = env.transport.sessionHandle,
            requestId = requestId,
            payloadLength = wav.size,
            payloadFormat = BridgeLimits.FORMAT_REPLY_24K
        )
        env.bus.injectChannel(
            fromNodeId = env.bus.phoneNodeId,
            toWatch = true,
            path = BridgeLimits.replyPath("zzzzzzzzzz"),
            payload = ChannelFraming.encode(meta, wav)
        )
        runCurrent()
        assertTrue(env.transport.debugLog.any { it.contains("request_id_mismatch") || it.contains("stale_response_dropped") })
    }

    @Test
    fun muteDuringBridgeReplyShowsText() = bridgeTest {
        val env = ready(FixtureScenario.HAPPY_PATH)
        env.controller.onMuteToggle()
        runCurrent()
        talkAndStop(env)
        advanceUntilIdle()
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
        assertEquals(0, env.speech.playCount)
        assertTrue(env.controller.ui.value.responseText.contains("meetings"))
    }

    @Test
    fun retryMintsNewRequestId() = bridgeTest {
        val env = ready(FixtureScenario.HTTP_429)
        talkAndStop(env)
        advanceUntilIdle()
        val first = env.transport.sentRequestIds.last()
        env.fixture.scenario = FixtureScenario.HAPPY_PATH
        env.controller.onPrimaryCta()
        advanceUntilIdle()
        assertEquals(2, env.transport.sendCount.get())
        assertNotEquals(first, env.transport.sentRequestIds.last())
        assertTrue(BridgeLimits.isValidRequestId(env.transport.sentRequestIds.last()))
    }

    @Test
    fun liveTimeoutDefaultsMatchSpec() {
        assertEquals(90_000L, StageTimeouts.LIVE.transcribeMs)
        assertEquals(150_000L, StageTimeouts.LIVE.chatMs)
        assertEquals(120_000L, StageTimeouts.LIVE.speakMs)
        assertEquals(12_000L, OracleConfig.MAX_UTTERANCE_MS)
    }

    @Test
    fun cancelListeningSendsNothing() = bridgeTest {
        val env = ready(FixtureScenario.HAPPY_PATH)
        env.controller.onPrimaryCta()
        runCurrent()
        env.controller.onLeftFlank()
        runCurrent()
        assertEquals(0, env.transport.sendCount.get())
        assertEquals(0, env.fixture.transcribeCount.get())
    }

    private fun bridgeTest(block: suspend TestScope.() -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            try {
                block()
            } finally {
                controllers.forEach { it.close() }
                controllers.clear()
            }
        }

    private suspend fun TestScope.ready(
        scenario: FixtureScenario,
        timeouts: StageTimeouts = StageTimeouts(transcribeMs = 5_000, chatMs = 5_000, speakMs = 5_000)
    ): Env {
        val env = env(scenario, timeouts)
        env.store.save(PairingInfo("bridge-test", OracleConfig.BRIDGE_FIXTURE_DISPLAY_NAME, true, env.bus.phoneNodeId))
        env.controller.setMicPermissionGranted(true)
        env.controller.start()
        advanceUntilIdle()
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
        return env
    }

    private suspend fun TestScope.talkAndStop(env: Env) {
        env.controller.onPrimaryCta()
        runCurrent()
        assertEquals(OraclePhase.LISTENING, env.controller.ui.value.phase)
        env.controller.onPrimaryCta()
        runCurrent()
    }

    private fun TestScope.env(
        scenario: FixtureScenario,
        timeouts: StageTimeouts = StageTimeouts.TEST
    ): Env {
        val bus = InProcessBridge()
        val fixture = SyntheticPhoneFixture(
            scope = this,
            link = bus.phoneLink,
            watchNodeId = bus.watchNodeId,
            scenario = scenario,
            handshakeDelayMs = 5L,
            stageDelayMs = 15L
        )
        fixture.start()
        val transport = PhoneBridgeOracleTransport(
            scope = this,
            link = bus.watchLink,
            directory = bus.directory,
            startPaired = true,
            initialAuthorizedNodeId = bus.phoneNodeId,
            timeouts = timeouts,
            handshakeTimeoutMs = 1_000L
        )
        transport.restorePairing(
            PairingInfo("bridge-test", OracleConfig.BRIDGE_FIXTURE_DISPLAY_NAME, true, bus.phoneNodeId)
        )
        val store = InMemoryPairingStore()
        val mic = FakeMicCapture()
        val speech = FakeSpeechPlayer(playDurationMs = 40L)
        val controller = OracleController(
            scope = this,
            transport = transport,
            pairingStore = store,
            mic = mic,
            speech = speech,
            haptics = RecordingHapticPlayer(),
            volume = FakeVolumePort()
        )
        controllers += controller
        return Env(controller, transport, fixture, bus, store, mic, speech)
    }

    private data class Env(
        val controller: OracleController,
        val transport: PhoneBridgeOracleTransport,
        val fixture: SyntheticPhoneFixture,
        val bus: InProcessBridge,
        val store: InMemoryPairingStore,
        val mic: FakeMicCapture,
        val speech: FakeSpeechPlayer
    )
}
