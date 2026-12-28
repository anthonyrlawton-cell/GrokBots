package com.oracle.wear.fixture

import android.app.Activity
import android.os.Bundle
import com.oracle.wear.bridge.StageTimeouts
import com.oracle.wear.phonebridge.PhoneBridgeHost
import com.oracle.wear.phonebridge.gateway.GatewayConfig
import com.oracle.wear.phonebridge.gateway.PinKind

/**
 * Debug-only configuration hook. exported=false. Never logs the auth value.
 */
class FixtureGatewayHookActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyFromIntent()
        finish()
    }

    private fun applyFromIntent() {
        val url = intent.getStringExtra(EXTRA_URL) ?: return
        val pin = intent.getStringExtra(EXTRA_PIN) ?: return
        val header = intent.getStringExtra(EXTRA_AUTH_HEADER) ?: "Authorization"
        val value = intent.getStringExtra(EXTRA_AUTH_VALUE) ?: return
        val timeouts = StageTimeouts(
            transcribeMs = intent.getLongExtra(EXTRA_TRANSCRIBE_MS, StageTimeouts.LIVE.transcribeMs),
            chatMs = intent.getLongExtra(EXTRA_CHAT_MS, StageTimeouts.LIVE.chatMs),
            speakMs = intent.getLongExtra(EXTRA_SPEAK_MS, StageTimeouts.LIVE.speakMs)
        )
        val config = GatewayConfig(
            baseUrl = url,
            pin = pin,
            pinKind = PinKind.LEAF_SHA256,
            authHeaderName = header,
            authHeaderValue = value,
            timeouts = timeouts
        )
        PhoneBridgeHost.config = config
        PhoneBridgeHost.runtime?.configure(config)
        FixtureRuntime.mode = FixtureMode.M2B_DISPOSABLE
    }

    companion object {
        const val EXTRA_URL = "oracleGatewayUrl"
        const val EXTRA_PIN = "oraclePinSha256"
        const val EXTRA_AUTH_HEADER = "oracleAuthHeader"
        const val EXTRA_AUTH_VALUE = "oracleAuthValue"
        const val EXTRA_TRANSCRIBE_MS = "oracleTranscribeTimeoutMs"
        const val EXTRA_CHAT_MS = "oracleChatTimeoutMs"
        const val EXTRA_SPEAK_MS = "oracleSpeakTimeoutMs"
    }
}
