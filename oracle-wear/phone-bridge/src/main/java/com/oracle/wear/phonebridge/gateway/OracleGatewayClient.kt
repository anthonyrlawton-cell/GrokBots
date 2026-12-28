package com.oracle.wear.phonebridge.gateway

import com.oracle.wear.bridge.BridgeLimits
import com.oracle.wear.bridge.JsonLite
import com.oracle.wear.bridge.WavCodec
import com.oracle.wear.bridge.WavParseResult
import com.oracle.wear.bridge.bool
import com.oracle.wear.bridge.long
import com.oracle.wear.bridge.str
import okhttp3.Call
import okhttp3.ConnectionSpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.TlsVersion
import java.io.IOException
import java.net.Proxy
import java.security.cert.CertificateException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * HTTPS-only, pinned-cert, single-attempt client for the confirmed v0.5 endpoints.
 * Never follows redirects, never uses a proxy, never retries.
 */
class OracleGatewayClient(
    config: GatewayConfig
) : AutoCloseable {
    val config: GatewayConfig = config.validated()
    private val tls = PinnedTls.create(this.config)
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val wavType = "audio/wav".toMediaType()
    private val inFlight = ConcurrentHashMap<String, Call>()

    val http: OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .cache(null)
        .connectTimeout(this.config.connectTimeoutMs, TimeUnit.MILLISECONDS)
        .connectionSpecs(
            listOf(
                ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
                    .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
                    .build()
            )
        )
        .sslSocketFactory(tls.socketFactory, tls.trustManager)
        .hostnameVerifier(SanHostnameVerifier)
        .build()

    fun getStatus(): GatewayCallResult<GatewayStatus> {
        val raw = execute("status", "status", config.timeouts.transcribeMs) {
            Request.Builder()
                .url(url("/status"))
                .get()
                .header(config.authHeaderName, config.authHeaderValue)
                .build()
        }
        return when (raw) {
            is RawResult.Http -> {
                if (raw.status != 200) GatewayCallResult.Http(raw.status)
                else GatewayStatusParser.parse(raw.status, raw.bodyText)
            }
            is RawResult.Fail -> GatewayCallResult.Transport(raw.code, raw.timedOut)
        }
    }

    fun transcribe(requestId: String, wav: ByteArray): GatewayCallResult<TranscribeResponse> {
        val raw = execute(requestId, "transcribe", config.timeouts.transcribeMs) {
            Request.Builder()
                .url(url("/transcribe"))
                .post(wav.toRequestBody(wavType))
                .header("Content-Type", "audio/wav")
                .header(config.authHeaderName, config.authHeaderValue)
                .build()
        }
        return when (raw) {
            is RawResult.Http -> {
                if (raw.status != 200) GatewayCallResult.Http(raw.status)
                else {
                    val map = JsonLite.decodeObjectOrNull(raw.bodyText)
                    val text = map?.str("text")
                    if (text == null) GatewayCallResult.Transport(GatewayErrors.STATUS_MALFORMED)
                    else GatewayCallResult.Ok(TranscribeResponse(text, map.long("server_ms") ?: 0L))
                }
            }
            is RawResult.Fail -> GatewayCallResult.Transport(raw.code, raw.timedOut)
        }
    }

    fun chat(requestId: String, message: String, epoch: String): GatewayCallResult<ChatResponse> {
        val payload = JsonLite.encode(
            mapOf(
                "message" to message,
                "request_id" to requestId,
                "epoch" to epoch
            )
        )
        val raw = execute(requestId, "chat", config.timeouts.chatMs) {
            Request.Builder()
                .url(url("/chat"))
                .post(payload.toRequestBody(jsonType))
                .header("Content-Type", "application/json")
                .header(config.authHeaderName, config.authHeaderValue)
                .build()
        }
        return when (raw) {
            is RawResult.Http -> {
                if (raw.status != 200) {
                    val reason = if (raw.status == 409) classify409(raw.bodyText) else null
                    GatewayCallResult.Http(raw.status, reason)
                } else {
                    val map = JsonLite.decodeObjectOrNull(raw.bodyText)
                    val reply = map?.str("reply")
                    if (map == null || reply == null) {
                        GatewayCallResult.Transport(GatewayErrors.STATUS_MALFORMED)
                    } else {
                        GatewayCallResult.Ok(
                            ChatResponse(
                                reply = reply,
                                voice = map.str("voice"),
                                serverMs = map.long("server_ms") ?: 0L,
                                reused = map.bool("reused") ?: false,
                                speechIdRaw = map["speech_id"],
                                speechIdPresent = map.containsKey("speech_id")
                            )
                        )
                    }
                }
            }
            is RawResult.Fail -> GatewayCallResult.Transport(raw.code, raw.timedOut)
        }
    }

    fun speak(requestId: String, speechId: String): GatewayCallResult<ByteArray> {
        val payload = JsonLite.encode(mapOf("speech_id" to speechId))
        val raw = execute(requestId, "speak", config.timeouts.speakMs, maxBytes = BridgeLimits.MAX_REPLY_BYTES) {
            Request.Builder()
                .url(url("/speak"))
                .post(payload.toRequestBody(jsonType))
                .header("Content-Type", "application/json")
                .header(config.authHeaderName, config.authHeaderValue)
                .build()
        }
        return when (raw) {
            is RawResult.Http -> {
                if (raw.status != 200) GatewayCallResult.Http(raw.status)
                else {
                    when (WavCodec.parseReply(raw.bodyBytes)) {
                        is WavParseResult.Ok -> GatewayCallResult.Ok(raw.bodyBytes)
                        is WavParseResult.Rejected -> GatewayCallResult.Transport(GatewayErrors.SPEAK_FAILED)
                    }
                }
            }
            is RawResult.Fail -> GatewayCallResult.Transport(
                if (raw.timedOut) GatewayErrors.SPEAK_TIMEOUT else raw.code,
                raw.timedOut
            )
        }
    }

    fun cancel(requestId: String) {
        inFlight.remove(requestId)?.cancel()
        inFlight.keys.filter { it.startsWith("$requestId:") }.forEach { key ->
            inFlight.remove(key)?.cancel()
        }
    }

    fun negotiatedProtocolHint(): String? = null

    override fun close() {
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
        http.dispatcher.executorService.shutdown()
        http.connectionPool.evictAll()
    }

    private fun url(path: String): String = config.baseUrl.trimEnd('/') + path

    private fun classify409(body: String): String {
        val lower = body.lowercase()
        return if (lower.contains("conflict") && !lower.contains("epoch")) {
            GatewayErrors.REQUEST_ID_CONFLICT
        } else {
            GatewayErrors.EPOCH_MISMATCH
        }
    }

    private sealed class RawResult {
        data class Http(val status: Int, val bodyBytes: ByteArray, val bodyText: String) : RawResult()
        data class Fail(val code: String, val timedOut: Boolean) : RawResult()
    }

    private fun execute(
        requestId: String,
        stage: String,
        timeoutMs: Long,
        maxBytes: Int = 1_000_000,
        builder: () -> Request
    ): RawResult {
        val client = http.newBuilder()
            .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
        val call = client.newCall(builder())
        val key = "$requestId:$stage"
        inFlight[key] = call
        inFlight[requestId] = call
        return try {
            call.execute().use { response ->
                if (response.code in 300..399) {
                    return RawResult.Fail(GatewayErrors.GATEWAY_REDIRECT_REJECTED, false)
                }
                val bytes = readBounded(response.body?.byteStream(), maxBytes)
                    ?: return RawResult.Fail(GatewayErrors.SPEAK_FAILED, false)
                RawResult.Http(response.code, bytes, bytes.toString(Charsets.UTF_8))
            }
        } catch (e: Exception) {
            RawResult.Fail(mapException(e), isTimeout(e) || call.isCanceled() && isTimeout(e))
        } finally {
            inFlight.remove(key)
            inFlight.remove(requestId, call)
        }
    }

    private fun readBounded(input: java.io.InputStream?, cap: Int): ByteArray? {
        if (input == null) return ByteArray(0)
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8_192)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read < 0) break
            total += read
            if (total > cap) return null
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun mapException(e: Exception): String {
        var cursor: Throwable? = e
        while (cursor != null) {
            when (cursor) {
                is SSLPeerUnverifiedException -> {
                    val msg = cursor.message.orEmpty().lowercase()
                    return if (msg.contains("pin") || msg.contains("mismatch")) {
                        GatewayErrors.TLS_PIN_MISMATCH
                    } else {
                        GatewayErrors.TLS_CERT_INVALID
                    }
                }
                is SSLHandshakeException -> {
                    val msg = (cursor.message.orEmpty() + (cursor.cause?.message ?: "")).lowercase()
                    return if (msg.contains("pin") || msg.contains("mismatch")) {
                        GatewayErrors.TLS_PIN_MISMATCH
                    } else {
                        GatewayErrors.TLS_CERT_INVALID
                    }
                }
                is CertificateException -> return GatewayErrors.TLS_CERT_INVALID
            }
            cursor = cursor.cause
        }
        if (isTimeout(e)) return "TIMEOUT"
        return "CONNECTION_LOST"
    }

    private fun isTimeout(e: Exception): Boolean {
        val text = generateSequence<Throwable>(e) { it.cause }.joinToString(" ") { it.javaClass.name + it.message.orEmpty() }
        return text.contains("timeout", ignoreCase = true) ||
            text.contains("timed out", ignoreCase = true) ||
            e is java.io.InterruptedIOException ||
            e is java.net.SocketTimeoutException
    }
}
