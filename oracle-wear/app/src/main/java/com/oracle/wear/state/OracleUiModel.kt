package com.oracle.wear.state

import com.oracle.wear.config.OracleConfig
import com.oracle.wear.transport.MockScenario
import com.oracle.wear.transport.PairingInfo

enum class OraclePhase {
    DISCONNECTED,
    CONNECTING,
    READY,
    LISTENING,
    THINKING,
    SPEAKING,
    ERROR
}

enum class OracleScreen {
    PRIMARY,
    READER,
    BRIDGE,
    PAIR_CONFIRM,
    UNPAIR_CONFIRM
}

data class OracleUiModel(
    val phase: OraclePhase = OraclePhase.DISCONNECTED,
    val screen: OracleScreen = OracleScreen.PRIMARY,
    val paired: Boolean = false,
    val muted: Boolean = false,
    val volumePercent: Int = 70,
    val volumeOverlayVisible: Boolean = false,
    val transcript: String = "",
    val responseText: String = "",
    val inlineText: String = OracleConfig.COPY_TAP_PROMPT,
    val errorTitle: String? = null,
    val errorSubLabel: String? = null,
    val reconnectedWhileError: Boolean = false,
    val lastLatencyMs: Long? = null,
    val micRms: Float = 0f,
    val playbackEnvelope: Float = 0f,
    val pairingInfo: PairingInfo? = null,
    val transportLabel: String = OracleConfig.MOCK_BRIDGE_DISPLAY_NAME,
    val connectionLabel: String = "Unpaired",
    val liveAnnouncement: String = "ORACLE offline",
    val liveAssertive: Boolean = true,
    val mockScenario: MockScenario = MockScenario.HAPPY_PATH,
    val isSimulatedTransport: Boolean = true,
    val ambient: Boolean = false,
    val reducedMotion: Boolean = false,
    val lastUtteranceAvailable: Boolean = false,
    val retryGoesToListening: Boolean = false,
    val foreground: Boolean = true,
    val autoReconnectPaused: Boolean = false,
    val reconnectAttempt: Int = 0,
    val activeRequestId: String? = null,
    val sendUtteranceCount: Int = 0,
    val staleResponsesDropped: Int = 0,
    val listenFrames: Int = 0,
    val listenProgress: Float = 0f,
    val listenWarn: Boolean = false,
    val listenCountdownSec: Int? = null,
    val requiresBridgeCta: Boolean = false,
    val readyCue: String? = null,
    val fixtureScenarioId: String? = null
) {
    val pillLabel: String
        get() = when (phase) {
            OraclePhase.DISCONNECTED -> "OFFLINE"
            OraclePhase.CONNECTING -> "CONNECTING"
            OraclePhase.READY -> "READY"
            OraclePhase.LISTENING -> "LISTENING"
            OraclePhase.THINKING -> "THINKING"
            OraclePhase.SPEAKING -> "SPEAKING"
            OraclePhase.ERROR -> "ERROR"
        }

    val primaryCta: String
        get() = when (phase) {
            OraclePhase.DISCONNECTED -> if (paired) "Connect" else "Pair Bridge"
            OraclePhase.CONNECTING -> "Cancel"
            OraclePhase.READY -> "Tap to Talk"
            OraclePhase.LISTENING -> "Stop"
            OraclePhase.THINKING -> "Cancel"
            OraclePhase.SPEAKING -> "Stop Speech"
            OraclePhase.ERROR -> when {
                !paired -> "Pair Bridge"
                requiresBridgeCta -> "Bridge"
                connectionLabel != "Connected" && !reconnectedWhileError -> "Connect"
                retryGoesToListening -> "Tap to Talk"
                lastUtteranceAvailable && (connectionLabel == "Connected" || reconnectedWhileError) -> "Retry"
                else -> "Tap to Talk"
            }
        }

    val leftFlankIsCancel: Boolean get() = phase == OraclePhase.LISTENING
    val leftFlankIsBridge: Boolean
        get() = phase == OraclePhase.ERROR || phase == OraclePhase.DISCONNECTED

    val orbFps: Int
        get() {
            if (reducedMotion || ambient) return OracleConfig.FPS_STATIC
            return when (phase) {
                OraclePhase.DISCONNECTED, OraclePhase.READY, OraclePhase.ERROR -> OracleConfig.FPS_STATIC
                OraclePhase.CONNECTING -> OracleConfig.FPS_CONNECTING
                OraclePhase.THINKING -> OracleConfig.FPS_THINKING
                OraclePhase.LISTENING -> OracleConfig.FPS_LISTENING
                OraclePhase.SPEAKING -> if (muted) OracleConfig.FPS_STATIC else OracleConfig.FPS_SPEAKING
            }
        }
}
