package com.oracle.wear.fixture

import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.oracle.wear.bridge.BridgeLimits
import com.oracle.wear.bridge.ChannelFraming
import com.oracle.wear.bridge.SyntheticPhoneFixture
import com.oracle.wear.phonebridge.PhoneBridgeHost
import com.oracle.wear.phonebridge.PhoneBridgeRuntime
import com.oracle.wear.phonebridge.gateway.GatewayConfigProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Debug wrapper. M2A simulated mode keeps [SyntheticPhoneFixture].
 * M2B mode delegates to the reviewable [PhoneBridgeRuntime].
 */
class FixtureWearableService : WearableListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var fixture: SyntheticPhoneFixture
    private lateinit var fixtureLink: ServiceBridgeLink
    private lateinit var runtime: PhoneBridgeRuntime
    private lateinit var runtimeLink: ServiceBridgeLink

    override fun onCreate() {
        super.onCreate()
        fixtureLink = ServiceBridgeLink()
        runtimeLink = ServiceBridgeLink()
        fixture = SyntheticPhoneFixture(
            scope = scope,
            link = fixtureLink,
            watchNodeId = ""
        )
        fixture.start()
        runtime = PhoneBridgeRuntime(
            scope = scope,
            link = runtimeLink,
            configProvider = GatewayConfigProvider { PhoneBridgeHost.config }
        )
        runtime.start()
        PhoneBridgeHost.runtime = runtime
        PhoneBridgeHost.config?.let { runtime.configure(it) }
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        FixtureRuntime.pendingWatchNodeId = messageEvent.sourceNodeId
        if (FixtureRuntime.mode == FixtureMode.M2B_DISPOSABLE) {
            val authorized = FixtureRuntime.authorizedWatchNodeId
            if (authorized != null) runtime.authorizeWatch(authorized)
            runtime.onMessage(messageEvent.sourceNodeId, messageEvent.path, messageEvent.data ?: ByteArray(0))
        } else {
            fixture.authorizedWatchNodeId = messageEvent.sourceNodeId
            fixture.watchNodeId = messageEvent.sourceNodeId
            fixture.scenario = FixtureRuntime.scenario
            fixture.onMessage(messageEvent.sourceNodeId, messageEvent.path, messageEvent.data ?: ByteArray(0))
        }
    }

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        scope.launch {
            try {
                val input = Wearable.getChannelClient(this@FixtureWearableService).getInputStream(channel).await()
                val framed = ChannelFraming.readFramed(input, BridgeLimits.MAX_UTTERANCE_BYTES)
                val encoded = ChannelFraming.encode(framed.metadata, framed.payload)
                FixtureRuntime.pendingWatchNodeId = channel.nodeId
                if (FixtureRuntime.mode == FixtureMode.M2B_DISPOSABLE) {
                    val authorized = FixtureRuntime.authorizedWatchNodeId
                    if (authorized != null) runtime.authorizeWatch(authorized)
                    runtime.onChannel(channel.nodeId, channel.path, encoded)
                } else {
                    fixture.watchNodeId = channel.nodeId
                    fixture.authorizedWatchNodeId = channel.nodeId
                    fixture.scenario = FixtureRuntime.scenario
                    fixture.onChannel(channel.nodeId, channel.path, encoded)
                }
                FixtureRuntime.turnsHandled += 1
            } catch (_: Throwable) {
                Wearable.getChannelClient(this@FixtureWearableService).close(channel)
            }
        }
    }

    override fun onDestroy() {
        fixture.stop()
        runtime.stop()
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
