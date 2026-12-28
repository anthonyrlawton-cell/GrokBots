package com.oracle.wear.bridge

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class WavFormat(
    val sampleRateHz: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val audioFormatTag: Int,
    val dataOffset: Int,
    val dataSize: Int,
    val totalBytes: Int
) {
    val frameCount: Int
        get() = if (channels <= 0 || bitsPerSample <= 0) 0 else dataSize / (channels * (bitsPerSample / 8).coerceAtLeast(1))

    val payloadFormat: String
        get() = BridgeLimits.replyFormatForRate(sampleRateHz)
}

sealed class WavParseResult {
    data class Ok(val format: WavFormat, val pcm: ByteArray) : WavParseResult() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Ok) return false
            return format == other.format && pcm.contentEquals(other.pcm)
        }

        override fun hashCode(): Int = 31 * format.hashCode() + pcm.contentHashCode()
    }

    data class Rejected(val reason: String) : WavParseResult()
}

/**
 * RIFF/WAVE encoder and chunk-walking parser. Does not assume a 44-byte header.
 */
object WavCodec {
    fun encodePcm16Mono(pcm16le: ByteArray, sampleRateHz: Int): ByteArray {
        require(pcm16le.size % 2 == 0) { "PCM16 payload must contain whole frames" }
        val dataSize = pcm16le.size
        val out = ByteArray(BridgeLimits.CANONICAL_WAV_HEADER_BYTES + dataSize)
        val buf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataSize)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(BridgeLimits.PCM_FORMAT_TAG.toShort())
        buf.putShort(BridgeLimits.CHANNELS_MONO.toShort())
        buf.putInt(sampleRateHz)
        buf.putInt(sampleRateHz * BridgeLimits.CHANNELS_MONO * BridgeLimits.BITS_PER_SAMPLE / 8)
        buf.putShort((BridgeLimits.CHANNELS_MONO * BridgeLimits.BITS_PER_SAMPLE / 8).toShort())
        buf.putShort(BridgeLimits.BITS_PER_SAMPLE.toShort())
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataSize)
        System.arraycopy(pcm16le, 0, out, BridgeLimits.CANONICAL_WAV_HEADER_BYTES, dataSize)
        return out
    }

    fun encodeUtteranceWav(pcm16le: ByteArray): ByteArray =
        encodePcm16Mono(pcm16le, BridgeLimits.SAMPLE_RATE_UTTERANCE_HZ)

    fun encodeReplyWav(pcm16le: ByteArray, sampleRateHz: Int = BridgeLimits.SAMPLE_RATE_REPLY_HZ): ByteArray =
        encodePcm16Mono(pcm16le, sampleRateHz)

    fun looksLikeWav(bytes: ByteArray): Boolean =
        bytes.size >= 12 &&
            ascii(bytes, 0, 4) == "RIFF" &&
            ascii(bytes, 8, 4) == "WAVE"

    fun parse(
        wav: ByteArray,
        allowedRates: Set<Int>,
        maxTotalBytes: Int,
        maxFrames: Int? = null
    ): WavParseResult {
        if (wav.size > maxTotalBytes) {
            return WavParseResult.Rejected("oversize")
        }
        if (wav.size < 12) {
            return WavParseResult.Rejected("truncated")
        }
        if (ascii(wav, 0, 4) != "RIFF" || ascii(wav, 8, 4) != "WAVE") {
            return WavParseResult.Rejected("not_riff_wave")
        }

        var offset = 12
        var formatTag: Int? = null
        var channels: Int? = null
        var sampleRate: Int? = null
        var bits: Int? = null
        var dataOffset: Int? = null
        var dataSize: Int? = null

        while (offset + 8 <= wav.size) {
            val chunkId = ascii(wav, offset, 4)
            val chunkSize = leInt(wav, offset + 4)
            if (chunkSize < 0) {
                return WavParseResult.Rejected("bad_chunk_size")
            }
            val chunkData = offset + 8
            val next = chunkData.toLong() + chunkSize.toLong() + (chunkSize and 1)
            if (chunkData > wav.size) {
                return WavParseResult.Rejected("truncated")
            }
            when (chunkId) {
                "fmt " -> {
                    if (chunkSize < 16 || chunkData + 16 > wav.size) {
                        return WavParseResult.Rejected("truncated_fmt")
                    }
                    formatTag = leShort(wav, chunkData)
                    channels = leShort(wav, chunkData + 2)
                    sampleRate = leInt(wav, chunkData + 4)
                    bits = leShort(wav, chunkData + 14)
                }
                "data" -> {
                    dataOffset = chunkData
                    dataSize = chunkSize
                    if (chunkData.toLong() + chunkSize.toLong() > wav.size.toLong()) {
                        return WavParseResult.Rejected("truncated_data")
                    }
                }
            }
            if (next > wav.size.toLong() && chunkId != "data") {
                // Non-data chunk claims more bytes than remain.
                if (chunkData.toLong() + chunkSize.toLong() > wav.size.toLong()) {
                    return WavParseResult.Rejected("truncated")
                }
            }
            offset = if (chunkSize == 0) {
                chunkData.coerceAtMost(wav.size)
            } else {
                next.toInt().coerceAtMost(wav.size)
            }
            if (chunkSize == 0 && offset <= chunkData - 8) {
                return WavParseResult.Rejected("zero_chunk_stall")
            }
        }

        if (formatTag == null || channels == null || sampleRate == null || bits == null) {
            return WavParseResult.Rejected("missing_fmt")
        }
        if (dataOffset == null || dataSize == null) {
            return WavParseResult.Rejected("missing_data")
        }
        if (formatTag != BridgeLimits.PCM_FORMAT_TAG) {
            return WavParseResult.Rejected("not_pcm")
        }
        if (channels != BridgeLimits.CHANNELS_MONO) {
            return WavParseResult.Rejected("not_mono")
        }
        if (bits != BridgeLimits.BITS_PER_SAMPLE) {
            return WavParseResult.Rejected("not_pcm16")
        }
        if (sampleRate !in allowedRates) {
            return WavParseResult.Rejected("unsupported_rate")
        }
        if (dataSize < 0 || dataOffset + dataSize > wav.size) {
            return WavParseResult.Rejected("data_beyond_buffer")
        }
        val frames = dataSize / 2
        if (maxFrames != null && frames > maxFrames) {
            return WavParseResult.Rejected("too_many_frames")
        }
        val pcm = wav.copyOfRange(dataOffset, dataOffset + dataSize)
        return WavParseResult.Ok(
            format = WavFormat(
                sampleRateHz = sampleRate,
                channels = channels,
                bitsPerSample = bits,
                audioFormatTag = formatTag,
                dataOffset = dataOffset,
                dataSize = dataSize,
                totalBytes = wav.size
            ),
            pcm = pcm
        )
    }

    fun parseUtterance(wav: ByteArray): WavParseResult = parse(
        wav = wav,
        allowedRates = setOf(BridgeLimits.SAMPLE_RATE_UTTERANCE_HZ),
        maxTotalBytes = BridgeLimits.MAX_UTTERANCE_BYTES,
        maxFrames = BridgeLimits.MAX_UTTERANCE_FRAMES
    )

    fun parseReply(wav: ByteArray): WavParseResult = parse(
        wav = wav,
        allowedRates = setOf(BridgeLimits.SAMPLE_RATE_UTTERANCE_HZ, BridgeLimits.SAMPLE_RATE_REPLY_HZ),
        maxTotalBytes = BridgeLimits.MAX_REPLY_BYTES
    )

    fun withExtraChunk(canonicalWav: ByteArray, chunkId: String, chunkPayload: ByteArray): ByteArray {
        require(chunkId.length == 4)
        val parsed = parse(
            canonicalWav,
            allowedRates = setOf(
                BridgeLimits.SAMPLE_RATE_UTTERANCE_HZ,
                BridgeLimits.SAMPLE_RATE_REPLY_HZ
            ),
            maxTotalBytes = Int.MAX_VALUE
        )
        val ok = parsed as? WavParseResult.Ok ?: error("canonical wav required")
        val pad = chunkPayload.size and 1
        val extra = 8 + chunkPayload.size + pad
        val fmtEnd = 12 + 8 + 16
        val out = ByteArray(canonicalWav.size + extra)
        System.arraycopy(canonicalWav, 0, out, 0, fmtEnd)
        var o = fmtEnd
        chunkId.toByteArray(Charsets.US_ASCII).copyInto(out, o)
        o += 4
        ByteBuffer.wrap(out, o, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(chunkPayload.size)
        o += 4
        chunkPayload.copyInto(out, o)
        o += chunkPayload.size + pad
        System.arraycopy(canonicalWav, fmtEnd, out, o, canonicalWav.size - fmtEnd)
        ByteBuffer.wrap(out, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(out.size - 8)
        check(ok.format.dataSize == canonicalWav.size - ok.format.dataOffset)
        return out
    }

    private fun ascii(bytes: ByteArray, offset: Int, length: Int): String {
        if (offset + length > bytes.size) return ""
        return String(bytes, offset, length, Charsets.US_ASCII)
    }

    private fun leInt(bytes: ByteArray, offset: Int): Int =
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int

    private fun leShort(bytes: ByteArray, offset: Int): Int =
        ByteBuffer.wrap(bytes, offset, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
}
