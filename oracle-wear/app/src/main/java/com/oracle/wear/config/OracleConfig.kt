package com.oracle.wear.config

import com.oracle.wear.bridge.BridgeLimits
import com.oracle.wear.bridge.StageTimeouts

/**
 * Single module for every (proposal) default from Design Spec v1.0 and Milestone 2A.
 * Confirmed v0.5 limits are copied from [BridgeLimits] and are not rounded.
 */
object OracleConfig {
    const val MIN_SDK = 30
    const val TARGET_SDK = 35
    const val COMPILE_SDK = 35

    const val ROUND_BASELINE_DP = 192
    const val ROUND_LARGE_DP = 226
    const val MIN_TOUCH_TARGET_DP = 48
    const val FLANK_VISUAL_DP = 34
    const val PRIMARY_CTA_HEIGHT_DP = 48
    const val PRIMARY_CTA_MIN_WIDTH_DP = 108
    const val PRIMARY_CTA_MAX_WIDTH_DP = 124
    const val ORB_IDLE_DIAMETER_DP = 52
    const val ORB_MAX_DIAMETER_DP = 64
    const val STATUS_PILL_MAX_WIDTH_DP = 96
    const val STATUS_PILL_TOUCH_HEIGHT_DP = 48

    const val CONNECT_TIMEOUT_MS = 8_000L
    const val REQUEST_TIMEOUT_MS = 15_000L
    const val REQUEST_TIMEOUT_TEST_MS = 2_000L
    const val MAX_UTTERANCE_MS = BridgeLimits.MAX_UTTERANCE_MS
    const val MAX_UTTERANCE_FRAMES = BridgeLimits.MAX_UTTERANCE_FRAMES
    const val MAX_UTTERANCE_BYTES = BridgeLimits.MAX_UTTERANCE_BYTES
    const val MAX_REPLY_BYTES = BridgeLimits.MAX_REPLY_BYTES
    const val LISTEN_WARN_REMAINING_MS = 3_000L
    const val TERMINAL_REQUEST_BUFFER = 50
    const val VOLUME_STEP_PERCENT = 10
    const val VOLUME_OVERLAY_DISMISS_MS = 3_000L
    const val STOP_SPEECH_HALT_BUDGET_MS = 100L
    const val MIC_RELEASE_BUDGET_MS = 100L
    const val READY_SETTLE_MS = 300L
    const val ERROR_PULSE_MS = 250L
    const val RMS_SAMPLE_MS = 50L
    const val MIC_SAMPLE_RATE_HZ = BridgeLimits.SAMPLE_RATE_UTTERANCE_HZ
    const val REPLY_SAMPLE_RATE_HZ = BridgeLimits.SAMPLE_RATE_REPLY_HZ
    const val SILENCE_RMS_THRESHOLD = 0.012f
    const val MIN_UTTERANCE_BYTES = 1_600

    val STAGE_TIMEOUTS_LIVE = StageTimeouts.LIVE
    val STAGE_TIMEOUTS_TEST = StageTimeouts.TEST

    val RECONNECT_BACKOFF_MS = longArrayOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L)
    const val RECONNECT_BACKOFF_CAP_MS = 15_000L
    const val RECONNECT_MAX_ATTEMPTS = 6

    const val FPS_STATIC = 0
    const val FPS_CONNECTING = 24
    const val FPS_THINKING = 24
    const val FPS_LISTENING = 30
    const val FPS_SPEAKING = 30

    const val MOCK_01_LATENCY_MS = 400L
    const val MOCK_02_LATENCY_MS = 1_500L
    const val MOCK_03_THINKING_HOLD_MS = 4_000L
    const val MOCK_03_SPEAKING_HOLD_MS = 5_000L
    const val MOCK_04_DROP_AFTER_MS = 500L
    const val MOCK_04_RECONNECT_AFTER_MS = 1_500L
    const val MOCK_SPEECH_DURATION_MS = 1_200
    const val MOCK_CONNECT_HANDSHAKE_MS = 120L

    const val HAPTIC_LISTEN_START_MS = 25L
    const val HAPTIC_LISTEN_START_AMP = 180
    const val HAPTIC_SEND_MS = 15L
    const val HAPTIC_SEND_AMP = 110
    const val HAPTIC_SPEAK_START_MS = 20L
    const val HAPTIC_SPEAK_START_AMP = 90
    val HAPTIC_CANCEL_TIMINGS = longArrayOf(0, 20, 45, 20)
    val HAPTIC_CANCEL_AMPS = intArrayOf(0, 170, 0, 130)
    val HAPTIC_ERROR_TIMINGS = longArrayOf(0, 40, 50, 40)
    val HAPTIC_ERROR_AMPS = intArrayOf(0, 210, 0, 180)
    const val HAPTIC_PAIR_MS = 35L
    const val HAPTIC_PAIR_AMP = 200
    const val HAPTIC_LIGHT_MS = 18L
    const val HAPTIC_LIGHT_AMP = 120
    const val HAPTIC_READY_MS = 12L
    const val HAPTIC_READY_AMP = 80
    const val HAPTIC_DISCONNECT_MS = 22L
    const val HAPTIC_DISCONNECT_AMP = 100

    const val ACTIVE_RAM_BUDGET_MB = 65
    const val IDLE_RAM_BUDGET_MB = 35
    const val APK_SIZE_BUDGET_MB = 12
    const val COLD_START_BUDGET_MS = 1_500L

    const val PREFS_NAME = "oracle_wear_pairing"
    const val PREF_PAIRING_ID = "pairingId"
    const val PREF_BRIDGE_DISPLAY_NAME = "bridgeDisplayName"
    const val PREF_IS_SIMULATED = "isSimulated"
    const val PREF_AUTHORIZED_NODE_ID = "authorizedNodeId"
    const val PREF_TRANSPORT_KIND = "transportKind"
    const val PREF_MUTED = "muted"
    const val PREF_VOLUME = "volumePercent"

    const val MOCK_BRIDGE_DISPLAY_NAME = "Mock Gateway (Simulated)"
    const val BRIDGE_FIXTURE_DISPLAY_NAME = "Phone Bridge Fixture (Synthetic)"
    const val BRIDGE_FIXTURE_COPY = "Phone Bridge Fixture (Synthetic) — test data only"
    const val BRIDGE_DISPOSABLE_DISPLAY_NAME = "Phone Bridge (Disposable Gateway Test)"
    const val BRIDGE_DISPOSABLE_COPY = "Phone Bridge (Disposable Gateway Test) — synthetic data only"
    const val MOCK_TRANSCRIPT = "Check my schedule today"
    const val MOCK_RESPONSE = "You have two meetings after 2 PM."
    const val MOCK_GATEWAY_ERROR = "ORACLE laptop unavailable"

    const val COPY_NOT_RESENT = "Not resent automatically"
    const val COPY_CONNECTION_LOST = "Connection lost"
    const val COPY_TIMEOUT = "Request timed out"
    const val COPY_EMPTY = "Didn't catch that — tap to try again"
    const val COPY_MIC_DENIED = "Microphone permission required"
    const val COPY_MIC_FORMAT = "Microphone format unavailable"
    const val COPY_RECONNECTED_RETRY = "Reconnected — Tap Retry"
    const val COPY_MUTED_TEXT = "Muted — text shown"
    const val COPY_TAP_PROMPT = "Tap to talk to ORACLE"
    const val COPY_LISTENING = "Listening..."
    const val COPY_SENDING = "Sending..."
    const val COPY_THINKING = "Thinking..."
    const val COPY_TAP_TO_READ = "Tap to read"
    const val COPY_401 = "ORACLE session expired — re-authorize on phone"
    const val COPY_409_EPOCH = "Session updated — tap Retry to start fresh"
    const val COPY_409_CONFLICT = "Request conflict — not resent"
    const val COPY_429 = "ORACLE is busy — try again in a moment"
    const val COPY_INVALID_INPUT = "ORACLE couldn't accept that input"
    const val COPY_PROCESSING_FAILURE = "ORACLE couldn't finish that"
    const val COPY_UNEXPECTED_ERROR = "ORACLE returned an unexpected error"
    const val COPY_TRANSCRIBE_TIMEOUT = "Transcription timed out — Not resent automatically"
    const val COPY_CHAT_TIMEOUT = "ORACLE timed out — Not resent automatically"
    const val COPY_VOICE_TIMEOUT = "Voice timed out — text shown"
    const val COPY_VOICE_UNAVAILABLE = "Voice unavailable — text shown"
    const val COPY_TEXT_ONLY = "Text only"
    const val COPY_TOO_LONG = "That was too long for ORACLE"
    const val COPY_BRIDGE_VERSION = "Bridge version mismatch"
    const val COPY_UNAUTHORIZED_PHONE = "This phone isn't authorized"
    const val COPY_GATEWAY_VERSION = "ORACLE gateway version mismatch"
    const val COPY_SESSION_UNAVAILABLE = "ORACLE session unavailable"
    const val COPY_TLS_FAILED = "Secure connection to ORACLE failed"
}
