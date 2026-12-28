package com.oracle.wear.bridge

import kotlin.math.PI
import kotlin.math.sin

object SyntheticAudio {
    const val TRANSCRIPT = "Check my schedule today"
    const val REPLY = "You have two meetings after 2 PM."
    const val SPEECH_ID = "synth-speech-0001"

    fun sinePcm(
        durationMs: Int,
        sampleRateHz: Int,
        freqHz: Double = 440.0,
        amplitude: Double = 0.28
    ): ByteArray {
        val samples = (sampleRateHz * durationMs) / 1000
        val out = ByteArray(samples * 2)
        for (n in 0 until samples) {
            val value = (sin(2.0 * PI * freqHz * n / sampleRateHz) * amplitude * 32767.0).toInt()
                .coerceIn(-32768, 32767)
            out[n * 2] = (value and 0xFF).toByte()
            out[n * 2 + 1] = ((value shr 8) and 0xFF).toByte()
        }
        return out
    }

    fun voicedUtterancePcm(durationMs: Int = 800): ByteArray =
        sinePcm(durationMs = durationMs, sampleRateHz = BridgeLimits.SAMPLE_RATE_UTTERANCE_HZ, freqHz = 220.0, amplitude = 0.35)

    fun silentUtterancePcm(durationMs: Int = 800): ByteArray {
        val samples = (BridgeLimits.SAMPLE_RATE_UTTERANCE_HZ * durationMs) / 1000
        return ByteArray(samples * 2)
    }

    fun replyWav24k(durationMs: Int = 400): ByteArray =
        WavCodec.encodeReplyWav(sinePcm(durationMs, BridgeLimits.SAMPLE_RATE_REPLY_HZ), BridgeLimits.SAMPLE_RATE_REPLY_HZ)

    fun replyWav16k(durationMs: Int = 400): ByteArray =
        WavCodec.encodeReplyWav(sinePcm(durationMs, BridgeLimits.SAMPLE_RATE_UTTERANCE_HZ), BridgeLimits.SAMPLE_RATE_UTTERANCE_HZ)

    fun utteranceWav(durationMs: Int = 800): ByteArray =
        WavCodec.encodeUtteranceWav(voicedUtterancePcm(durationMs))
}
