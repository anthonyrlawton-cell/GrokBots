package com.oracle.wear.disposablegateway

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.cert.X509Certificate

class DisposableGatewaySelfTest {
    @Test
    fun bindsLoopbackAndServesPairedStatus() {
        DisposableGateway().use { gw ->
            gw.start()
            val body = httpsGet(gw, "/status")
            assertTrue(body.contains("\"status\":\"paired\""))
            assertTrue(body.contains("\"version\":\"0.5\""))
            assertEquals(1, gw.snapshot().statusCount)
            assertTrue(gw.boundHttpsPort > 0)
        }
    }

    @Test
    fun missingTokenIs401() {
        DisposableGateway().use { gw ->
            gw.start()
            val body = httpsGet(gw, "/status", auth = false)
            assertTrue(body.contains("401") || gw.snapshot().unauthorizedCount == 1)
            assertEquals(1, gw.snapshot().unauthorizedCount)
            assertEquals(0, gw.snapshot().statusCount)
        }
    }

    @Test
    fun cleartextProbeCountsConnections() {
        DisposableGateway().use { gw ->
            gw.start()
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", gw.boundCleartextPort), 1_000)
            }
            Thread.sleep(50)
            assertEquals(1, gw.snapshot().cleartextConnectionCount)
        }
    }

    private fun httpsGet(gw: DisposableGateway, path: String, auth: Boolean = true): String {
        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, trustAll, null)
        val socket = ctx.socketFactory.createSocket() as SSLSocket
        socket.connect(InetSocketAddress("127.0.0.1", gw.boundHttpsPort), 2_000)
        socket.startHandshake()
        val authLine = if (auth) "Authorization: Bearer ${gw.token}\r\n" else ""
        val req = "GET $path HTTP/1.1\r\nHost: 127.0.0.1\r\n${authLine}Connection: close\r\n\r\n"
        socket.outputStream.write(req.toByteArray())
        socket.outputStream.flush()
        val response = socket.inputStream.readBytes().toString(Charsets.UTF_8)
        socket.close()
        return response
    }
}
