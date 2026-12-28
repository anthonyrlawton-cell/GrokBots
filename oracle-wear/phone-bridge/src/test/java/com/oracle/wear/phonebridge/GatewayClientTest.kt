package com.oracle.wear.phonebridge

import com.oracle.wear.bridge.StageTimeouts
import com.oracle.wear.disposablegateway.DisposableGateway
import com.oracle.wear.disposablegateway.GatewayMode
import com.oracle.wear.disposablegateway.SyntheticWav
import com.oracle.wear.phonebridge.gateway.GatewayCallResult
import com.oracle.wear.phonebridge.gateway.GatewayConfig
import com.oracle.wear.phonebridge.gateway.GatewayConfigException
import com.oracle.wear.phonebridge.gateway.GatewayConfigValidator
import com.oracle.wear.phonebridge.gateway.GatewayErrors
import com.oracle.wear.phonebridge.gateway.OracleGatewayClient
import com.oracle.wear.phonebridge.gateway.PinKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

class GatewayClientTest {
    @Test
    fun httpsPinMatchStatusPaired() {
        DisposableGateway().use { gw ->
            gw.start()
            client(gw).use { client ->
                val result = client.getStatus()
                assertTrue(result is GatewayCallResult.Ok)
                val ok = result as GatewayCallResult.Ok
                assertEquals("paired", ok.value.status)
                assertEquals("0.5", ok.value.version)
                assertTrue(ok.value.epoch.isNotBlank())
                assertEquals(1, gw.snapshot().statusCount)
                val protocol = gw.snapshot().lastNegotiatedProtocol.orEmpty()
                assertTrue(protocol.contains("1.2") || protocol.contains("1.3"))
            }
        }
    }

    @Test
    fun cleartextAndPublicHostsRejectedWithoutSocket() {
        try {
            GatewayConfigValidator.validate(
                GatewayConfig("http://127.0.0.1:18443", "sha256/abc", PinKind.LEAF_SHA256, "Authorization", "x")
            )
            fail("cleartext should fail")
        } catch (e: GatewayConfigException) {
            assertEquals(GatewayErrors.CONFIG_CLEARTEXT_REJECTED, e.code)
        }
        try {
            GatewayConfigValidator.validate(
                GatewayConfig("https://example.com", "sha256/abc", PinKind.LEAF_SHA256, "Authorization", "x")
            )
            fail("public host should fail")
        } catch (e: GatewayConfigException) {
            assertEquals(GatewayErrors.CONFIG_HOST_REJECTED, e.code)
        }
        try {
            GatewayConfigValidator.validate(
                GatewayConfig("https://8.8.8.8", "sha256/abc", PinKind.LEAF_SHA256, "Authorization", "x")
            )
            fail("public ip should fail")
        } catch (e: GatewayConfigException) {
            assertEquals(GatewayErrors.CONFIG_HOST_REJECTED, e.code)
        }
        GatewayConfigValidator.validate(
            GatewayConfig("https://10.0.2.2:18443", "sha256/abc", PinKind.LEAF_SHA256, "Authorization", "x")
        )
        GatewayConfigValidator.validate(
            GatewayConfig("https://127.0.0.1:18443", "sha256/abc", PinKind.LEAF_SHA256, "Authorization", "x")
        )
        assertTrue(GatewayConfigValidator.isAllowedHost("localhost"))
        assertFalse(GatewayConfigValidator.isAllowedHost("oracle.example"))
    }

    @Test
    fun wrongAndExpiredCertRejectedWithoutFallback() {
        DisposableGateway().use { gw ->
            gw.mode = GatewayMode.WRONG_CERT
            gw.start()
            client(gw).use { client ->
                val result = client.getStatus()
                assertTrue(result is GatewayCallResult.Transport)
                val code = (result as GatewayCallResult.Transport).code
                assertTrue(code == GatewayErrors.TLS_PIN_MISMATCH || code == GatewayErrors.TLS_CERT_INVALID)
                assertEquals(0, gw.snapshot().statusCount)
            }
        }
        DisposableGateway().use { gw ->
            gw.mode = GatewayMode.EXPIRED_CERT
            gw.start()
            client(gw).use { client ->
                val result = client.getStatus()
                assertTrue(result is GatewayCallResult.Transport)
                assertEquals(0, gw.snapshot().statusCount)
            }
        }
    }

    @Test
    fun redirectIsRejectedAndTargetNotHit() {
        DisposableGateway().use { gw ->
            gw.start()
            gw.mode = GatewayMode.REDIRECT_302
            gw.faultEndpoint = "/status"
            client(gw).use { client ->
                val result = client.getStatus()
                assertTrue(result is GatewayCallResult.Transport)
                assertEquals(GatewayErrors.GATEWAY_REDIRECT_REJECTED, (result as GatewayCallResult.Transport).code)
                assertEquals(0, gw.snapshot().redirectTargetHits)
                assertEquals(1, gw.snapshot().redirectServedCount)
            }
        }
    }

    @Test
    fun proxyPropertiesAreIgnored() {
        val hits = AtomicInteger()
        val dummy = ServerSocket()
        dummy.bind(InetSocketAddress("127.0.0.1", 0))
        val acceptor = Thread {
            try {
                dummy.accept().close()
                hits.incrementAndGet()
            } catch (_: Throwable) {
            }
        }
        acceptor.start()
        val previousHost = System.getProperty("https.proxyHost")
        val previousPort = System.getProperty("https.proxyPort")
        System.setProperty("https.proxyHost", "127.0.0.1")
        System.setProperty("https.proxyPort", dummy.localPort.toString())
        try {
            DisposableGateway().use { gw ->
                gw.start()
                client(gw).use { client ->
                    assertTrue(client.getStatus() is GatewayCallResult.Ok)
                    assertEquals(1, gw.snapshot().statusCount)
                }
            }
            Thread.sleep(100)
            assertEquals(0, hits.get())
        } finally {
            if (previousHost == null) System.clearProperty("https.proxyHost") else System.setProperty("https.proxyHost", previousHost)
            if (previousPort == null) System.clearProperty("https.proxyPort") else System.setProperty("https.proxyPort", previousPort)
            dummy.close()
        }
    }

    @Test
    fun missingTokenIs401Once() {
        DisposableGateway().use { gw ->
            gw.start()
            val bad = GatewayConfig(
                baseUrl = gw.baseUrl,
                pin = gw.cert.leafPin,
                pinKind = PinKind.LEAF_SHA256,
                authHeaderName = "Authorization",
                authHeaderValue = "Bearer wrong-token",
                timeouts = StageTimeouts.TEST
            )
            OracleGatewayClient(bad).use { client ->
                val result = client.getStatus()
                assertTrue(result is GatewayCallResult.Http)
                assertEquals(401, (result as GatewayCallResult.Http).status)
                assertEquals(1, gw.snapshot().unauthorizedCount)
                assertEquals(0, gw.snapshot().statusCount)
            }
        }
    }

    @Test
    fun statusValidationRejectsUnpairedVersionAndEpoch() {
        fun expect(mode: GatewayMode, code: String) {
            DisposableGateway().use { gw ->
                gw.start()
                gw.mode = mode
                client(gw).use { client ->
                    val result = client.getStatus()
                    assertTrue("$mode $result", result is GatewayCallResult.Transport)
                    assertEquals(code, (result as GatewayCallResult.Transport).code)
                }
            }
        }
        expect(GatewayMode.STATUS_UNPAIRED, GatewayErrors.STATUS_UNPAIRED)
        expect(GatewayMode.STATUS_VERSION_04, GatewayErrors.STATUS_VERSION_MISMATCH)
        expect(GatewayMode.STATUS_EPOCH_BLANK, GatewayErrors.STATUS_EPOCH_INVALID)
        expect(GatewayMode.STATUS_EPOCH_MISSING, GatewayErrors.STATUS_EPOCH_INVALID)
        expect(GatewayMode.STATUS_EPOCH_NON_STRING, GatewayErrors.STATUS_EPOCH_INVALID)
        expect(GatewayMode.STATUS_MALFORMED, GatewayErrors.STATUS_MALFORMED)
        expect(GatewayMode.STATUS_REMEMBERED_STRING, GatewayErrors.STATUS_MALFORMED)
        expect(GatewayMode.STATUS_BRAIN_WRONG_TYPE, GatewayErrors.STATUS_MALFORMED)
        expect(GatewayMode.STATUS_VOICE_WRONG_TYPE, GatewayErrors.STATUS_MALFORMED)
    }

    @Test
    fun transcribeChatSpeakHappyPathAndSingleAttempt() {
        DisposableGateway().use { gw ->
            gw.start()
            client(gw).use { client ->
                val status = client.getStatus() as GatewayCallResult.Ok
                val wav = SyntheticWav.utterance12s()
                assertEquals(384_044, wav.size)
                val transcript = client.transcribe("req-m2b-0001", wav) as GatewayCallResult.Ok
                assertEquals(SyntheticWav.TRANSCRIPT, transcript.value.text)
                val chat = client.chat("req-m2b-0001", transcript.value.text, status.value.epoch) as GatewayCallResult.Ok
                assertEquals(SyntheticWav.REPLY, chat.value.reply)
                val speechId = chat.value.usableSpeechId!!
                val spoken = client.speak("req-m2b-0001", speechId) as GatewayCallResult.Ok
                assertEquals(96_044, spoken.value.size)
                val snap = gw.snapshot()
                assertEquals(1, snap.statusCount)
                assertEquals(1, snap.transcribeCount)
                assertEquals(1, snap.chatCount)
                assertEquals(1, snap.speakCount)
                assertEquals(1, snap.chatRequestsById["req-m2b-0001"])
            }
        }
    }

    @Test
    fun tls11OnlyHandshakeFails() {
        DisposableGateway().use { gw ->
            gw.mode = GatewayMode.TLS11_ONLY
            gw.start()
            client(gw).use { client ->
                val result = client.getStatus()
                assertTrue(result is GatewayCallResult.Transport)
                assertEquals(0, gw.snapshot().statusCount)
            }
        }
    }

    private fun client(gw: DisposableGateway): OracleGatewayClient = OracleGatewayClient(
        GatewayConfig(
            baseUrl = gw.baseUrl,
            pin = gw.cert.leafPin,
            pinKind = PinKind.LEAF_SHA256,
            authHeaderName = "Authorization",
            authHeaderValue = "Bearer ${gw.token}",
            timeouts = StageTimeouts.TEST,
            connectTimeoutMs = 3_000L
        )
    )
}
