package com.oracle.wear.bridge

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class FramedChannel(
    val metadata: BridgeEnvelope,
    val payload: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FramedChannel) return false
        return metadata == other.metadata && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int = 31 * metadata.hashCode() + payload.contentHashCode()
}

class ChannelCapExceeded(val cap: Int, val received: Int) : Exception("channel exceeded cap $cap after $received bytes")

object ChannelFraming {
    fun encode(metadata: BridgeEnvelope, payload: ByteArray): ByteArray {
        val meta = metadata.toJsonBytes()
        require(meta.size <= BridgeLimits.CHANNEL_METADATA_MAX_BYTES) { "metadata too large" }
        val out = ByteArray(4 + meta.size + payload.size)
        ByteBuffer.wrap(out, 0, 4).order(ByteOrder.BIG_ENDIAN).putInt(meta.size)
        System.arraycopy(meta, 0, out, 4, meta.size)
        System.arraycopy(payload, 0, out, 4 + meta.size, payload.size)
        return out
    }

    fun decode(bytes: ByteArray, payloadCap: Int): FramedChannel {
        if (bytes.size < 4) error("truncated channel")
        val n = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.BIG_ENDIAN).int
        if (n < 0 || n > BridgeLimits.CHANNEL_METADATA_MAX_BYTES) error("bad metadata length")
        if (bytes.size < 4 + n) error("truncated metadata")
        val metaBytes = bytes.copyOfRange(4, 4 + n)
        val envelope = BridgeEnvelope.fromJson(metaBytes) ?: error("bad metadata json")
        val payload = bytes.copyOfRange(4 + n, bytes.size)
        if (payload.size > payloadCap) throw ChannelCapExceeded(payloadCap, payload.size)
        return FramedChannel(envelope, payload)
    }

    /**
     * Reads a framed channel while counting payload bytes and aborting as soon as [payloadCap] is passed.
     * Does not buffer the whole stream before applying the cap.
     */
    fun readFramed(input: InputStream, payloadCap: Int, onBytes: (Int) -> Unit = {}): FramedChannel {
        val header = readExact(input, 4)
        val n = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN).int
        if (n < 0 || n > BridgeLimits.CHANNEL_METADATA_MAX_BYTES) error("bad metadata length")
        val metaBytes = readExact(input, n)
        val envelope = BridgeEnvelope.fromJson(metaBytes) ?: error("bad metadata json")
        val payload = readBounded(input, payloadCap, onBytes)
        return FramedChannel(envelope, payload)
    }

    fun readBounded(input: InputStream, cap: Int, onBytes: (Int) -> Unit = {}): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8_192)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read < 0) break
            total += read
            onBytes(total)
            if (total > cap) {
                throw ChannelCapExceeded(cap, total)
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun readExact(input: InputStream, count: Int): ByteArray {
        val out = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(out, offset, count - offset)
            if (read < 0) error("truncated channel")
            offset += read
        }
        return out
    }
}
