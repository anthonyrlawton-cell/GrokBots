package com.oracle.wear.fixture

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.oracle.wear.bridge.FixtureScenario
import com.oracle.wear.phonebridge.PhoneBridgeHost

/**
 * Debug-only phone fixture UI. All audio and text are synthetic.
 * This package is not the real Project ORACLE phone app.
 */
class FixtureActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }
        root.addView(TextView(this).apply {
            text = "SYNTHETIC\nPhone Bridge Fixture — test data only"
            textSize = 18f
        })
        root.addView(TextView(this).apply {
            text = "Matching debug applicationId com.oracle.wear. Not com.projectoracle.mobile. No live PC."
            textSize = 14f
        })
        val status = TextView(this).apply {
            textSize = 14f
        }
        fun refresh() {
            status.text = buildString {
                append("mode=").append(FixtureRuntime.modeLabel()).append('\n')
                append("bridge=").append(if (FixtureRuntime.bridgeReady()) "ready" else "idle").append('\n')
                append("lastError=").append(FixtureRuntime.lastMappedError ?: "none").append('\n')
                append("turns=").append(FixtureRuntime.turnsHandled).append('\n')
                append("gatewayHost=configured-or-simulated")
            }
        }
        refresh()
        root.addView(status)
        root.addView(Button(this).apply {
            text = "Mode: M2A simulated gateway"
            setOnClickListener {
                FixtureRuntime.mode = FixtureMode.M2A_SIMULATED
                refresh()
            }
        })
        root.addView(Button(this).apply {
            text = "Mode: M2B disposable gateway"
            setOnClickListener {
                FixtureRuntime.mode = FixtureMode.M2B_DISPOSABLE
                refresh()
            }
        })
        root.addView(Button(this).apply {
            text = "Authorize watch node"
            setOnClickListener {
                val node = FixtureRuntime.pendingWatchNodeId
                if (!node.isNullOrBlank()) {
                    FixtureRuntime.authorizedWatchNodeId = node
                    PhoneBridgeHost.authorizedWatchNodeId = node
                    PhoneBridgeHost.runtime?.authorizeWatch(node)
                }
                refresh()
            }
        })
        FixtureScenario.entries.filter { it.id.startsWith("FIX-") }.forEach { scenario ->
            root.addView(Button(this).apply {
                text = "${scenario.id} ${scenario.label}"
                setOnClickListener {
                    FixtureRuntime.scenario = scenario
                }
            })
        }
        setContentView(ScrollView(this).apply { addView(root) })
    }
}

enum class FixtureMode {
    M2A_SIMULATED,
    M2B_DISPOSABLE
}

object FixtureRuntime {
    @Volatile
    var scenario: FixtureScenario = FixtureScenario.HAPPY_PATH

    @Volatile
    var mode: FixtureMode = FixtureMode.M2A_SIMULATED

    @Volatile
    var authorizedWatchNodeId: String? = null

    @Volatile
    var pendingWatchNodeId: String? = null

    @Volatile
    var lastMappedError: String? = null

    @Volatile
    var turnsHandled: Int = 0

    fun modeLabel(): String = when (mode) {
        FixtureMode.M2A_SIMULATED -> "M2A simulated gateway"
        FixtureMode.M2B_DISPOSABLE -> "M2B disposable gateway"
    }

    fun bridgeReady(): Boolean =
        mode == FixtureMode.M2A_SIMULATED || PhoneBridgeHost.runtime != null
}
