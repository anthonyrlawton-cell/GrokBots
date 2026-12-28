package com.oracle.wear.phonebridge.audio

import com.oracle.wear.bridge.BridgeLimits

/**
 * In-memory only utterance / reply buffers. Released as soon as a turn ends.
 * Never written to disk, cache, database, or persistent synchronized Wear OS items.
 */
class BoundedBuffers {
    @Volatile
    var utterance: ByteArray? = null
        private set

    @Volatile
    var reply: ByteArray? = null
        private set

    fun holdUtterance(bytes: ByteArray) {
        require(bytes.size <= BridgeLimits.MAX_UTTERANCE_BYTES)
        utterance = bytes
    }

    fun holdReply(bytes: ByteArray) {
        require(bytes.size <= BridgeLimits.MAX_REPLY_BYTES)
        reply = bytes
    }

    fun release() {
        utterance = null
        reply = null
    }
}
