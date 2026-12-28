package com.oracle.wear

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.wear.ambient.AmbientLifecycleObserver
import com.oracle.wear.audio.AndroidMicCapture
import com.oracle.wear.audio.AndroidSpeechPlayer
import com.oracle.wear.audio.AndroidVolumePort
import com.oracle.wear.bridge.InProcessBridge
import com.oracle.wear.bridge.StageTimeouts
import com.oracle.wear.bridge.SyntheticPhoneFixture
import com.oracle.wear.bridge.WearOsBridgeLink
import com.oracle.wear.config.OracleConfig
import com.oracle.wear.haptic.AndroidHapticPlayer
import com.oracle.wear.pairing.AndroidPairingStore
import com.oracle.wear.state.OracleController
import com.oracle.wear.transport.MockOracleTransport
import com.oracle.wear.transport.OracleTransport
import com.oracle.wear.transport.PhoneBridgeOracleTransport
import com.oracle.wear.ui.screens.OracleApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var controller: OracleController
    private lateinit var mic: AndroidMicCapture
    private var wearLink: WearOsBridgeLink? = null
    private var inProcessFixture: SyntheticPhoneFixture? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        controller.onMicPermissionResult(granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pairingStore = AndroidPairingStore(this)
        mic = AndroidMicCapture(lifecycleScope)
        val kind = intent.getStringExtra(EXTRA_TRANSPORT)
            ?: getSharedPreferences(OracleConfig.PREFS_NAME, MODE_PRIVATE)
                .getString(OracleConfig.PREF_TRANSPORT_KIND, TRANSPORT_MOCK)
            ?: TRANSPORT_MOCK
        bindController(kind, pairingStore)
        controller.setMicPermissionGranted(hasMicPermission())
        controller.setReducedMotion(isReducedMotion())
        controller.start()

        lifecycle.addObserver(
            AmbientLifecycleObserver(
                this,
                object : AmbientLifecycleObserver.AmbientLifecycleCallback {
                    override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
                        controller.setAmbient(true)
                    }

                    override fun onExitAmbient() {
                        controller.setAmbient(false)
                    }

                    override fun onUpdateAmbient() = Unit
                }
            )
        )

        setContent {
            val model by controller.ui.collectAsState()
            OracleApp(
                model = model,
                controller = controller,
                onTalkRequested = { requestTalk() }
            )
        }
    }

    private fun bindController(kind: String, pairingStore: AndroidPairingStore) {
        val transport = createTransport(kind)
        controller = OracleController(
            scope = lifecycleScope,
            transport = transport,
            pairingStore = pairingStore,
            mic = mic,
            speech = AndroidSpeechPlayer(),
            haptics = AndroidHapticPlayer(this),
            volume = AndroidVolumePort(this)
        )
        controller.onSelectTransport = { selected ->
            getSharedPreferences(OracleConfig.PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putString(OracleConfig.PREF_TRANSPORT_KIND, selected)
                .apply()
            recreate()
        }
    }

    private fun createTransport(kind: String): OracleTransport {
        if (kind != TRANSPORT_BRIDGE) {
            return MockOracleTransport(activityScope)
        }
        // Milestone 2A debug default: in-process synthetic fixture.
        // Wear OS MessageClient / ChannelClient wiring lives in WearOsBridgeLink for
        // matching-ID fixture installs. This VM has no paired phone, so debug bridge
        // mode stays on the synthetic in-process fixture.
        return createInProcessBridgeTransport()
    }

    private fun createInProcessBridgeTransport(): OracleTransport {
        val bus = InProcessBridge()
        val fixture = SyntheticPhoneFixture(
            scope = activityScope,
            link = bus.phoneLink,
            watchNodeId = bus.watchNodeId
        )
        fixture.start()
        inProcessFixture = fixture
        return PhoneBridgeOracleTransport(
            scope = activityScope,
            link = bus.watchLink,
            directory = bus.directory,
            timeouts = StageTimeouts.LIVE
        )
    }

    override fun onResume() {
        super.onResume()
        if (::controller.isInitialized) {
            controller.setReducedMotion(isReducedMotion())
            controller.setMicPermissionGranted(hasMicPermission())
            controller.onForeground()
        }
    }

    override fun onPause() {
        if (::controller.isInitialized) controller.onBackground()
        if (::mic.isInitialized) mic.abort()
        super.onPause()
    }

    override fun onDestroy() {
        wearLink?.stopListening()
        inProcessFixture?.stop()
        super.onDestroy()
    }

    private fun requestTalk() {
        if (hasMicPermission()) {
            controller.setMicPermissionGranted(true)
            controller.onPrimaryCta()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun isReducedMotion(): Boolean {
        val scale = Settings.Global.getFloat(
            contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        return scale == 0f
    }

    companion object {
        const val EXTRA_TRANSPORT = "oracle.transport"
        const val TRANSPORT_MOCK = "mock"
        const val TRANSPORT_BRIDGE = "bridge"
    }
}
