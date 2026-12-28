package com.oracle.wear.ui.orb

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.oracle.wear.config.OracleConfig
import com.oracle.wear.state.OraclePhase
import com.oracle.wear.state.OracleUiModel
import com.oracle.wear.ui.theme.OracleColors

@Composable
fun OracleOrb(
    model: OracleUiModel,
    modifier: Modifier = Modifier
) {
    val needsSpin = model.orbFps > 0 &&
        (model.phase == OraclePhase.CONNECTING || model.phase == OraclePhase.THINKING)
    if (needsSpin) {
        SpinningOracleOrb(model, modifier)
    } else {
        OracleOrbCanvas(model = model, rotation = 0f, animated = false, modifier = modifier)
    }
}

@Composable
private fun SpinningOracleOrb(
    model: OracleUiModel,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "orb")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (model.orbFps >= 30) 1200 else 1500,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "spin"
    )
    OracleOrbCanvas(model = model, rotation = spin, animated = true, modifier = modifier)
}

@Composable
private fun OracleOrbCanvas(
    model: OracleUiModel,
    rotation: Float,
    animated: Boolean,
    modifier: Modifier = Modifier
) {
    val description = orbDescription(model)

    Canvas(
        modifier = modifier
            .size(OracleConfig.ORB_IDLE_DIAMETER_DP.dp)
            .semantics {
                contentDescription = description
                stateDescription = if (animated) "animated" else "static"
            }
    ) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val core = OracleConfig.ORB_IDLE_DIAMETER_DP.dp.toPx() / 2f
        when (model.phase) {
            OraclePhase.DISCONNECTED -> {
                drawCircle(OracleColors.OrbDarkCenter, radius = core, center = Offset(cx, cy))
                drawCircle(
                    color = OracleColors.StateDisconnected,
                    radius = core,
                    center = Offset(cx, cy),
                    style = Stroke(width = 3.dp.toPx())
                )
                drawLine(
                    color = OracleColors.StateDisconnected,
                    start = Offset(cx - core * 0.45f, cy + core * 0.45f),
                    end = Offset(cx + core * 0.45f, cy - core * 0.45f),
                    strokeWidth = 2.dp.toPx()
                )
            }
            OraclePhase.CONNECTING -> {
                drawCircle(
                    OracleColors.SurfaceBorder,
                    radius = core,
                    center = Offset(cx, cy),
                    style = Stroke(width = 3.dp.toPx())
                )
                drawArc(
                    color = OracleColors.AccentConnecting,
                    startAngle = rotation,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(cx - core, cy - core),
                    size = Size(core * 2, core * 2),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                )
            }
            OraclePhase.READY -> {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(OracleColors.AccentReady.copy(alpha = 0.35f), Color.Transparent),
                        center = Offset(cx, cy),
                        radius = core * 1.35f
                    ),
                    radius = core * 1.35f,
                    center = Offset(cx, cy)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White, OracleColors.AccentReady, Color(0xFF0369A1)),
                        center = Offset(cx - core * 0.2f, cy - core * 0.25f),
                        radius = core
                    ),
                    radius = core * 0.78f,
                    center = Offset(cx, cy)
                )
            }
            OraclePhase.LISTENING -> {
                val amp = model.micRms.coerceIn(0f, 1f)
                val ringBoost = if (amp < 0.04f) 0f else amp
                val ringColor = if (model.listenWarn) OracleColors.AccentWarn else OracleColors.AccentListening
                drawArc(
                    color = ringColor,
                    startAngle = -90f,
                    sweepAngle = 360f * model.listenProgress.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = Offset(cx - core * 1.35f, cy - core * 1.35f),
                    size = Size(core * 2.7f, core * 2.7f),
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                )
                drawCircle(
                    OracleColors.AccentListening.copy(alpha = 0.18f + ringBoost * 0.25f),
                    radius = core * (1.15f + ringBoost * 0.35f),
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.dp.toPx())
                )
                drawCircle(
                    OracleColors.AccentListening.copy(alpha = 0.28f + ringBoost * 0.4f),
                    radius = core * (0.98f + ringBoost * 0.22f),
                    center = Offset(cx, cy),
                    style = Stroke(width = 3.dp.toPx())
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color.White, OracleColors.AccentListening, Color(0xFF0F766E)),
                        center = Offset(cx - core * 0.15f, cy - core * 0.2f),
                        radius = core
                    ),
                    radius = core * 0.72f,
                    center = Offset(cx, cy)
                )
            }
            OraclePhase.THINKING -> {
                drawCircle(OracleColors.OrbDarkCenter, radius = core * 0.55f, center = Offset(cx, cy))
                drawArc(
                    color = OracleColors.AccentThinking,
                    startAngle = rotation,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(cx - core, cy - core),
                    size = Size(core * 2, core * 2),
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    color = OracleColors.AccentThinking.copy(alpha = 0.7f),
                    startAngle = -rotation,
                    sweepAngle = 80f,
                    useCenter = false,
                    topLeft = Offset(cx - core * 0.78f, cy - core * 0.78f),
                    size = Size(core * 1.56f, core * 1.56f),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
            }
            OraclePhase.SPEAKING -> {
                val env = if (model.muted) 0f else model.playbackEnvelope.coerceIn(0f, 1f)
                drawCircle(
                    OracleColors.AccentSpeaking.copy(alpha = 0.22f + env * 0.35f),
                    radius = core * (1.05f + env * 0.4f),
                    center = Offset(cx, cy)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color.White, OracleColors.AccentSpeaking, Color(0xFF0F766E)),
                        center = Offset(cx - core * 0.15f, cy - core * 0.2f),
                        radius = core
                    ),
                    radius = core * 0.74f,
                    center = Offset(cx, cy)
                )
            }
            OraclePhase.ERROR -> {
                drawArc(
                    color = OracleColors.AccentError,
                    startAngle = 30f,
                    sweepAngle = 300f,
                    useCenter = false,
                    topLeft = Offset(cx - core, cy - core),
                    size = Size(core * 2, core * 2),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                )
                drawCircle(OracleColors.AccentWarn, radius = core * 0.22f, center = Offset(cx, cy))
            }
        }
    }
}

fun orbDescription(model: OracleUiModel): String = when (model.phase) {
    OraclePhase.DISCONNECTED -> "ORACLE orb, offline"
    OraclePhase.CONNECTING -> "ORACLE orb, connecting"
    OraclePhase.READY -> "ORACLE orb, ready"
    OraclePhase.LISTENING -> "ORACLE orb, listening, microphone level ${(model.micRms * 100).toInt()} percent"
    OraclePhase.THINKING -> "ORACLE orb, thinking"
    OraclePhase.SPEAKING -> if (model.muted) "ORACLE orb, speaking, muted" else "ORACLE orb, speaking"
    OraclePhase.ERROR -> "ORACLE orb, error"
}
