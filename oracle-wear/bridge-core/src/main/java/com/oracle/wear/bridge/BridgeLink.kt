package com.oracle.wear.bridge

/**
 * Transport-neutral Watch <-> Phone link. Production wiring uses MessageClient / ChannelClient.
 * Tests use [InProcessBridge]. Persistent synchronized items are intentionally absent.
 */
interface BridgeLink {
    val localNodeId: String

    suspend fun sendMessage(targetNodeId: String, path: String, payload: ByteArray)

    suspend fun sendChannel(targetNodeId: String, path: String, payload: ByteArray)

    fun setListener(listener: Listener?)

    interface Listener {
        fun onMessage(senderNodeId: String, path: String, payload: ByteArray)
        fun onChannel(senderNodeId: String, path: String, payload: ByteArray)
    }
}

data class CapableNode(
    val nodeId: String,
    val displayName: String,
    val isNearby: Boolean = false
)

interface CapabilityDirectory {
    suspend fun findCapableNodes(): List<CapableNode>
}
