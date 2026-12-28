package com.oracle.wear.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.oracle.wear.config.OracleConfig
import com.oracle.wear.state.OracleController
import com.oracle.wear.state.OraclePhase
import com.oracle.wear.state.OracleScreen
import com.oracle.wear.state.OracleUiModel
import com.oracle.wear.transport.MockScenario
import com.oracle.wear.ui.components.OracleChipButton
import com.oracle.wear.ui.components.OraclePrimaryButton
import com.oracle.wear.ui.components.StatusPill
import com.oracle.wear.ui.orb.OracleOrb
import com.oracle.wear.ui.theme.OracleColors
import com.oracle.wear.ui.theme.OracleTheme

@Composable
fun OracleApp(
    model: OracleUiModel,
    controller: OracleController,
    onTalkRequested: () -> Unit
) {
    OracleTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(OracleColors.BgCanvas)
        ) {
            LiveRegionAnnouncer(model)
            when (model.screen) {
                OracleScreen.PRIMARY -> PrimaryVoiceScreen(model, controller, onTalkRequested)
                OracleScreen.READER -> ExpandedReaderScreen(model, controller)
                OracleScreen.BRIDGE -> BridgeScreen(model, controller)
                OracleScreen.PAIR_CONFIRM -> PairConfirmScreen(controller)
                OracleScreen.UNPAIR_CONFIRM -> UnpairConfirmScreen(controller)
            }
            if (model.volumeOverlayVisible) {
                VolumeOverlay(model, controller)
            }
        }
    }
}

@Composable
private fun LiveRegionAnnouncer(model: OracleUiModel) {
    Box(
        modifier = Modifier
            .size(1.dp)
            .semantics {
                liveRegion = if (model.liveAssertive) LiveRegionMode.Assertive else LiveRegionMode.Polite
                contentDescription = model.liveAnnouncement
            }
    )
}

@Composable
fun PrimaryVoiceScreen(
    model: OracleUiModel,
    controller: OracleController,
    onTalkRequested: () -> Unit
) {
    val scroll = rememberScrollState()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onRotaryScrollEvent {
                scroll.dispatchRawDelta(it.verticalScrollPixels)
                true
            }
            .focusRequester(focusRequester)
            .focusable()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            StatusPill(
                label = model.pillLabel,
                accent = phasePillAccent(model.phase),
                muted = model.muted,
                contentDescription = "Bridge status: ${model.connectionLabel}. Double-tap for pairing and settings.",
                onClick = { controller.openBridge() }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LeftFlank(model, controller)
                OracleOrb(model)
                OracleChipButton(
                    label = "VOL",
                    contentDescription = "Volume, ${model.volumePercent} percent",
                    onClick = { controller.onVolumeOpen() }
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 36.dp)
                    .padding(horizontal = 8.dp)
                    .clickable { controller.openReader() }
                    .verticalScroll(scroll)
                    .testTag("inline-copy")
                    .semantics {
                        contentDescription = inlineDescription(model)
                    },
                contentAlignment = Alignment.Center
            ) {
                InlineCopy(model)
            }
            OraclePrimaryButton(
                label = model.primaryCta,
                contentDescription = model.primaryCta,
                onClick = {
                    if (model.primaryCta == "Tap to Talk") onTalkRequested() else controller.onPrimaryCta()
                },
                fill = ctaFill(model),
                textColor = ctaText(model)
            )
        }
    }
}

@Composable
private fun LeftFlank(model: OracleUiModel, controller: OracleController) {
    when {
        model.leftFlankIsCancel -> OracleChipButton(
            label = "X",
            contentDescription = "Cancel listening without sending",
            onClick = { controller.onLeftFlank() },
            fill = OracleColors.AccentStop,
            textColor = Color.White
        )
        model.leftFlankIsBridge -> OracleChipButton(
            label = "BR",
            contentDescription = "Bridge status: ${model.connectionLabel}. Double-tap for pairing and settings.",
            onClick = { controller.onLeftFlank() }
        )
        else -> OracleChipButton(
            label = if (model.muted) "MUTE" else "SPK",
            contentDescription = if (model.muted) "Mute speaker, currently muted" else "Mute speaker, currently unmuted",
            onClick = { controller.onLeftFlank() },
            textColor = if (model.muted) OracleColors.AccentWarn else OracleColors.TextPrimary
        )
    }
}

@Composable
private fun InlineCopy(model: OracleUiModel) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        when (model.phase) {
            OraclePhase.ERROR -> {
                Text(
                    text = model.errorTitle ?: OracleConfig.COPY_CONNECTION_LOST,
                    color = OracleColors.AccentError,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics {
                        contentDescription = model.errorTitle ?: OracleConfig.COPY_CONNECTION_LOST
                    }
                )
                Text(
                    text = model.errorSubLabel ?: OracleConfig.COPY_NOT_RESENT,
                    color = OracleColors.TextSecondary,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2
                )
            }
            OraclePhase.LISTENING -> {
                Text(
                    text = OracleConfig.COPY_LISTENING,
                    color = OracleColors.TextSecondary,
                    fontSize = 12.sp,
                    fontStyle = FontStyle.Italic,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (model.listenCountdownSec != null) {
                    Text(
                        text = "${model.listenCountdownSec}s",
                        color = OracleColors.AccentWarn,
                        fontSize = 11.sp,
                        modifier = Modifier.semantics {
                            contentDescription = "Recording time remaining ${model.listenCountdownSec} seconds"
                        }
                    )
                }
            }
            OraclePhase.THINKING -> {
                if (model.transcript.isNotBlank()) {
                    Text(
                        text = "\"${model.transcript}\"",
                        color = OracleColors.TextSecondary,
                        fontSize = 12.sp,
                        fontStyle = FontStyle.Italic,
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                }
                Text(
                    text = if (model.transcript.isBlank()) OracleConfig.COPY_SENDING else OracleConfig.COPY_THINKING,
                    color = OracleColors.TextPrimary,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }
            else -> Text(
                text = model.inlineText,
                color = if (model.responseText.isNotBlank() && model.phase != OraclePhase.DISCONNECTED)
                    OracleColors.TextPrimary else OracleColors.TextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (model.responseText.length > 42 && model.phase != OraclePhase.LISTENING) {
            Text(
                text = OracleConfig.COPY_TAP_TO_READ,
                color = OracleColors.TextSecondary,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
fun ExpandedReaderScreen(model: OracleUiModel, controller: OracleController) {
    val listState = rememberScalingLazyListState()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    Box(
        Modifier
            .fillMaxSize()
            .background(OracleColors.BgCanvas)
            .onRotaryScrollEvent {
                listState.dispatchRawDelta(it.verticalScrollPixels)
                true
            }
            .focusRequester(focusRequester)
            .focusable()
    ) {
        ScalingLazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            state = listState,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item {
                Text("YOU", color = OracleColors.TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
            item {
                Text(
                    text = model.transcript.ifBlank { "—" },
                    color = OracleColors.TextSecondary,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
            }
            item {
                Text("ORACLE", color = OracleColors.AccentReady, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
            item {
                Text(
                    text = model.responseText.ifBlank { model.inlineText },
                    color = OracleColors.TextPrimary,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
            }
            item {
                OraclePrimaryButton(
                    label = if (model.phase == OraclePhase.SPEAKING) "Stop Speech" else "Back",
                    contentDescription = if (model.phase == OraclePhase.SPEAKING) "Stop Speech" else "Back to voice screen",
                    onClick = {
                        if (model.phase == OraclePhase.SPEAKING) controller.onPrimaryCta()
                        controller.closeOverlayScreen()
                    },
                    fill = if (model.phase == OraclePhase.SPEAKING) OracleColors.AccentStop else OracleColors.SurfaceChip,
                    textColor = OracleColors.TextPrimary
                )
            }
        }
    }
}

@Composable
fun BridgeScreen(model: OracleUiModel, controller: OracleController) {
    val listState = rememberScalingLazyListState()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    ScalingLazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(OracleColors.BgCanvas)
            .padding(horizontal = 14.dp)
            .onRotaryScrollEvent {
                listState.dispatchRawDelta(it.verticalScrollPixels)
                true
            }
            .focusRequester(focusRequester)
            .focusable(),
        state = listState,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item { Text("BRIDGE", color = OracleColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        item {
            Text(
                text = if (model.transportLabel.contains("Phone Bridge")) {
                    OracleConfig.BRIDGE_FIXTURE_COPY
                } else {
                    model.transportLabel
                },
                color = OracleColors.TextSecondary,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics {
                    contentDescription = model.transportLabel
                }
            )
        }
        if (model.isSimulatedTransport) {
            item {
                Text(
                    "TRANSPORT",
                    color = OracleColors.AccentWarn,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            item {
                OraclePrimaryButton(
                    label = "Mock",
                    contentDescription = "Select Mock Gateway Simulated",
                    onClick = { controller.selectTransport("mock") },
                    fill = if (!model.transportLabel.contains("Phone Bridge")) OracleColors.AccentThinking else OracleColors.SurfaceChip,
                    textColor = if (!model.transportLabel.contains("Phone Bridge")) Color.Black else OracleColors.TextPrimary
                )
            }
            item {
                OraclePrimaryButton(
                    label = "Fixture",
                    contentDescription = "Select Phone Bridge Fixture Synthetic",
                    onClick = { controller.selectTransport("bridge") },
                    fill = if (model.transportLabel.contains("Phone Bridge")) OracleColors.AccentThinking else OracleColors.SurfaceChip,
                    textColor = if (model.transportLabel.contains("Phone Bridge")) Color.Black else OracleColors.TextPrimary
                )
            }
        }
        item {
            Text(
                text = "State: ${model.connectionLabel}",
                color = OracleColors.TextPrimary,
                fontSize = 12.sp
            )
        }
        item {
            Text(
                text = model.lastLatencyMs?.let { "Last latency: ${it} ms" } ?: "Last latency: —",
                color = OracleColors.TextSecondary,
                fontSize = 11.sp
            )
        }
        if (!model.paired) {
            item {
                OraclePrimaryButton(
                    label = if (model.transportLabel.contains("Phone Bridge")) "Pair Fixture" else "Pair Mock Bridge",
                    contentDescription = if (model.transportLabel.contains("Phone Bridge")) {
                        "Pair Phone Bridge Fixture Synthetic"
                    } else {
                        "Pair Mock Bridge (Simulated)"
                    },
                    onClick = { controller.onPrimaryCta() },
                    fill = OracleColors.AccentReady,
                    textColor = Color(0xFF001018)
                )
            }
        } else {
            item {
                OraclePrimaryButton(
                    label = "Unpair Watch",
                    contentDescription = "Unpair Watch",
                    onClick = { controller.requestUnpairConfirm() },
                    fill = OracleColors.BgCanvas,
                    textColor = OracleColors.AccentStop
                )
            }
        }
        if (model.isSimulatedTransport && !model.transportLabel.contains("Phone Bridge")) {
            item {
                Text(
                    "SIMULATED QA",
                    color = OracleColors.AccentWarn,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            MockScenario.entries.forEach { scenario ->
                item {
                    OraclePrimaryButton(
                        label = scenario.id,
                        contentDescription = "Simulated scenario ${scenario.id} ${scenario.label}",
                        onClick = { controller.setMockScenario(scenario) },
                        fill = if (model.mockScenario == scenario) OracleColors.AccentThinking else OracleColors.SurfaceChip,
                        textColor = if (model.mockScenario == scenario) Color.Black else OracleColors.TextPrimary
                    )
                }
            }
        }
        item {
            OraclePrimaryButton(
                label = "Back",
                contentDescription = "Back to voice screen",
                onClick = { controller.closeOverlayScreen() },
                fill = OracleColors.SurfaceChip,
                textColor = OracleColors.TextPrimary
            )
        }
    }
}

@Composable
fun PairConfirmScreen(controller: OracleController) {
    val listState = rememberScalingLazyListState()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    ScalingLazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(OracleColors.BgCanvas)
            .padding(horizontal = 14.dp)
            .onRotaryScrollEvent {
                listState.dispatchRawDelta(it.verticalScrollPixels)
                true
            }
            .focusRequester(focusRequester)
            .focusable()
            .testTag("pair-confirm-list"),
        state = listState,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Text(
                "Pair Bridge (Simulated / Synthetic)",
                color = OracleColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
        }
        item {
            Text(
                "Connects this watch as a thin voice client via your paired Android phone. No keys, secrets, or memories are stored on the watch.",
                color = OracleColors.TextSecondary,
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            )
        }
        item {
            OraclePrimaryButton(
                label = "Confirm Pair",
                contentDescription = "Confirm Pair",
                onClick = { controller.confirmPair() },
                fill = OracleColors.AccentReady,
                textColor = Color(0xFF001018)
            )
        }
        item {
            OraclePrimaryButton(
                label = "Cancel",
                contentDescription = "Cancel pairing",
                onClick = { controller.closeOverlayScreen() },
                fill = OracleColors.SurfaceChip,
                textColor = OracleColors.TextPrimary
            )
        }
    }
}

@Composable
fun UnpairConfirmScreen(controller: OracleController) {
    val listState = rememberScalingLazyListState()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    ScalingLazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(OracleColors.BgCanvas)
            .padding(horizontal = 14.dp)
            .onRotaryScrollEvent {
                listState.dispatchRawDelta(it.verticalScrollPixels)
                true
            }
            .focusRequester(focusRequester)
            .focusable()
            .testTag("unpair-confirm-list"),
        state = listState,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Text(
                "Unpair from ORACLE Bridge? This clears local pairing trust and disconnects the watch.",
                color = OracleColors.TextPrimary,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
        }
        item {
            OraclePrimaryButton(
                label = "Unpair",
                contentDescription = "Confirm Unpair",
                onClick = { controller.confirmUnpair() },
                fill = OracleColors.AccentStop,
                textColor = Color.White
            )
        }
        item {
            OraclePrimaryButton(
                label = "Cancel",
                contentDescription = "Cancel unpair",
                onClick = { controller.closeOverlayScreen() },
                fill = OracleColors.SurfaceChip,
                textColor = OracleColors.TextPrimary
            )
        }
    }
}

@Composable
fun VolumeOverlay(model: OracleUiModel, controller: OracleController) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xCC000000))
            .clickable { controller.onVolumeDismiss() }
            .onRotaryScrollEvent {
                val step = if (it.verticalScrollPixels < 0) OracleConfig.VOLUME_STEP_PERCENT else -OracleConfig.VOLUME_STEP_PERCENT
                controller.onVolumeStep(step)
                true
            }
            .focusRequester(focusRequester)
            .focusable(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Volume ${model.volumePercent}%",
                color = OracleColors.TextPrimary,
                fontSize = 13.sp,
                modifier = Modifier.semantics { contentDescription = "Volume, ${model.volumePercent} percent" }
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OracleChipButton(
                    label = "−",
                    contentDescription = "Decrease volume",
                    onClick = { controller.onVolumeStep(-OracleConfig.VOLUME_STEP_PERCENT) }
                )
                OracleChipButton(
                    label = "+",
                    contentDescription = "Increase volume",
                    onClick = { controller.onVolumeStep(OracleConfig.VOLUME_STEP_PERCENT) }
                )
            }
        }
    }
}

private fun phasePillAccent(phase: OraclePhase): Color = when (phase) {
    OraclePhase.DISCONNECTED -> OracleColors.StateDisconnectedLabel
    OraclePhase.CONNECTING -> OracleColors.AccentConnecting
    OraclePhase.READY -> OracleColors.AccentReady
    OraclePhase.LISTENING -> OracleColors.AccentListening
    OraclePhase.THINKING -> OracleColors.AccentThinking
    OraclePhase.SPEAKING -> OracleColors.AccentSpeaking
    OraclePhase.ERROR -> OracleColors.AccentError
}

private fun phaseAccent(phase: OraclePhase): Color = phasePillAccent(phase)

private fun ctaFill(model: OracleUiModel): Color = when (model.phase) {
    OraclePhase.READY -> OracleColors.AccentReady
    OraclePhase.LISTENING, OraclePhase.THINKING, OraclePhase.SPEAKING -> OracleColors.AccentStop
    OraclePhase.CONNECTING -> OracleColors.AccentStop
    OraclePhase.ERROR -> OracleColors.SurfaceChip
    OraclePhase.DISCONNECTED -> OracleColors.AccentReady
}

private fun ctaText(model: OracleUiModel): Color = when (model.phase) {
    OraclePhase.READY, OraclePhase.DISCONNECTED -> Color(0xFF001018)
    else -> Color.White
}

private fun inlineDescription(model: OracleUiModel): String = when (model.phase) {
    OraclePhase.ERROR -> "${model.errorTitle}. ${model.errorSubLabel}"
    else -> model.inlineText
}

@Suppress("unused")
private val keepMaterial = MaterialTheme
