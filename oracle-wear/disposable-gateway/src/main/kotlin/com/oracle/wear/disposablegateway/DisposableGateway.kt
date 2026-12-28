package com.oracle.wear.disposablegateway

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

data class GatewayCountersSnapshot(
    val statusCount: Int,
    val transcribeCount: Int,
    val chatCount: Int,
    val speakCount: Int,
    val unauthorizedCount: Int,
    val redirectServedCount: Int,
    val redirectTargetHits: Int,
    val cleartextConnectionCount: Int,
    val tlsHandshakeFailureCount: Int,
    val cancelEndpointHits: Int,
    val chatRequestsById: Map<String, Int>,
    val speakRequestsBySpeechId: Map<String, Int>,
    val lastNegotiatedProtocol: String?
)

/**
 * Loopback-only disposable authenticated v0.5 gateway. Test harness only.
 * Never packaged into an APK. Uses synthetic audio and text exclusively.
 */
class DisposableGateway(
    val httpsPort: Int = 0,
    val cleartextPort: Int = 0,
    tokenBytes: ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }
) : AutoCloseable {
    val token: String = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes)
    val cert: EphemeralCert = GatewayCerts.generate()
    val wrongCert: EphemeralCert = GatewayCerts.generate(commonName = "oracle-wrong-cert")
    val expiredCert: EphemeralCert = GatewayCerts.expired()

    @Volatile
    var mode: GatewayMode = GatewayMode.NORMAL
    @Volatile
    var faultEndpoint: String = "/chat"
    @Volatile
    var epoch: String = "epoch-" + UUID.randomUUID().toString().take(8)
    @Volatile
    var speakHoldMs: Long = 5_000L
    @Volatile
    var chatHoldMs: Long = 5_000L
    @Volatile
    var hangMs: Long = 30_000L

    private val statusCount = AtomicInteger()
    private val transcribeCount = AtomicInteger()
    private val chatCount = AtomicInteger()
    private val speakCount = AtomicInteger()
    private val unauthorizedCount = AtomicInteger()
    private val redirectServedCount = AtomicInteger()
    private val redirectTargetHits = AtomicInteger()
    private val cleartextConnectionCount = AtomicInteger()
    private val tlsHandshakeFailureCount = AtomicInteger()
    private val cancelEndpointHits = AtomicInteger()
    private val chatById = ConcurrentHashMap<String, AtomicInteger>()
    private val speakById = ConcurrentHashMap<String, AtomicInteger>()
    private val storedChat = ConcurrentHashMap<String, Pair<String, String>>()
    @Volatile
    private var lastProtocol: String? = null
    @Volatile
    private var epochBumpArmed = false

    private val pool = Executors.newCachedThreadPool()
    private lateinit var httpsSocket: SSLServerSocket
    private lateinit var cleartextSocket: ServerSocket
    @Volatile
    private var running = false

    val boundHttpsPort: Int get() = httpsSocket.localPort
    val boundCleartextPort: Int get() = cleartextSocket.localPort
    val baseUrl: String get() = "https://127.0.0.1:$boundHttpsPort"

    fun start() {
        val protocols = if (mode == GatewayMode.TLS11_ONLY) arrayOf("TLSv1.1") else arrayOf("TLSv1.2", "TLSv1.3")
        val presented = presentedCert()
        val ctx = GatewayCerts.sslContext(presented, protocols)
        httpsSocket = ctx.serverSocketFactory.createServerSocket() as SSLServerSocket
        httpsSocket.reuseAddress = true
        httpsSocket.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), httpsPort))
        httpsSocket.enabledProtocols = protocols.filter { proto ->
            ctx.supportedSSLParameters.protocols.contains(proto) || proto == "TLSv1.1"
        }.toTypedArray().ifEmpty { protocols }
        try {
            httpsSocket.enabledProtocols = protocols
        } catch (_: Throwable) {
            // TLS 1.1 may be disabled by the JVM; the client-refusal test still holds.
        }
        cleartextSocket = ServerSocket()
        cleartextSocket.reuseAddress = true
        cleartextSocket.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), cleartextPort))
        running = true
        pool.execute { acceptLoop(httpsSocket, tls = true) }
        pool.execute { acceptLoop(cleartextSocket, tls = false) }
    }

    fun snapshot(): GatewayCountersSnapshot = GatewayCountersSnapshot(
        statusCount = statusCount.get(),
        transcribeCount = transcribeCount.get(),
        chatCount = chatCount.get(),
        speakCount = speakCount.get(),
        unauthorizedCount = unauthorizedCount.get(),
        redirectServedCount = redirectServedCount.get(),
        redirectTargetHits = redirectTargetHits.get(),
        cleartextConnectionCount = cleartextConnectionCount.get(),
        tlsHandshakeFailureCount = tlsHandshakeFailureCount.get(),
        cancelEndpointHits = cancelEndpointHits.get(),
        chatRequestsById = chatById.mapValues { it.value.get() },
        speakRequestsBySpeechId = speakById.mapValues { it.value.get() },
        lastNegotiatedProtocol = lastProtocol
    )

    fun reset() {
        statusCount.set(0)
        transcribeCount.set(0)
        chatCount.set(0)
        speakCount.set(0)
        unauthorizedCount.set(0)
        redirectServedCount.set(0)
        redirectTargetHits.set(0)
        cleartextConnectionCount.set(0)
        tlsHandshakeFailureCount.set(0)
        cancelEndpointHits.set(0)
        chatById.clear()
        speakById.clear()
        storedChat.clear()
        lastProtocol = null
        epochBumpArmed = false
        mode = GatewayMode.NORMAL
        faultEndpoint = "/chat"
    }

    fun countersJson(): String {
        val snap = snapshot()
        val chatIds = snap.chatRequestsById.entries.joinToString(",") { "\"${it.key}\":${it.value}" }
        val speakIds = snap.speakRequestsBySpeechId.entries.joinToString(",") { "\"${it.key}\":${it.value}" }
        return """{"statusCount":${snap.statusCount},"transcribeCount":${snap.transcribeCount},"chatCount":${snap.chatCount},"speakCount":${snap.speakCount},"unauthorizedCount":${snap.unauthorizedCount},"redirectServedCount":${snap.redirectServedCount},"redirectTargetHits":${snap.redirectTargetHits},"cleartextConnectionCount":${snap.cleartextConnectionCount},"tlsHandshakeFailureCount":${snap.tlsHandshakeFailureCount},"cancelEndpointHits":${snap.cancelEndpointHits},"chatRequestsById":{$chatIds},"speakRequestsBySpeechId":{$speakIds},"protocol":${snap.lastNegotiatedProtocol?.let { "\"$it\"" } ?: "null"}}"""
    }

    override fun close() {
        running = false
        try {
            httpsSocket.close()
        } catch (_: Throwable) {
        }
        try {
            cleartextSocket.close()
        } catch (_: Throwable) {
        }
        pool.shutdownNow()
    }

    private fun presentedCert(): EphemeralCert = when (mode) {
        GatewayMode.WRONG_CERT -> wrongCert
        GatewayMode.EXPIRED_CERT -> expiredCert
        else -> cert
    }

    private fun acceptLoop(server: ServerSocket, tls: Boolean) {
        while (running) {
            val socket = try {
                server.accept()
            } catch (_: Throwable) {
                break
            }
            pool.execute { handleClient(socket, tls) }
        }
    }

    private fun handleClient(socket: Socket, tls: Boolean) {
        socket.soTimeout = 60_000
        try {
            if (!tls) {
                cleartextConnectionCount.incrementAndGet()
                socket.close()
                return
            }
            val ssl = socket as SSLSocket
            try {
                ssl.startHandshake()
                lastProtocol = ssl.session.protocol
            } catch (_: Throwable) {
                tlsHandshakeFailureCount.incrementAndGet()
                ssl.close()
                return
            }
            serveHttp(ssl)
        } catch (_: Throwable) {
            try {
                socket.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun serveHttp(socket: Socket) {
        val input = BufferedInputStream(socket.getInputStream())
        val request = readRequest(input) ?: run {
            socket.close()
            return
        }
        val path = request.path.substringBefore('?')
        if (path == "/__test/redirect-target") {
            redirectTargetHits.incrementAndGet()
            writeResponse(socket, 200, "application/json", """{"ok":true}""".toByteArray())
            return
        }
        if (path.startsWith("/__test/")) {
            handleTest(socket, request, path)
            return
        }
        if (path.contains("cancel", ignoreCase = true)) {
            cancelEndpointHits.incrementAndGet()
            writeResponse(socket, 404, "application/json", """{"error":"no cancel"}""".toByteArray())
            return
        }
        if (!authorized(request)) {
            unauthorizedCount.incrementAndGet()
            writeResponse(socket, 401, "application/json", """{"error":"unauthorized"}""".toByteArray())
            return
        }
        if (mode == GatewayMode.REDIRECT_302 && path == faultEndpoint) {
            redirectServedCount.incrementAndGet()
            incrementStage(path)
            writeRedirect(socket)
            return
        }
        when (path) {
            "/status" -> handleStatus(socket)
            "/transcribe" -> handleTranscribe(socket, request)
            "/chat" -> handleChat(socket, request)
            "/speak" -> handleSpeak(socket, request)
            else -> writeResponse(socket, 404, "application/json", """{"error":"not found"}""".toByteArray())
        }
    }

    private fun handleTest(socket: Socket, request: HttpRequest, path: String) {
        when (path) {
            "/__test/counters" -> writeResponse(socket, 200, "application/json", countersJson().toByteArray())
            "/__test/reset" -> {
                reset()
                writeResponse(socket, 200, "application/json", """{"ok":true}""".toByteArray())
            }
            "/__test/mode" -> {
                val body = request.body.toString(StandardCharsets.UTF_8)
                val modeId = Regex("\"mode\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1) ?: body.trim()
                mode = GatewayMode.fromId(modeId)
                Regex("\"endpoint\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)?.let { faultEndpoint = it }
                writeResponse(socket, 200, "application/json", """{"mode":"${mode.id}"}""".toByteArray())
            }
            else -> writeResponse(socket, 404, "application/json", """{"error":"not found"}""".toByteArray())
        }
    }

    private fun handleStatus(socket: Socket) {
        statusCount.incrementAndGet()
        if (mode == GatewayMode.STAGE_HANG && faultEndpoint == "/status") {
            Thread.sleep(hangMs)
        }
        if (mode == GatewayMode.EPOCH_BUMP) {
            epochBumpArmed = true
        }
        val body = when (mode) {
            GatewayMode.STATUS_UNPAIRED ->
                """{"status":"unpaired","version":"0.5","epoch":"$epoch","remembered":true,"brain":"${SyntheticWav.BRAIN}","voice":"${SyntheticWav.VOICE}"}"""
            GatewayMode.STATUS_VERSION_04 ->
                """{"status":"paired","version":"0.4","epoch":"$epoch","remembered":true,"brain":"${SyntheticWav.BRAIN}","voice":"${SyntheticWav.VOICE}"}"""
            GatewayMode.STATUS_EPOCH_BLANK ->
                """{"status":"paired","version":"0.5","epoch":"","remembered":true,"brain":"${SyntheticWav.BRAIN}","voice":"${SyntheticWav.VOICE}"}"""
            GatewayMode.STATUS_EPOCH_MISSING ->
                """{"status":"paired","version":"0.5","remembered":true,"brain":"${SyntheticWav.BRAIN}","voice":"${SyntheticWav.VOICE}"}"""
            GatewayMode.STATUS_EPOCH_NON_STRING ->
                """{"status":"paired","version":"0.5","epoch":12,"remembered":true,"brain":"${SyntheticWav.BRAIN}","voice":"${SyntheticWav.VOICE}"}"""
            GatewayMode.STATUS_MALFORMED -> "{not-json"
            GatewayMode.STATUS_REMEMBERED_STRING ->
                """{"status":"paired","version":"0.5","epoch":"$epoch","remembered":"true","brain":"${SyntheticWav.BRAIN}","voice":"${SyntheticWav.VOICE}"}"""
            GatewayMode.STATUS_BRAIN_WRONG_TYPE ->
                """{"status":"paired","version":"0.5","epoch":"$epoch","remembered":true,"brain":1,"voice":"${SyntheticWav.VOICE}"}"""
            GatewayMode.STATUS_VOICE_WRONG_TYPE ->
                """{"status":"paired","version":"0.5","epoch":"$epoch","remembered":true,"brain":"${SyntheticWav.BRAIN}","voice":false}"""
            else ->
                """{"status":"paired","version":"0.5","epoch":"$epoch","remembered":true,"brain":"${SyntheticWav.BRAIN}","voice":"${SyntheticWav.VOICE}"}"""
        }
        writeResponse(socket, 200, "application/json", body.toByteArray())
    }

    private fun handleTranscribe(socket: Socket, request: HttpRequest) {
        transcribeCount.incrementAndGet()
        if (maybeHttpFault(socket, "/transcribe")) return
        if (mode == GatewayMode.STAGE_HANG && faultEndpoint == "/transcribe") {
            Thread.sleep(hangMs)
            return
        }
        val contentType = request.headers["content-type"].orEmpty()
        if (!contentType.startsWith("audio/wav")) {
            writeResponse(socket, 400, "application/json", """{"error":"bad content type"}""".toByteArray())
            return
        }
        val reject = SyntheticWav.parseUtterance(request.body)
        if (reject != null) {
            writeResponse(socket, 400, "application/json", """{"error":"$reject"}""".toByteArray())
            return
        }
        val text = when (mode) {
            GatewayMode.EMPTY_TRANSCRIPT -> "   "
            GatewayMode.LONG_TRANSCRIPT -> "x".repeat(1_801)
            else -> SyntheticWav.TRANSCRIPT
        }
        writeResponse(
            socket,
            200,
            "application/json",
            """{"text":${jsonString(text)},"server_ms":4}""".toByteArray()
        )
    }

    private fun handleChat(socket: Socket, request: HttpRequest) {
        val bodyText = request.body.toString(StandardCharsets.UTF_8)
        val requestId = jsonField(bodyText, "request_id")
        val message = jsonField(bodyText, "message")
        val reqEpoch = jsonField(bodyText, "epoch")
        chatCount.incrementAndGet()
        if (!requestId.isNullOrBlank()) {
            chatById.computeIfAbsent(requestId) { AtomicInteger() }.incrementAndGet()
        }
        if (mode == GatewayMode.DROP_AFTER_CHAT) {
            socket.close()
            return
        }
        if (mode == GatewayMode.LATE_CHAT) {
            Thread.sleep(chatHoldMs)
        }
        if (mode == GatewayMode.STAGE_HANG && faultEndpoint == "/chat") {
            Thread.sleep(hangMs)
            return
        }
        if (maybeHttpFault(socket, "/chat")) return
        if (mode == GatewayMode.CONFLICT_409) {
            writeResponse(socket, 409, "application/json", """{"error":"conflict"}""".toByteArray())
            return
        }
        if (message.isNullOrBlank() || message.trim().length !in 1..1_800) {
            writeResponse(socket, 400, "application/json", """{"error":"bad message"}""".toByteArray())
            return
        }
        if (requestId.isNullOrBlank() || !Regex("^[A-Za-z0-9_-]{10,80}$").matches(requestId)) {
            writeResponse(socket, 400, "application/json", """{"error":"bad request_id"}""".toByteArray())
            return
        }
        if (mode == GatewayMode.EPOCH_BUMP && epochBumpArmed) {
            epoch = "epoch-bumped"
            epochBumpArmed = false
        }
        if (reqEpoch != epoch) {
            writeResponse(socket, 409, "application/json", """{"error":"epoch"}""".toByteArray())
            return
        }
        val stored = storedChat[requestId]
        val reused: Boolean
        val reply: String
        if (stored != null) {
            if (stored.first != bodyText) {
                writeResponse(socket, 409, "application/json", """{"error":"conflict"}""".toByteArray())
                return
            }
            reused = true
            reply = stored.second
        } else {
            reused = mode == GatewayMode.REUSED
            reply = SyntheticWav.REPLY
            storedChat[requestId] = bodyText to reply
        }
        val speechJson = when (mode) {
            GatewayMode.SPEECH_NULL -> "null"
            GatewayMode.SPEECH_MISSING -> null
            GatewayMode.SPEECH_BLANK -> "\"  \""
            else -> "\"speech-$requestId\""
        }
        val payload = buildString {
            append("{")
            append("\"reply\":${jsonString(reply)},")
            append("\"voice\":${jsonString(SyntheticWav.VOICE)},")
            append("\"server_ms\":5,")
            append("\"reused\":$reused")
            if (speechJson != null) {
                append(",\"speech_id\":$speechJson")
            }
            append("}")
        }
        writeResponse(socket, 200, "application/json", payload.toByteArray())
    }

    private fun handleSpeak(socket: Socket, request: HttpRequest) {
        val bodyText = request.body.toString(StandardCharsets.UTF_8)
        val speechId = jsonField(bodyText, "speech_id").orEmpty()
        speakCount.incrementAndGet()
        if (speechId.isNotBlank()) {
            speakById.computeIfAbsent(speechId) { AtomicInteger() }.incrementAndGet()
        }
        when (mode) {
            GatewayMode.SPEAK_503 -> {
                writeResponse(socket, 503, "application/json", """{"error":"speak"}""".toByteArray())
                return
            }
            GatewayMode.SPEAK_401 -> {
                writeResponse(socket, 401, "application/json", """{"error":"speak"}""".toByteArray())
                return
            }
            GatewayMode.SPEAK_429 -> {
                writeResponse(socket, 429, "application/json", """{"error":"speak"}""".toByteArray())
                return
            }
            GatewayMode.SPEAK_TIMEOUT, GatewayMode.STAGE_HANG -> {
                if (mode == GatewayMode.STAGE_HANG && faultEndpoint != "/speak") {
                    // fall through
                } else {
                    Thread.sleep(if (mode == GatewayMode.SPEAK_TIMEOUT) speakHoldMs else hangMs)
                    if (mode == GatewayMode.STAGE_HANG) return
                }
            }
            GatewayMode.LATE_SPEAK -> Thread.sleep(speakHoldMs)
            GatewayMode.SPEAK_DROP -> {
                val wav = SyntheticWav.reply24k()
                val header = "HTTP/1.1 200 OK\r\nContent-Type: audio/wav\r\nContent-Length: ${wav.size}\r\nConnection: close\r\n\r\n"
                socket.getOutputStream().write(header.toByteArray())
                socket.getOutputStream().write(wav, 0, 16)
                socket.getOutputStream().flush()
                socket.close()
                return
            }
            GatewayMode.SPEAK_CORRUPT -> {
                writeResponse(socket, 200, "audio/wav", byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
                return
            }
            GatewayMode.SPEAK_OVERSIZE -> {
                writeResponse(socket, 200, "audio/wav", ByteArray(4_194_305) { 1 })
                return
            }
            GatewayMode.SPEAK_WRONG_RATE -> {
                writeResponse(socket, 200, "audio/wav", SyntheticWav.replyWrongRate())
                return
            }
            else -> Unit
        }
        writeResponse(socket, 200, "audio/wav", SyntheticWav.reply24k())
    }

    private fun maybeHttpFault(socket: Socket, endpoint: String): Boolean {
        if (faultEndpoint != endpoint) return false
        val code = when (mode) {
            GatewayMode.HTTP_401 -> 401
            GatewayMode.HTTP_429 -> 429
            GatewayMode.HTTP_400 -> 400
            GatewayMode.HTTP_503 -> 503
            else -> return false
        }
        writeResponse(socket, code, "application/json", """{"error":"$code"}""".toByteArray())
        return true
    }

    private fun incrementStage(path: String) {
        when (path) {
            "/status" -> statusCount.incrementAndGet()
            "/transcribe" -> transcribeCount.incrementAndGet()
            "/chat" -> chatCount.incrementAndGet()
            "/speak" -> speakCount.incrementAndGet()
        }
    }

    private fun authorized(request: HttpRequest): Boolean {
        val header = request.headers["authorization"] ?: return false
        return header == "Bearer $token"
    }

    private fun writeRedirect(socket: Socket) {
        val body = "redirect"
        val text = "HTTP/1.1 302 Found\r\nLocation: /__test/redirect-target\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
        socket.getOutputStream().write(text.toByteArray())
        socket.getOutputStream().flush()
        socket.close()
    }

    private fun writeResponse(socket: Socket, code: Int, contentType: String, body: ByteArray) {
        val reason = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            409 -> "Conflict"
            429 -> "Too Many Requests"
            503 -> "Service Unavailable"
            else -> "Error"
        }
        val header = "HTTP/1.1 $code $reason\r\nContent-Type: $contentType\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        val out = socket.getOutputStream()
        out.write(header.toByteArray())
        out.write(body)
        out.flush()
        socket.close()
    }

    private data class HttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray
    )

    private fun readRequest(input: BufferedInputStream): HttpRequest? {
        val headerBytes = ByteArrayOutputStream()
        var last4 = 0
        while (true) {
            val b = input.read()
            if (b < 0) return null
            headerBytes.write(b)
            last4 = ((last4 shl 8) or b) and 0xFFFFFFFF.toInt()
            if (headerBytes.size() >= 4 &&
                headerBytes.toByteArray().let { arr ->
                    arr.size >= 4 &&
                        arr[arr.size - 4] == '\r'.code.toByte() &&
                        arr[arr.size - 3] == '\n'.code.toByte() &&
                        arr[arr.size - 2] == '\r'.code.toByte() &&
                        arr[arr.size - 1] == '\n'.code.toByte()
                }
            ) {
                break
            }
            if (headerBytes.size() > 16_384) return null
        }
        val headerText = headerBytes.toString(StandardCharsets.US_ASCII)
        val lines = headerText.split("\r\n")
        if (lines.isEmpty()) return null
        val parts = lines[0].split(" ")
        if (parts.size < 2) return null
        val headers = mutableMapOf<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        val body = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(body, offset, length - offset)
            if (read < 0) break
            offset += read
        }
        return HttpRequest(parts[0], parts[1], headers, body)
    }

    companion object {
        fun jsonString(value: String): String = buildString {
            append('"')
            value.forEach { ch ->
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    else -> append(ch)
                }
            }
            append('"')
        }

        fun jsonField(body: String, key: String): String? {
            val regex = Regex("\"$key\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
            return regex.find(body)?.groupValues?.get(1)
        }
    }
}
