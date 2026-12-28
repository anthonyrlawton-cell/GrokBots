package com.oracle.wear

import com.oracle.wear.audio.PcmAudio
import com.oracle.wear.config.OracleConfig
import com.oracle.wear.haptic.HapticCue
import com.oracle.wear.haptic.RecordingHapticPlayer
import com.oracle.wear.pairing.InMemoryPairingStore
import com.oracle.wear.state.OracleController
import com.oracle.wear.state.OraclePhase
import com.oracle.wear.state.RequestTracker
import com.oracle.wear.transport.MockOracleTransport
import com.oracle.wear.transport.MockScenario
import com.oracle.wear.transport.PairingInfo
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class OracleControllerTest {
    private val activeControllers = mutableListOf<OracleController>()

    @Test
    fun launchUnpairedStartsDisconnectedWithoutMic() = controllerTest {
        val env = env(startPaired = false)
        env.controller.start()
        runCurrent()
        assertEquals(OraclePhase.DISCONNECTED, env.controller.ui.value.phase)
        assertEquals("Pair Bridge", env.controller.ui.value.primaryCta)
        assertEquals(0, env.mic.startCount)
        assertFalse(env.mic.isCapturing)
    }

    @Test
    fun mock01HappyPathReachesSpeakingThenReady() = controllerTest {
        val env = pairedReady(MockScenario.HAPPY_PATH)
        talkAndStop(env)
        advanceTimeBy(OracleConfig.MOCK_01_LATENCY_MS + 50)
        runCurrent()
        val speakingOrReady = env.controller.ui.value.phase
        assertTrue(
            speakingOrReady == OraclePhase.SPEAKING || speakingOrReady == OraclePhase.READY
        )
        assertEquals(OracleConfig.MOCK_RESPONSE, env.controller.ui.value.responseText)
        assertEquals(OracleConfig.MOCK_01_LATENCY_MS, env.controller.ui.value.lastLatencyMs)
        assertEquals(1, env.transport.sendUtteranceCount.get())
        advanceUntilIdle()
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
        assertEquals(OracleConfig.FPS_STATIC, env.controller.ui.value.orbFps)
    }

    @Test
    fun mock02HighLatencyReports1500ms() = controllerTest {
        val env = pairedReady(MockScenario.HIGH_LATENCY)
        talkAndStop(env)
        advanceTimeBy(400)
        runCurrent()
        assertEquals(OraclePhase.THINKING, env.controller.ui.value.phase)
        advanceTimeBy(OracleConfig.MOCK_02_LATENCY_MS)
        runCurrent()
        assertEquals(OracleConfig.MOCK_02_LATENCY_MS, env.controller.ui.value.lastLatencyMs)
        assertEquals(OracleConfig.MOCK_RESPONSE, env.controller.ui.value.responseText)
    }

    @Test
    fun mock03CancelThinkingDiscardsLateResponse() = controllerTest {
        val env = pairedReady(MockScenario.CANCEL_HOLD)
        talkAndStop(env)
        advanceTimeBy(200)
        runCurrent()
        assertEquals(OraclePhase.THINKING, env.controller.ui.value.phase)
        val requestId = env.transport.sentRequestIds.last()
        env.controller.onPrimaryCta()
        runCurrent()
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
        assertTrue(env.transport.canceledRequestIds.contains(requestId))
        env.transport.emitLateResponse(requestId)
        runCurrent()
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
        assertTrue(env.controller.ui.value.staleResponsesDropped >= 1)
        assertTrue(env.controller.debugLog.any { it.startsWith("stale_response_dropped") })
        assertTrue(env.haptics.played.contains(HapticCue.CANCEL))
    }

    @Test
    fun mock03StopSpeechHaltsAndCancels() = controllerTest {
        val env = pairedReady(MockScenario.HAPPY_PATH)
        talkAndStop(env)
        advanceTimeBy(OracleConfig.MOCK_01_LATENCY_MS + 20)
        runCurrent()
        assertEquals(OraclePhase.SPEAKING, env.controller.ui.value.phase)
        val before = System.nanoTime()
        env.controller.onPrimaryCta()
        runCurrent()
        val haltMs = (System.nanoTime() - before) / 1_000_000
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
        assertTrue(env.controller.ui.value.responseText.isNotBlank())
        assertTrue(env.speech.stopCount >= 1)
        assertTrue("stop speech halt ${haltMs}ms", haltMs <= OracleConfig.STOP_SPEECH_HALT_BUDGET_MS + 50)
        assertTrue(env.transport.cancelCount.get() >= 1)
    }

    @Test
    fun mock04DropDoesNotReplayOnReconnect() = controllerTest {
        val env = pairedReady(MockScenario.DROP_MID_REQUEST)
        talkAndStop(env)
        advanceTimeBy(OracleConfig.MOCK_04_DROP_AFTER_MS + 50)
        runCurrent()
        assertEquals(OraclePhase.ERROR, env.controller.ui.value.phase)
        assertEquals(OracleConfig.COPY_NOT_RESENT, env.controller.ui.value.errorSubLabel)
        assertEquals(1, env.transport.sendUtteranceCount.get())
        advanceTimeBy(OracleConfig.MOCK_04_RECONNECT_AFTER_MS + OracleConfig.MOCK_CONNECT_HANDSHAKE_MS + 50)
        runCurrent()
        assertEquals(1, env.transport.sendUtteranceCount.get())
        assertEquals(OraclePhase.ERROR, env.controller.ui.value.phase)
        env.controller.onPrimaryCta()
        runCurrent()
        advanceTimeBy(20)
        runCurrent()
        assertEquals(2, env.transport.sendUtteranceCount.get())
        assertNotEquals(env.transport.sentRequestIds[0], env.transport.sentRequestIds[1])
    }

    @Test
    fun mock05TimeoutGoesToErrorNeverReady() = controllerTest {
        val env = pairedReady(MockScenario.FORCE_TIMEOUT, timeoutMs = OracleConfig.REQUEST_TIMEOUT_TEST_MS)
        talkAndStop(env)
        advanceTimeBy(OracleConfig.REQUEST_TIMEOUT_TEST_MS + 50)
        runCurrent()
        assertEquals(OraclePhase.ERROR, env.controller.ui.value.phase)
        assertEquals(OracleConfig.COPY_TIMEOUT, env.controller.ui.value.errorTitle)
        assertEquals(OracleConfig.COPY_NOT_RESENT, env.controller.ui.value.errorSubLabel)
        assertTrue(env.transport.cancelCount.get() >= 1)
        advanceUntilIdle()
        assertEquals(OraclePhase.ERROR, env.controller.ui.value.phase)
    }

    @Test
    fun mock06PairAndUnpair() = controllerTest {
        val env = env(startPaired = false)
        env.controller.start()
        runCurrent()
        env.controller.onPrimaryCta()
        runCurrent()
        env.controller.confirmPair()
        advanceUntilIdle()
        assertTrue(env.controller.ui.value.paired)
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
        val stored = env.store.load()
        assertTrue(stored != null && stored.isSimulated)
        assertEquals(OracleConfig.MOCK_BRIDGE_DISPLAY_NAME, stored!!.bridgeDisplayName)
        env.controller.confirmUnpair()
        advanceUntilIdle()
        assertFalse(env.controller.ui.value.paired)
        assertEquals(OraclePhase.DISCONNECTED, env.controller.ui.value.phase)
        assertEquals(null, env.store.load())
    }

    @Test
    fun mock07GatewayErrorAndEmptySpeech() = controllerTest {
        val env = pairedReady(MockScenario.GATEWAY_ERROR)
        talkAndStop(env)
        advanceTimeBy(OracleConfig.MOCK_01_LATENCY_MS + 50)
        runCurrent()
        assertEquals(OraclePhase.ERROR, env.controller.ui.value.phase)
        assertEquals(OracleConfig.MOCK_GATEWAY_ERROR, env.controller.ui.value.errorTitle)

        val empty = pairedReady(MockScenario.EMPTY_SPEECH)
        empty.mic.payload = PcmAudio.silentUtterance()
        talkAndStop(empty)
        runCurrent()
        assertEquals(OraclePhase.ERROR, empty.controller.ui.value.phase)
        assertEquals(OracleConfig.COPY_EMPTY, empty.controller.ui.value.errorTitle)
        assertEquals(0, empty.transport.sendUtteranceCount.get())
    }

    @Test
    fun muteKeepsTextAndSkipsPlayback() = controllerTest {
        val env = pairedReady(MockScenario.HAPPY_PATH)
        env.controller.onMuteToggle()
        runCurrent()
        talkAndStop(env)
        advanceTimeBy(OracleConfig.MOCK_01_LATENCY_MS + 50)
        runCurrent()
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
        assertEquals(0, env.speech.playCount)
        assertTrue(env.controller.ui.value.responseText.contains("meetings") || env.controller.ui.value.inlineText.contains("Muted"))
    }

    @Test
    fun cancelListeningDoesNotSend() = controllerTest {
        val env = pairedReady(MockScenario.HAPPY_PATH)
        env.controller.setMicPermissionGranted(true)
        env.controller.onPrimaryCta()
        runCurrent()
        assertEquals(OraclePhase.LISTENING, env.controller.ui.value.phase)
        env.controller.onLeftFlank()
        runCurrent()
        assertEquals(OraclePhase.READY, env.controller.ui.value.phase)
        assertEquals(0, env.transport.sendUtteranceCount.get())
        assertTrue(env.mic.abortCount >= 1)
    }

    @Test
    fun micDeniedGoesToError() = controllerTest {
        val env = pairedReady(MockScenario.HAPPY_PATH)
        env.controller.setMicPermissionGranted(false)
        env.controller.onPrimaryCta()
        runCurrent()
        assertEquals(OraclePhase.ERROR, env.controller.ui.value.phase)
        assertEquals(OracleConfig.COPY_MIC_DENIED, env.controller.ui.value.errorTitle)
        assertEquals(0, env.mic.startCount)
    }

    @Test
    fun backgroundReleasesMicAndPausesWork() = controllerTest {
        val env = pairedReady(MockScenario.HAPPY_PATH)
        env.controller.setMicPermissionGranted(true)
        env.controller.onPrimaryCta()
        runCurrent()
        env.controller.onBackground()
        runCurrent()
        assertFalse(env.mic.isCapturing)
        assertEquals(0, env.transport.sendUtteranceCount.get())
    }

    @Test
    fun volumeStepsByTenPercent() = controllerTest {
        val env = pairedReady(MockScenario.HAPPY_PATH)
        env.controller.onVolumeOpen()
        env.controller.onVolumeStep(OracleConfig.VOLUME_STEP_PERCENT)
        assertEquals(80, env.controller.ui.value.volumePercent)
        env.controller.onVolumeStep(-OracleConfig.VOLUME_STEP_PERCENT)
        assertEquals(70, env.controller.ui.value.volumePercent)
    }

    @Test
    fun reducedMotionForcesZeroFps() = controllerTest {
        val env = pairedReady(MockScenario.HAPPY_PATH)
        env.controller.setReducedMotion(true)
        env.controller.setMicPermissionGranted(true)
        env.controller.onPrimaryCta()
        runCurrent()
        assertEquals(OraclePhase.LISTENING, env.controller.ui.value.phase)
        assertEquals(0, env.controller.ui.value.orbFps)
    }

    @Test
    fun requestTrackerDiscardsTerminalIds() {
        val tracker = RequestTracker(capacity = 2)
        val a = tracker.mint()
        tracker.markTerminal(a)
        assertTrue(tracker.shouldDiscard(a))
        val b = tracker.mint()
        assertFalse(tracker.shouldDiscard(b))
    }

    @Test
    fun reconnectBackoffIsBounded() {
        assertEquals(6, OracleConfig.RECONNECT_MAX_ATTEMPTS)
        assertEquals(15_000L, OracleConfig.RECONNECT_BACKOFF_CAP_MS)
        assertTrue(OracleConfig.RECONNECT_BACKOFF_MS.contentEquals(longArrayOf(1000, 2000, 4000, 8000, 15000)))
    }

    private fun controllerTest(block: suspend TestScope.() -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            try {
                block()
            } finally {
                activeControllers.forEach { it.close() }
                activeControllers.clear()
            }
        }

    private suspend fun TestScope.pairedReady(
        scenario: MockScenario,
        timeoutMs: Long = OracleConfig.REQUEST_TIMEOUT_MS
    ): Env {
        val env = env(startPaired = true, scenario = scenario, timeoutMs = timeoutMs)
        env.store.save(
            PairingInfo("mock-test", OracleConfig.MOCK_BRIDGE_DISPLAY_NAME, true)
        )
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
        startPaired: Boolean,
        scenario: MockScenario = MockScenario.HAPPY_PATH,
        timeoutMs: Long = OracleConfig.REQUEST_TIMEOUT_MS
    ): Env {
        val transport = MockOracleTransport(
            scope = this,
            initialScenario = scenario,
            startPaired = startPaired,
            handshakeDelayMs = OracleConfig.MOCK_CONNECT_HANDSHAKE_MS
        )
        val store = InMemoryPairingStore()
        val mic = FakeMicCapture()
        val speech = FakeSpeechPlayer()
        val haptics = RecordingHapticPlayer()
        val volume = FakeVolumePort()
        val controller = OracleController(
            scope = this,
            transport = transport,
            pairingStore = store,
            mic = mic,
            speech = speech,
            haptics = haptics,
            volume = volume,
            requestTimeoutMs = timeoutMs
        )
        activeControllers += controller
        return Env(controller, transport, store, mic, speech, haptics)
    }

    private data class Env(
        val controller: OracleController,
        val transport: MockOracleTransport,
        val store: InMemoryPairingStore,
        val mic: FakeMicCapture,
        val speech: FakeSpeechPlayer,
        val haptics: RecordingHapticPlayer
    )
}
