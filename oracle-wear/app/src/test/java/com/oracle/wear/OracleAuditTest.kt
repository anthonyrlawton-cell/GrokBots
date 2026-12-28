package com.oracle.wear

import com.oracle.wear.config.OracleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OracleAuditTest {
    private val moduleRoot: File = findModuleRoot()

    @Test
    fun manifestHasNoBackgroundMicInternetOrWakeWord() {
        val manifest = File(moduleRoot, "src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("RECORD_AUDIO"))
        assertFalse(manifest.contains("INTERNET"))
        assertFalse(manifest.contains("FOREGROUND_SERVICE"))
        assertFalse(manifest.contains("WAKE_LOCK"))
        assertFalse(manifest.contains("BOOT_COMPLETED"))
        assertFalse(manifest.contains("<service"))
        assertFalse(manifest.contains("BIND_ACCESSIBILITY"))
        val sources = kotlinSources()
        sources.forEach { file ->
            val text = file.readText()
            assertFalse("${file.name} mentions wake word", text.contains("WakeWord", ignoreCase = true))
            assertFalse("${file.name} mentions always listening", text.contains("always-listening", ignoreCase = true))
            assertFalse("${file.name} has http url", Regex("https?://").containsMatchIn(text))
            assertFalse("${file.name} has ipv4", Regex("""\b\d{1,3}(\.\d{1,3}){3}\b""").containsMatchIn(text))
        }
    }

    @Test
    fun gradleTargetsPixelWatchApis() {
        val gradle = File(moduleRoot, "build.gradle.kts").readText()
        assertTrue(gradle.contains("minSdk = 30"))
        assertTrue(gradle.contains("targetSdk = 35"))
        assertTrue(gradle.contains("compileSdk = 35"))
        assertFalse(gradle.contains("signingConfigs"))
        assertFalse(gradle.contains("storeFile"))
        assertFalse(gradle.contains("storePassword"))
    }

    @Test
    fun proposalDefaultsLiveInConfig() {
        assertEquals(8_000L, OracleConfig.CONNECT_TIMEOUT_MS)
        assertEquals(15_000L, OracleConfig.REQUEST_TIMEOUT_MS)
        assertEquals(2_000L, OracleConfig.REQUEST_TIMEOUT_TEST_MS)
        assertEquals(48, OracleConfig.MIN_TOUCH_TARGET_DP)
        assertEquals(0, OracleConfig.FPS_STATIC)
        assertEquals(400L, OracleConfig.MOCK_01_LATENCY_MS)
        assertEquals(1_500L, OracleConfig.MOCK_02_LATENCY_MS)
    }

    @Test
    fun controllerDoesNotDependOnMockTransport() {
        val controller = File(moduleRoot, "src/main/java/com/oracle/wear/state/OracleController.kt").readText()
        assertFalse(controller.contains("MockOracleTransport"))
        assertTrue(controller.contains("SimulationTransport"))
    }

    @Test
    fun noSecretsInTree() {
        val banned = listOf("api_key", "apikey", "Bearer ", "password=", "BEGIN PRIVATE KEY", "sk-")
        (kotlinSources() + File(moduleRoot, "src/main/AndroidManifest.xml")).forEach { file ->
            val text = file.readText()
            banned.forEach { token ->
                assertFalse("${file.name} contains $token", text.contains(token, ignoreCase = true))
            }
        }
    }

    private fun kotlinSources(): List<File> =
        File(moduleRoot, "src/main/java").walkTopDown().filter { it.extension == "kt" }.toList()

    private fun findModuleRoot(): File {
        val candidates = listOf(
            File("."),
            File("app"),
            File("oracle-wear/app")
        )
        return candidates.first { File(it, "src/main/AndroidManifest.xml").exists() }
    }
}
