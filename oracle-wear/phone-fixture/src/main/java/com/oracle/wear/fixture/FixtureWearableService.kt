package com.oracle.wear.fixture

import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.oracle.wear.bridge.BridgeLimits
import com.oracle.wear.bridge.ChannelFraming
import com.oracle.wear.bridge.SyntheticPhoneFixture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Receives proposed Watch <-> Phone bridge traffic over MessageClient / ChannelClient.
 * Uses MessageClient and ChannelClient only. Never contacts a real PC.
 */
class FixtureWearableService : WearableListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var fixture: SyntheticPhoneFixture
    private lateinit var link: ServiceBridgeLink

    override fun onCreate() {
        super.onCreate()
        link = ServiceBridgeLink()
        fixture = SyntheticPhoneFixture(
            scope = scope,
            link = link,
            watchNodeId = ""
        )
        fixture.start()
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        fixture.authorizedWatchNodeId = messageEvent.sourceNodeId
        fixture.watchNodeId = messageEvent.sourceNodeId
        fixture.scenario = FixtureRuntime.scenario
        fixture.onMessage(messageEvent.sourceNodeId, messageEvent.path, messageEvent.data ?: ByteArray(0))
    }

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        scope.launch {
            try {
                val input = Wearable.getChannelClient(this@FixtureWearableService).getInputStream(channel).await()
                val framed = ChannelFraming.readFramed(input, BridgeLimits.MAX_UTTERANCE_BYTES)
                val encoded = ChannelFraming.encode(framed.metadata, framed.payload)
                fixture.watchNodeId = channel.nodeId
                fixture.authorizedWatchNodeId = channel.nodeId
                fixture.scenario = FixtureRuntime.scenario
                fixture.onChannel(channel.nodeId, channel.path, encoded)
            } catch (_: Throwable) {
                Wearable.getChannelClient(this@FixtureWearableService).close(channel)
            }
        }
    }

    override fun onDestroy() {
        fixture.stop()
        super.onDestroy()
    }

    private inner class ServiceBridgeLink : com.oracle.wear.bridge.BridgeLink {
        override val localNodeId: String = "phone-fixture"

        override suspend fun sendMessage(targetNodeId: String, path: String, payload: ByteArray) {
            if (targetNodeId.isBlank()) return
            Wearable.getMessageClient(this@FixtureWearableService)
                .sendMessage(targetNodeId, path, payload)
                .await()
        }

        override suspend fun sendChannel(targetNodeId: String, path: String, payload: ByteArray) {
            if (targetNodeId.isBlank()) return
            val client = Wearable.getChannelClient(this@FixtureWearableService)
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
