package com.oracle.wear.bridge

import kotlin.math.abs
import kotlin.math.sqrt

data class UtteranceMetrics(
    val frames: Int,
    val durationMs: Int,
    val rms: Double,
    val peak: Int
)

object UtteranceGuard {
    fun metrics(pcm16le: ByteArray): UtteranceMetrics {
        val frames = pcm16le.size / 2
        var sumSq = 0.0
        var peak = 0
        var i = 0
        while (i + 1 < pcm16le.size) {
            val sample = ((pcm16le[i + 1].toInt() shl 8) or (pcm16le[i].toInt() and 0xFF)).toShort().toInt()
            val mag = abs(sample)
            if (mag > peak) peak = mag
            sumSq += sample.toDouble() * sample.toDouble()
            i += 2
        }
        val rms = if (frames == 0) 0.0 else sqrt(sumSq / frames)
        val durationMs = ((frames * 1000L) / BridgeLimits.SAMPLE_RATE_UTTERANCE_HZ).toInt()
        return UtteranceMetrics(frames, durationMs, rms, peak)
    }

    fun rejectReason(pcm16le: ByteArray): String? {
        if (pcm16le.size > BridgeLimits.MAX_UTTERANCE_PCM_BYTES) return "too_many_frames"
        val m = metrics(pcm16le)
        if (m.frames > BridgeLimits.MAX_UTTERANCE_FRAMES) return "too_many_frames"
        if (m.frames < BridgeLimits.SILENCE_MIN_FRAMES || m.durationMs < BridgeLimits.SILENCE_MIN_MS) {
            return "too_short"
        }
        if (m.rms < BridgeLimits.SILENCE_RMS_MIN) return "rms_low"
        if (m.peak < BridgeLimits.SILENCE_PEAK_MIN) return "peak_low"
        return null
    }

    fun isRejected(pcm16le: ByteArray): Boolean = rejectReason(pcm16le) != null

    fun capPcm(pcm16le: ByteArray): ByteArray {
        val maxBytes = BridgeLimits.MAX_UTTERANCE_PCM_BYTES
        return if (pcm16le.size <= maxBytes) pcm16le else pcm16le.copyOf(maxBytes)
    }
}
