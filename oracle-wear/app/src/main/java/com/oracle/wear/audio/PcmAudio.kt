package com.oracle.wear.audio

import com.oracle.wear.config.OracleConfig
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

object PcmAudio {
    fun rms(pcm16le: ByteArray): Float {
        if (pcm16le.size < 2) return 0f
        var sum = 0.0
        var count = 0
        var i = 0
        while (i + 1 < pcm16le.size) {
            val sample = ((pcm16le[i + 1].toInt() shl 8) or (pcm16le[i].toInt() and 0xFF)).toShort()
            val n = sample / 32768.0
            sum += n * n
            count++
            i += 2
        }
        if (count == 0) return 0f
        return sqrt(sum / count).toFloat().coerceIn(0f, 1f)
    }

    fun isEmptyOrSilent(pcm16le: ByteArray): Boolean {
        if (pcm16le.size < OracleConfig.MIN_UTTERANCE_BYTES) return true
        return rms(pcm16le) < OracleConfig.SILENCE_RMS_THRESHOLD
    }

    fun sineTone(
        durationMs: Int = OracleConfig.MOCK_SPEECH_DURATION_MS,
        sampleRate: Int = OracleConfig.MIC_SAMPLE_RATE_HZ,
        freqHz: Double = 440.0,
        amplitude: Double = 0.28
    ): ByteArray {
        val samples = (sampleRate * durationMs) / 1000
        val out = ByteArray(samples * 2)
        for (n in 0 until samples) {
            val envelope = when {
                n < sampleRate / 20 -> n / (sampleRate / 20.0)
                n > samples - sampleRate / 20 -> (samples - n) / (sampleRate / 20.0)
                else -> 1.0
            }
            val value = (sin(2.0 * PI * freqHz * n / sampleRate) * amplitude * envelope * 32767.0).toInt()
                .coerceIn(-32768, 32767)
            out[n * 2] = (value and 0xFF).toByte()
            out[n * 2 + 1] = ((value shr 8) and 0xFF).toByte()
        }
        return out
    }

    fun voicedUtterance(durationMs: Int = 800): ByteArray = sineTone(durationMs = durationMs, freqHz = 220.0, amplitude = 0.35)

    fun silentUtterance(durationMs: Int = 800): ByteArray {
        val samples = (OracleConfig.MIC_SAMPLE_RATE_HZ * durationMs) / 1000
        return ByteArray(samples * 2)
    }
}
