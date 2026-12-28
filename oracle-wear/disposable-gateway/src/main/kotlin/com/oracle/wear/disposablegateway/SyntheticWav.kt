package com.oracle.wear.disposablegateway

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

object SyntheticWav {
    const val TRANSCRIPT = "synthetic question"
    const val REPLY = "Synthetic reply."
    const val BRAIN = "synthetic-brain"
    const val VOICE = "synthetic-voice"

    fun encodePcm16Mono(pcm: ByteArray, sampleRateHz: Int): ByteArray {
        val out = ByteArray(44 + pcm.size)
        val buf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + pcm.size)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1)
        buf.putShort(1)
        buf.putInt(sampleRateHz)
        buf.putInt(sampleRateHz * 2)
        buf.putShort(2)
        buf.putShort(16)
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(pcm.size)
        System.arraycopy(pcm, 0, out, 44, pcm.size)
        return out
    }

    fun sinePcm(durationMs: Int, sampleRateHz: Int, freqHz: Double = 440.0): ByteArray {
        val samples = sampleRateHz * durationMs / 1000
        val out = ByteArray(samples * 2)
        for (n in 0 until samples) {
            val value = (sin(2.0 * PI * freqHz * n / sampleRateHz) * 0.28 * 32767.0).toInt()
                .coerceIn(-32768, 32767)
            out[n * 2] = (value and 0xFF).toByte()
            out[n * 2 + 1] = ((value shr 8) and 0xFF).toByte()
        }
        return out
    }

    fun reply24k(): ByteArray = encodePcm16Mono(sinePcm(2_000, 24_000), 24_000)

    fun replyWrongRate(): ByteArray = encodePcm16Mono(sinePcm(200, 22_050), 22_050)

    fun utterance16k(durationMs: Int = 800): ByteArray =
        encodePcm16Mono(sinePcm(durationMs, 16_000, 220.0), 16_000)

    fun utterance12s(): ByteArray = encodePcm16Mono(ByteArray(192_000 * 2).also { pcm ->
        val voiced = sinePcm(12_000, 16_000, 220.0)
        System.arraycopy(voiced, 0, pcm, 0, voiced.size.coerceAtMost(pcm.size))
    }, 16_000)

    fun parseUtterance(wav: ByteArray): String? {
        if (wav.size > 385_000) return "oversize"
        if (wav.size < 44) return "truncated"
        if (String(wav, 0, 4, Charsets.US_ASCII) != "RIFF") return "not_riff"
        if (String(wav, 8, 4, Charsets.US_ASCII) != "WAVE") return "not_wave"
        val buf = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        val format = buf.getShort(20).toInt() and 0xFFFF
        val channels = buf.getShort(22).toInt() and 0xFFFF
        val rate = buf.getInt(24)
        val bits = buf.getShort(34).toInt() and 0xFFFF
        if (format != 1 || channels != 1 || rate != 16_000 || bits != 16) return "bad_format"
        val dataSize = buf.getInt(40)
        if (dataSize < 0 || 44 + dataSize > wav.size) return "truncated_data"
        val frames = dataSize / 2
        if (frames > 192_000) return "too_many_frames"
        return null
    }
}
