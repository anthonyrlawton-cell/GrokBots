package com.oracle.wear.bridge

import android.content.Context
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await
import java.io.ByteArrayOutputStream

/**
 * Wear OS Data Layer wiring for MessageClient + ChannelClient + CapabilityClient.
 * Persistent synchronized items are intentionally unused.
 */
class WearOsBridgeLink(
    context: Context,
    override val localNodeId: String
) : BridgeLink {
    private val app = context.applicationContext
    private val messageClient: MessageClient = Wearable.getMessageClient(app)
    private val channelClient: ChannelClient = Wearable.getChannelClient(app)
    private var listener: BridgeLink.Listener? = null

    private val messageListener = MessageClient.OnMessageReceivedListener { event: MessageEvent ->
        listener?.onMessage(event.sourceNodeId, event.path, event.data ?: ByteArray(0))
    }

    private val channelCallback = object : ChannelClient.ChannelCallback() {
        override fun onChannelOpened(channel: ChannelClient.Channel) {
            val current = listener ?: return
            channelClient.getInputStream(channel).addOnSuccessListener { input ->
                Thread {
                    try {
                        val cap = if (channel.path.startsWith(BridgeLimits.PATH_REPLY_PREFIX)) {
                            BridgeLimits.MAX_REPLY_BYTES + BridgeLimits.CHANNEL_METADATA_MAX_BYTES + 4
                        } else {
                            BridgeLimits.MAX_UTTERANCE_BYTES + BridgeLimits.CHANNEL_METADATA_MAX_BYTES + 4
                        }
                        val payloadCap = if (channel.path.startsWith(BridgeLimits.PATH_REPLY_PREFIX)) {
                            BridgeLimits.MAX_REPLY_BYTES
                        } else {
                            BridgeLimits.MAX_UTTERANCE_BYTES
                        }
                        val framed = ChannelFraming.readFramed(input, payloadCap)
                        val encoded = ChannelFraming.encode(framed.metadata, framed.payload)
                        if (encoded.size > cap) {
                            channelClient.close(channel)
                            return@Thread
                        }
                        current.onChannel(channel.nodeId, channel.path, encoded)
                    } catch (_: ChannelCapExceeded) {
                        channelClient.close(channel)
                    } catch (_: Throwable) {
                        channelClient.close(channel)
                    } finally {
                        try {
                            input.close()
                        } catch (_: Throwable) {
                        }
                    }
                }.start()
            }
        }
    }

    fun startListening() {
        messageClient.addListener(messageListener)
        channelClient.registerChannelCallback(channelCallback)
    }

    fun stopListening() {
        messageClient.removeListener(messageListener)
        channelClient.unregisterChannelCallback(channelCallback)
    }

    override suspend fun sendMessage(targetNodeId: String, path: String, payload: ByteArray) {
        messageClient.sendMessage(targetNodeId, path, payload).await()
    }

    override suspend fun sendChannel(targetNodeId: String, path: String, payload: ByteArray) {
        val channel = channelClient.openChannel(targetNodeId, path).await()
        channelClient.getOutputStream(channel).await().use { out ->
            out.write(payload)
            out.flush()
        }
        channelClient.close(channel).await()
    }

    override fun setListener(listener: BridgeLink.Listener?) {
        this.listener = listener
    }
}

class WearOsCapabilityDirectory(
    context: Context
) : CapabilityDirectory {
    private val client = Wearable.getCapabilityClient(context.applicationContext)

    override suspend fun findCapableNodes(): List<CapableNode> {
        val info = client.getCapability(BridgeLimits.CAPABILITY, com.google.android.gms.wearable.CapabilityClient.FILTER_REACHABLE).await()
        return info.nodes.map { node ->
            CapableNode(
                nodeId = node.id,
                displayName = node.displayName ?: "Phone Bridge Fixture (Synthetic)",
                isNearby = node.isNearby
            )
        }
    }
}

class LocalNodeIdProvider(context: Context) {
    private val client = Wearable.getNodeClient(context.applicationContext)
    suspend fun localNodeId(): String = client.localNode.await().id
}
