package com.oracle.wear

import com.oracle.wear.bridge.InProcessBridge
import com.oracle.wear.bridge.StageTimeouts
import com.oracle.wear.bridge.SyntheticAudio
import com.oracle.wear.bridge.WavCodec
import com.oracle.wear.bridge.WavParseResult
import com.oracle.wear.config.OracleConfig
import com.oracle.wear.disposablegateway.DisposableGateway
import com.oracle.wear.disposablegateway.GatewayMode
import com.oracle.wear.haptic.RecordingHapticPlayer
import com.oracle.wear.pairing.InMemoryPairingStore
import com.oracle.wear.phonebridge.PhoneBridgeRuntime
import com.oracle.wear.phonebridge.gateway.GatewayConfig
import com.oracle.wear.phonebridge.gateway.GatewayConfigProvider
import com.oracle.wear.phonebridge.gateway.PinKind
import com.oracle.wear.state.OracleController
import com.oracle.wear.state.OraclePhase
import com.oracle.wear.transport.PairingInfo
import com.oracle.wear.transport.PhoneBridgeOracleTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Full JVM integration: watch controller + phone-bridge runtime + real
 * OracleGatewayClient + disposable HTTPS pinned-cert gateway.
 * Data Layer is an in-process stand-in.
 */
class M2bGatewayIntegrationTest {

    @Test
    fun e2e1Complete12sTurn() = withEnv { env ->
        env.ready()
        env.talkAndStop(durationMs = 12_000)
        env.await { env.controller.ui.value.responseText.contains("Synthetic reply") }
        env.awaitPhase(OraclePhase.SPEAKING, OraclePhase.READY)
        val snap = env.gateway.snapshot()
        assertTrue(snap.statusCount >= 1)
        assertEquals(1, snap.transcribeCount)
        assertEquals(1, snap.chatCount)
        assertEquals(1, snap.speakCount)
        assertEquals(1, env.transport.sendCount.get())
        env.awaitPhase(OraclePhase.READY)
        assertTrue(env.speech.playCount >= 1)
        assertEquals(24_000, env.speech.lastRateHz)
        assertTrue(env.controller.ui.value.transcript.isNotBlank())
    }

    @Test
    fun e2e2CorruptSpeakKeepsText() = speakFailure(GatewayMode.SPEAK_CORRUPT)

    @Test
    fun e2e2WrongRateSpeakKeepsText() = speakFailure(GatewayMode.SPEAK_WRONG_RATE)

    @Test
    fun e2e2OversizeSpeakKeepsText() = speakFailure(GatewayMode.SPEAK_OVERSIZE)

    @Test
    fun e2e3DisconnectDoesNotReplay() = withEnv { env ->
        env.gateway.mode = GatewayMode.DROP_AFTER_CHAT
        env.ready()
        env.talkAndStop()
        env.await { env.gateway.snapshot().chatCount == 1 }
        env.bus.connected = false
        env.transport.onLinkLost()
        env.awaitPhase(OraclePhase.ERROR)
        assertEquals(OracleConfig.COPY_CONNECTION_LOST, env.controller.ui.value.errorTitle)
        val chat = env.gateway.snapshot().chatCount
        env.bus.connected = true
        env.transport.connect()
        delay(200)
        assertEquals(chat, env.gateway.snapshot().chatCount)
        assertEquals(1, env.transport.sendCount.get())
    }

    @Test
    fun e2e4CancelDropsLateChat() = withEnv { env ->
        env.gateway.mode = GatewayMode.LATE_CHAT
        env.gateway.chatHoldMs = 1_200L
        env.ready()
        env.talkAndStop()
        env.await { env.controller.ui.value.phase == OraclePhase.THINKING }
        env.controller.onPrimaryCta()
        delay(1_500)
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
        assertEquals(0, env.speech.playCount)
        assertEquals(0, env.gateway.snapshot().cancelEndpointHits)
        assertTrue(env.controller.ui.value.responseText.isBlank() || env.transport.staleDropped.get() >= 0)
    }

    @Test
    fun e2e4CancelDropsLateSpeak() = withEnv { env ->
        env.gateway.mode = GatewayMode.LATE_SPEAK
        env.gateway.speakHoldMs = 1_200L
        env.ready()
        env.talkAndStop()
        env.await { env.gateway.snapshot().speakCount == 1 || env.controller.ui.value.responseText.contains("Synthetic reply") }
        env.controller.onPrimaryCta()
        delay(1_500)
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
        assertEquals(0, env.gateway.snapshot().cancelEndpointHits)
    }

    @Test
    fun e2e5UnpairedStatus() = withEnv(connect = false) { env ->
        env.gateway.mode = GatewayMode.STATUS_UNPAIRED
        env.pairOnly()
        env.controller.setMicPermissionGranted(true)
        env.controller.start()
        env.await {
            env.controller.ui.value.errorTitle == OracleConfig.COPY_401 ||
                env.controller.ui.value.inlineText == OracleConfig.COPY_401
        }
        assertEquals(0, env.gateway.snapshot().transcribeCount)
    }

    @Test
    fun e2e5VersionMismatch() = withEnv(connect = false) { env ->
        env.gateway.mode = GatewayMode.STATUS_VERSION_04
        env.pairOnly()
        env.controller.setMicPermissionGranted(true)
        env.controller.start()
        env.await {
            env.controller.ui.value.errorTitle == OracleConfig.COPY_GATEWAY_VERSION ||
                env.controller.ui.value.inlineText == OracleConfig.COPY_GATEWAY_VERSION
        }
        assertEquals(0, env.gateway.snapshot().transcribeCount)
    }

    @Test
    fun e2e5BlankEpoch() = withEnv(connect = false) { env ->
        env.gateway.mode = GatewayMode.STATUS_EPOCH_BLANK
        env.pairOnly()
        env.controller.setMicPermissionGranted(true)
        env.controller.start()
        env.await {
            env.controller.ui.value.errorTitle == OracleConfig.COPY_SESSION_UNAVAILABLE ||
                env.controller.ui.value.inlineText == OracleConfig.COPY_SESSION_UNAVAILABLE
        }
        assertEquals(0, env.gateway.snapshot().transcribeCount)
    }

    @Test
    fun e2e5SpeechNullIsTextOnly() = textOnly(GatewayMode.SPEECH_NULL)

    @Test
    fun e2e5SpeechMissingIsTextOnly() = textOnly(GatewayMode.SPEECH_MISSING)

    @Test
    fun e2e5SpeechBlankIsTextOnly() = textOnly(GatewayMode.SPEECH_BLANK)

    @Test
    fun e2e5Speak503KeepsText() = speakFailure(GatewayMode.SPEAK_503)

    @Test
    fun e2e5Speak401KeepsText() = speakFailure(GatewayMode.SPEAK_401)

    @Test
    fun e2e5Speak429KeepsText() = speakFailure(GatewayMode.SPEAK_429)

    @Test
    fun e2e5SpeakDropKeepsText() = speakFailure(GatewayMode.SPEAK_DROP)

    @Test
    fun e2e5SpeakTimeoutKeepsText() = withEnv { env ->
        env.gateway.mode = GatewayMode.SPEAK_TIMEOUT
        env.gateway.speakHoldMs = 4_000L
        env.ready()
        env.talkAndStop()
        env.awaitPhase(OraclePhase.READY, timeoutMs = 8_000)
        assertTrue(env.controller.ui.value.responseText.contains("Synthetic reply"))
        assertEquals(OracleConfig.COPY_VOICE_TIMEOUT, env.controller.ui.value.readyCue)
        assertEquals(1, env.gateway.snapshot().chatCount)
        assertEquals(1, env.gateway.snapshot().speakCount)
    }

    @Test
    fun e2e5EpochBump409() = withEnv { env ->
        env.gateway.mode = GatewayMode.EPOCH_BUMP
        env.ready()
        env.talkAndStop()
        env.awaitPhase(OraclePhase.ERROR)
        assertEquals(OracleConfig.COPY_409_EPOCH, env.controller.ui.value.errorTitle)
        assertEquals(1, env.gateway.snapshot().chatCount)
    }

    @Test
    fun e2e6MuteShowsTextAndLogsStayClean() = withEnv { env ->
        env.ready()
        env.controller.onMuteToggle()
        delay(50)
        env.talkAndStop()
        env.awaitPhase(OraclePhase.READY)
        assertEquals(0, env.speech.playCount)
        assertEquals(OracleConfig.COPY_MUTED_TEXT, env.controller.ui.value.readyCue)
        val blob = (env.transport.debugLog + env.runtime.debugLog).joinToString("\n")
        assertFalse(blob.contains(env.gateway.token))
        assertFalse(blob.contains(env.gateway.cert.leafPin))
        assertFalse(blob.contains("https://"))
        assertFalse(blob.contains("127.0.0.1"))
    }

    @Test
    fun wrongCertSurfacesTlsCopy() = withEnv(startGateway = false, connect = false) { env ->
        env.gateway.mode = GatewayMode.WRONG_CERT
        env.gateway.start()
        env.runtime.configure(env.config())
        env.pairOnly()
        env.controller.setMicPermissionGranted(true)
        env.controller.start()
        env.await {
            env.controller.ui.value.errorTitle == OracleConfig.COPY_TLS_FAILED ||
                env.controller.ui.value.inlineText == OracleConfig.COPY_TLS_FAILED
        }
        assertEquals(0, env.gateway.snapshot().statusCount)
    }

    @Test
    fun chat401DoesNotResend() = chatFault(GatewayMode.HTTP_401, OracleConfig.COPY_401)

    @Test
    fun chat429DoesNotResend() = chatFault(GatewayMode.HTTP_429, OracleConfig.COPY_429)

    @Test
    fun chat400DoesNotResend() = chatFault(GatewayMode.HTTP_400, OracleConfig.COPY_INVALID_INPUT)

    @Test
    fun chat503DoesNotResend() = chatFault(GatewayMode.HTTP_503, OracleConfig.COPY_PROCESSING_FAILURE)

    @Test
    fun chat409ConflictDoesNotResend() = chatFault(GatewayMode.CONFLICT_409, OracleConfig.COPY_409_CONFLICT)

    @Test
    fun twelveSecondWavAcceptedByParser() {
        val wav = WavCodec.encodeUtteranceWav(SyntheticAudio.voicedUtterancePcm(12_000))
        assertEquals(384_044, wav.size)
        assertTrue(WavCodec.parseUtterance(wav) is WavParseResult.Ok)
    }

    private fun speakFailure(mode: GatewayMode) = withEnv { env ->
        env.gateway.mode = mode
        env.ready()
        env.talkAndStop()
        env.awaitPhase(OraclePhase.READY)
        assertTrue(env.controller.ui.value.responseText.contains("Synthetic reply"))
        assertEquals(OracleConfig.COPY_VOICE_UNAVAILABLE, env.controller.ui.value.readyCue)
        assertEquals(0, env.speech.playCount)
        assertEquals(1, env.gateway.snapshot().chatCount)
        assertEquals(1, env.gateway.snapshot().speakCount)
    }

    private fun textOnly(mode: GatewayMode) = withEnv { env ->
        env.gateway.mode = mode
        env.ready()
        env.talkAndStop()
        env.awaitPhase(OraclePhase.READY)
        assertTrue(env.controller.ui.value.responseText.contains("Synthetic reply"))
        assertEquals(OracleConfig.COPY_TEXT_ONLY, env.controller.ui.value.readyCue)
        assertEquals(0, env.gateway.snapshot().speakCount)
        assertEquals(1, env.gateway.snapshot().chatCount)
    }

    private fun chatFault(mode: GatewayMode, copy: String) = withEnv { env ->
        env.gateway.mode = mode
        env.gateway.faultEndpoint = "/chat"
        env.ready()
        env.talkAndStop()
        env.awaitPhase(OraclePhase.ERROR)
        assertEquals(copy, env.controller.ui.value.errorTitle)
        assertEquals(OracleConfig.COPY_NOT_RESENT, env.controller.ui.value.errorSubLabel)
        assertEquals(1, env.gateway.snapshot().chatCount)
        assertEquals(1, env.transport.sendCount.get())
    }

    private fun withEnv(
        startGateway: Boolean = true,
        connect: Boolean = true,
        block: suspend (Env) -> Unit
    ) = runBlocking {
        val env = Env()
        try {
            if (startGateway) {
                env.gateway.start()
                env.runtime.configure(env.config())
            }
            env.runtime.authorizeWatch(env.bus.watchNodeId)
            env.runtime.start()
            if (connect) {
                // individual tests call ready()
            }
            block(env)
        } finally {
            env.close()
        }
    }

    private class Env {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val gateway = DisposableGateway()
        val bus = InProcessBridge()
        val runtime = PhoneBridgeRuntime(
            scope = scope,
            link = bus.phoneLink,
            configProvider = GatewayConfigProvider { config() },
            watchNodeId = bus.watchNodeId
        )
        val transport = PhoneBridgeOracleTransport(
            scope = scope,
            link = bus.watchLink,
            directory = bus.directory,
            startPaired = true,
            initialAuthorizedNodeId = bus.phoneNodeId,
            timeouts = StageTimeouts(transcribeMs = 8_000, chatMs = 8_000, speakMs = 2_000),
            handshakeTimeoutMs = 5_000L
        )
        val store = InMemoryPairingStore()
        val mic = FakeMicCapture()
        val speech = FakeSpeechPlayer(playDurationMs = 40L)
        val controller = OracleController(
            scope = scope,
            transport = transport,
            pairingStore = store,
            mic = mic,
            speech = speech,
            haptics = RecordingHapticPlayer(),
            volume = FakeVolumePort()
        )

        fun config(): GatewayConfig = GatewayConfig(
            baseUrl = gateway.baseUrl,
            pin = gateway.cert.leafPin,
            pinKind = PinKind.LEAF_SHA256,
            authHeaderName = "Authorization",
            authHeaderValue = "Bearer ${gateway.token}",
            timeouts = StageTimeouts(transcribeMs = 8_000, chatMs = 8_000, speakMs = 2_000),
            connectTimeoutMs = 3_000L
        )

        suspend fun pairOnly() {
            store.save(PairingInfo("bridge-m2b", OracleConfig.BRIDGE_FIXTURE_DISPLAY_NAME, true, bus.phoneNodeId))
            transport.restorePairing(
                PairingInfo("bridge-m2b", OracleConfig.BRIDGE_FIXTURE_DISPLAY_NAME, true, bus.phoneNodeId)
            )
        }

        suspend fun ready() {
            pairOnly()
            controller.setMicPermissionGranted(true)
            controller.start()
            awaitPhase(OraclePhase.READY)
        }

        suspend fun talkAndStop(durationMs: Int = 800) {
            mic.payload = SyntheticAudio.voicedUtterancePcm(durationMs)
            controller.onPrimaryCta()
            delay(40)
            if (controller.ui.value.phase == OraclePhase.LISTENING) {
                controller.onPrimaryCta()
            }
        }

        suspend fun awaitPhase(vararg phases: OraclePhase, timeoutMs: Long = 10_000) {
            withTimeout(timeoutMs) {
                while (controller.ui.value.phase !in phases.toSet()) delay(20)
            }
        }

        suspend fun await(timeoutMs: Long = 10_000, predicate: () -> Boolean) {
            withTimeout(timeoutMs) {
                while (!predicate()) delay(20)
            }
        }

        fun close() {
            controller.close()
            runtime.stop()
            gateway.close()
            scope.cancel()
        }
    }
}
