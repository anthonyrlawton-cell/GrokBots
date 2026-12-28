package com.oracle.wear.phonebridge

import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.oracle.wear.bridge.BridgeLimits
import com.oracle.wear.bridge.ChannelFraming
import com.oracle.wear.phonebridge.gateway.GatewayConfig
import com.oracle.wear.phonebridge.gateway.GatewayConfigProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Receives Watch <-> Phone bridge traffic. Host apps inject [GatewayConfig] at runtime.
 * This library has no applicationId and no signing config.
 */
open class PhoneBridgeWearableService : WearableListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var runtime: PhoneBridgeRuntime
    private lateinit var link: ServiceBridgeLink

    override fun onCreate() {
        super.onCreate()
        link = ServiceBridgeLink()
        runtime = PhoneBridgeRuntime(
            scope = scope,
            link = link,
            configProvider = GatewayConfigProvider { PhoneBridgeHost.config }
        )
        runtime.start()
        PhoneBridgeHost.runtime = runtime
        PhoneBridgeHost.config?.let { runtime.configure(it) }
        PhoneBridgeHost.authorizedWatchNodeId?.let { runtime.authorizeWatch(it) }
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        runtime.onMessage(messageEvent.sourceNodeId, messageEvent.path, messageEvent.data ?: ByteArray(0))
    }

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        scope.launch {
            try {
                val input = Wearable.getChannelClient(this@PhoneBridgeWearableService).getInputStream(channel).await()
                val framed = ChannelFraming.readFramed(input, BridgeLimits.MAX_UTTERANCE_BYTES)
                val encoded = ChannelFraming.encode(framed.metadata, framed.payload)
                runtime.onChannel(channel.nodeId, channel.path, encoded)
            } catch (_: Throwable) {
                Wearable.getChannelClient(this@PhoneBridgeWearableService).close(channel)
            }
        }
    }

    override fun onDestroy() {
        runtime.stop()
        super.onDestroy()
    }

    private inner class ServiceBridgeLink : com.oracle.wear.bridge.BridgeLink {
        override val localNodeId: String = "phone-bridge"

        override suspend fun sendMessage(targetNodeId: String, path: String, payload: ByteArray) {
            if (targetNodeId.isBlank()) return
            Wearable.getMessageClient(this@PhoneBridgeWearableService)
                .sendMessage(targetNodeId, path, payload)
                .await()
        }

        override suspend fun sendChannel(targetNodeId: String, path: String, payload: ByteArray) {
            if (targetNodeId.isBlank()) return
            val client = Wearable.getChannelClient(this@PhoneBridgeWearableService)
            val channel = client.openChannel(targetNodeId, path).await()
            client.getOutputStream(channel).await().use { out ->
                out.write(payload)
                out.flush()
            }
            client.close(channel).await()
        }

        override fun setListener(listener: com.oracle.wear.bridge.BridgeLink.Listener?) = Unit
    }
}

object PhoneBridgeHost {
    @Volatile
    var config: GatewayConfig? = null

    @Volatile
    var authorizedWatchNodeId: String? = null

    @Volatile
    var runtime: PhoneBridgeRuntime? = null
}
