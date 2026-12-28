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
import com.oracle.wear.haptic.AndroidHapticPlayer
import com.oracle.wear.pairing.AndroidPairingStore
import com.oracle.wear.state.OracleController
import com.oracle.wear.transport.MockOracleTransport
import com.oracle.wear.ui.screens.OracleApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class MainActivity : ComponentActivity() {
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var controller: OracleController
    private lateinit var mic: AndroidMicCapture

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        controller.onMicPermissionResult(granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pairingStore = AndroidPairingStore(this)
        val transport = MockOracleTransport(activityScope)
        mic = AndroidMicCapture(lifecycleScope)
        controller = OracleController(
            scope = lifecycleScope,
            transport = transport,
            pairingStore = pairingStore,
            mic = mic,
            speech = AndroidSpeechPlayer(),
            haptics = AndroidHapticPlayer(this),
            volume = AndroidVolumePort(this)
        )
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
}
