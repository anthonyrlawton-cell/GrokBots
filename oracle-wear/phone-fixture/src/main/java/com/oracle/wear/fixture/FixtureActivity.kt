package com.oracle.wear.fixture

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.oracle.wear.bridge.FixtureScenario

/**
 * Debug-only synthetic phone fixture UI. All audio and text are synthetic.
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

object FixtureRuntime {
    @Volatile
    var scenario: FixtureScenario = FixtureScenario.HAPPY_PATH
}
