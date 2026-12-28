package com.oracle.wear.bridge

import java.util.concurrent.CopyOnWriteArrayList

/**
 * In-process stand-in for Wear OS MessageClient + ChannelClient.
 * Used by unit tests and by the synthetic fixture harness. Not a live Data Layer.
 */
class InProcessBridge(
    val watchNodeId: String = "watch-node-1",
    val phoneNodeId: String = "phone-fixture-1",
    var connected: Boolean = true
) {
    private val watchListeners = CopyOnWriteArrayList<BridgeLink.Listener>()
    private val phoneListeners = CopyOnWriteArrayList<BridgeLink.Listener>()
    val droppedMessages = mutableListOf<String>()
    var messageCount: Int = 0
        private set
    var channelCount: Int = 0
        private set

    val watchLink: BridgeLink = Endpoint(watchNodeId, phoneListeners, watchListeners)
    val phoneLink: BridgeLink = Endpoint(phoneNodeId, watchListeners, phoneListeners)

    val directory: CapabilityDirectory = object : CapabilityDirectory {
        override suspend fun findCapableNodes(): List<CapableNode> {
            if (!connected) return emptyList()
            return listOf(
                CapableNode(
                    nodeId = phoneNodeId,
                    displayName = "Phone Bridge Fixture (Synthetic)",
                    isNearby = true
                )
            )
        }
    }

    fun injectMessage(fromNodeId: String, toWatch: Boolean, path: String, payload: ByteArray) {
        val listeners = if (toWatch) watchListeners else phoneListeners
        listeners.forEach { it.onMessage(fromNodeId, path, payload) }
    }

    fun injectChannel(fromNodeId: String, toWatch: Boolean, path: String, payload: ByteArray) {
        val listeners = if (toWatch) watchListeners else phoneListeners
        listeners.forEach { it.onChannel(fromNodeId, path, payload) }
    }

    private inner class Endpoint(
        override val localNodeId: String,
        private val remoteListeners: CopyOnWriteArrayList<BridgeLink.Listener>,
        private val localListeners: CopyOnWriteArrayList<BridgeLink.Listener>
    ) : BridgeLink {
        override suspend fun sendMessage(targetNodeId: String, path: String, payload: ByteArray) {
            messageCount++
            if (!connected) {
                droppedMessages += "message:$path"
                return
            }
            remoteListeners.forEach { it.onMessage(localNodeId, path, payload) }
        }

        override suspend fun sendChannel(targetNodeId: String, path: String, payload: ByteArray) {
            channelCount++
            if (!connected) {
                droppedMessages += "channel:$path"
                return
            }
            remoteListeners.forEach { it.onChannel(localNodeId, path, payload) }
        }

        override fun setListener(listener: BridgeLink.Listener?) {
            localListeners.clear()
            if (listener != null) localListeners += listener
        }
    }
}
