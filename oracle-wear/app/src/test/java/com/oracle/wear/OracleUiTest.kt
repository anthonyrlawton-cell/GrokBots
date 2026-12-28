package com.oracle.wear

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.oracle.wear.haptic.RecordingHapticPlayer
import com.oracle.wear.pairing.InMemoryPairingStore
import com.oracle.wear.state.OracleController
import com.oracle.wear.state.OraclePhase
import com.oracle.wear.state.OracleScreen
import com.oracle.wear.state.OracleUiModel
import com.oracle.wear.transport.MockOracleTransport
import com.oracle.wear.transport.PairingInfo
import com.oracle.wear.ui.screens.OracleApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w192dp-h192dp-round")
class OracleUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun readyStateShowsTalkCtaAndAccessibleControls() {
        val controller = controller()
        val model = OracleUiModel(
            phase = OraclePhase.READY,
            paired = true,
            connectionLabel = "Connected",
            pairingInfo = PairingInfo("mock", "Mock Gateway (Simulated)", true),
            liveAnnouncement = "ORACLE ready"
        )
        compose.setContent {
            OracleApp(model = model, controller = controller, onTalkRequested = {})
        }
        compose.onNodeWithText("READY").assertIsDisplayed()
        compose.onNodeWithText("Tap to Talk").assertIsDisplayed()
        compose.onNodeWithContentDescription("Tap to Talk")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Mute speaker, currently unmuted")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Volume, 70 percent")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Bridge status: Connected. Double-tap for pairing and settings.")
            .assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("ORACLE orb, ready").assertIsDisplayed()
        assertInlineCopyRoom()
        assertOrbStatic()
    }

    @Test
    fun listeningSpeakingAndErrorStatesRender() {
        val controller = controller()
        compose.setContent {
            OracleApp(
                model = OracleUiModel(
                    phase = OraclePhase.LISTENING,
                    paired = true,
                    transcript = "Check my schedule today",
                    liveAnnouncement = "Listening"
                ),
                controller = controller,
                onTalkRequested = {}
            )
        }
        compose.onNodeWithText("LISTENING").assertIsDisplayed()
        compose.onNodeWithText("Listening...").assertIsDisplayed()
        compose.onNodeWithText("Stop").assertIsDisplayed()
        compose.onNodeWithContentDescription("Cancel listening without sending")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        assertInlineCopyRoom()
    }

    @Test
    fun errorStateShowsNoSilentReplayCopy() {
        val controller = controller()
        compose.setContent {
            OracleApp(
                model = OracleUiModel(
                    phase = OraclePhase.ERROR,
                    paired = true,
                    connectionLabel = "Connected",
                    errorTitle = "Connection lost",
                    errorSubLabel = "Not resent automatically",
                    lastUtteranceAvailable = true,
                    reconnectedWhileError = true,
                    liveAnnouncement = "Connection lost. Request not resent automatically."
                ),
                controller = controller,
                onTalkRequested = {}
            )
        }
        compose.onNodeWithText("ERROR").assertIsDisplayed()
        compose.onNodeWithText("Connection lost").assertIsDisplayed()
        compose.onNodeWithText("Not resent automatically").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertIsDisplayed()
        compose.onNodeWithContentDescription("ORACLE orb, error").assertIsDisplayed()
        compose.onNodeWithText("Connection lost").assertIsDisplayed()
        compose.onNodeWithText("Not resent automatically").assertIsDisplayed()
        assertInlineCopyRoom()
        assertOrbStatic()
        compose.onNodeWithContentDescription("Retry")
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun protocolMismatchAndUnauthorizedCopyAreVisible() {
        val controller = controller()
        compose.setContent {
            OracleApp(
                model = OracleUiModel(
                    phase = OraclePhase.ERROR,
                    paired = true,
                    connectionLabel = "Offline",
                    errorTitle = "Bridge version mismatch",
                    errorSubLabel = "Tap Connect to try again",
                    inlineText = "Bridge version mismatch",
                    liveAnnouncement = "Bridge version mismatch"
                ),
                controller = controller,
                onTalkRequested = {}
            )
        }
        compose.onNodeWithText("Bridge version mismatch").assertIsDisplayed()
        compose.onNodeWithText("ERROR").assertIsDisplayed()
        assertInlineCopyRoom()
    }

    @Test
    fun unauthorizedPhoneCopyIsVisible() {
        val controller = controller()
        compose.setContent {
            OracleApp(
                model = OracleUiModel(
                    phase = OraclePhase.ERROR,
                    paired = true,
                    connectionLabel = "Offline",
                    errorTitle = "This phone isn't authorized",
                    errorSubLabel = "Tap Connect to try again",
                    inlineText = "This phone isn't authorized",
                    liveAnnouncement = "This phone isn't authorized"
                ),
                controller = controller,
                onTalkRequested = {}
            )
        }
        compose.onNodeWithText("This phone isn't authorized").assertIsDisplayed()
        assertInlineCopyRoom()
    }

    @Test
    fun speakingStateShowsStopSpeech() {
        val controller = controller()
        compose.setContent {
            OracleApp(
                model = OracleUiModel(
                    phase = OraclePhase.SPEAKING,
                    paired = true,
                    responseText = "You have two meetings after 2 PM.",
                    inlineText = "You have two meetings after 2 PM.",
                    liveAnnouncement = "Speaking"
                ),
                controller = controller,
                onTalkRequested = {}
            )
        }
        compose.onNodeWithText("SPEAKING").assertIsDisplayed()
        compose.onNodeWithText("Stop Speech").assertIsDisplayed()
        compose.onNodeWithText("You have two meetings after 2 PM.").assertIsDisplayed()
        assertInlineCopyRoom()
        compose.onNodeWithText("You have two meetings after 2 PM.").assertIsDisplayed()
    }

    @Test
    fun twoLineReadyPromptFitsWithoutClipping() {
        val controller = controller()
        compose.setContent {
            OracleApp(
                model = OracleUiModel(
                    phase = OraclePhase.READY,
                    paired = true,
                    responseText = "You have two meetings after 2 PM.",
                    inlineText = "You have two meetings after 2 PM.",
                    liveAnnouncement = "ORACLE ready"
                ),
                controller = controller,
                onTalkRequested = {}
            )
        }
        compose.onNodeWithText("You have two meetings after 2 PM.").assertIsDisplayed()
        assertInlineCopyRoom()
        compose.onNodeWithContentDescription("Tap to Talk")
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun disconnectedAndReducedMotionOrbsStayStatic() {
        val controller = controller()
        compose.setContent {
            OracleApp(
                model = OracleUiModel(
                    phase = OraclePhase.DISCONNECTED,
                    paired = false,
                    reducedMotion = true,
                    liveAnnouncement = "ORACLE unpaired"
                ),
                controller = controller,
                onTalkRequested = {}
            )
        }
        compose.onNodeWithText("OFFLINE").assertIsDisplayed()
        assertOrbStatic()
        compose.mainClock.autoAdvance = false
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertOrbStatic()
    }

    @Test
    fun readyOrbDoesNotRunInfiniteAnimation() {
        val controller = controller()
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OracleApp(
                model = OracleUiModel(
                    phase = OraclePhase.READY,
                    paired = true,
                    liveAnnouncement = "ORACLE ready"
                ),
                controller = controller,
                onTalkRequested = {}
            )
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertOrbStatic()
    }

    @Test
    fun pairAndUnpairConfirmScreensAreScrollable() {
        val controller = controller()
        compose.setContent {
            OracleApp(
                model = OracleUiModel(
                    phase = OraclePhase.DISCONNECTED,
                    screen = OracleScreen.PAIR_CONFIRM,
                    liveAnnouncement = "ORACLE unpaired"
                ),
                controller = controller,
                onTalkRequested = {}
            )
        }
        compose.onNodeWithTag("pair-confirm-list").assertIsDisplayed()
        compose.onNodeWithContentDescription("Confirm Pair").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Cancel pairing").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Confirm Pair")
            .assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("Cancel pairing")
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun listeningCountdownHasTalkBackLabel() {
        val controller = controller()
        compose.setContent {
            OracleApp(
                model = OracleUiModel(
                    phase = OraclePhase.LISTENING,
                    paired = true,
                    listenWarn = true,
                    listenCountdownSec = 3,
                    listenProgress = 0.8f,
                    liveAnnouncement = "Listening"
                ),
                controller = controller,
                onTalkRequested = {}
            )
        }
        compose.onNodeWithText("3s").assertIsDisplayed()
        compose.onNodeWithContentDescription("Recording time remaining 3 seconds").assertIsDisplayed()
        assertInlineCopyRoom()
    }

    @Test
    fun m2bErrorCopyHasTalkBackText() {
        val controller = controller()
        val copy = "ORACLE gateway version mismatch"
        compose.setContent {
            OracleApp(
                model = OracleUiModel(
                    phase = OraclePhase.ERROR,
                    paired = true,
                    connectionLabel = "Connected",
                    errorTitle = copy,
                    errorSubLabel = "Not resent automatically",
                    liveAnnouncement = copy
                ),
                controller = controller,
                onTalkRequested = {}
            )
        }
        compose.onNodeWithText(copy).assertIsDisplayed()
        compose.onAllNodesWithContentDescription(copy)[0].assertIsDisplayed()
        assertTrue(com.oracle.wear.config.OracleConfig.COPY_GATEWAY_VERSION == copy)
        assertTrue(com.oracle.wear.config.OracleConfig.COPY_SESSION_UNAVAILABLE == "ORACLE session unavailable")
        assertTrue(com.oracle.wear.config.OracleConfig.COPY_TLS_FAILED == "Secure connection to ORACLE failed")
    }

    @Test
    fun unpairConfirmScreenIsScrollable() {
        val controller = controller()
        compose.setContent {
            OracleApp(
                model = OracleUiModel(
                    phase = OraclePhase.READY,
                    paired = true,
                    screen = OracleScreen.UNPAIR_CONFIRM,
                    liveAnnouncement = "ORACLE ready"
                ),
                controller = controller,
                onTalkRequested = {}
            )
        }
        compose.onNodeWithTag("unpair-confirm-list").assertIsDisplayed()
        compose.onNodeWithContentDescription("Confirm Unpair").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Cancel unpair").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Confirm Unpair")
            .assertHeightIsAtLeast(48.dp)
    }

    private fun assertInlineCopyRoom() {
        val bounds = compose.onNodeWithTag("inline-copy").getUnclippedBoundsInRoot()
        assertTrue("InlineCopy height ${bounds.height} < 32.dp", bounds.height >= 32.dp)
        compose.onNodeWithTag("inline-copy").assertIsDisplayed()
    }

    private fun assertOrbStatic() {
        compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "static")
        ).assertIsDisplayed()
    }

    private fun controller(): OracleController {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        return OracleController(
            scope = scope,
            transport = MockOracleTransport(scope, startPaired = true),
            pairingStore = InMemoryPairingStore(),
            mic = FakeMicCapture(),
            speech = FakeSpeechPlayer(playDurationMs = 10),
            haptics = RecordingHapticPlayer(),
            volume = FakeVolumePort()
        )
    }
}
