package com.oracle.wear.bridge

data class BridgeEnvelope(
    val protocolVersion: Int?,
    val type: String?,
    val senderNodeId: String?,
    val authorizedNodeId: String?,
    val sessionHandle: String?,
    val requestId: String?,
    val payloadLength: Int?,
    val payloadFormat: String?,
    val extras: Map<String, Any?> = emptyMap()
) {
    fun toJsonBytes(): ByteArray = JsonLite.encode(toMap()).toByteArray(Charsets.UTF_8)

    fun toMap(): Map<String, Any?> {
        val map = linkedMapOf<String, Any?>(
            "protocolVersion" to protocolVersion,
            "type" to type,
            "senderNodeId" to senderNodeId,
            "authorizedNodeId" to authorizedNodeId,
            "sessionHandle" to sessionHandle,
            "requestId" to requestId,
            "payloadLength" to payloadLength,
            "payloadFormat" to payloadFormat
        )
        extras.forEach { (k, v) -> if (k !in map) map[k] = v }
        return map
    }

    companion object {
        val KNOWN_TYPES = setOf(
            "hello",
            "hello_ack",
            "status",
            "status_ack",
            "event",
            "cancel",
            "utterance_meta",
            "reply_meta"
        )

        val ACTION_TYPES = setOf(
            "action",
            "command",
            "shell",
            "launch",
            "settings",
            "device_action",
            "control"
        )

        fun fromJson(bytes: ByteArray): BridgeEnvelope? {
            val map = JsonLite.decodeObjectOrNull(bytes.toString(Charsets.UTF_8)) ?: return null
            return fromMap(map)
        }

        fun fromMap(map: Map<String, Any?>): BridgeEnvelope {
            val extras = map.filterKeys {
                it !in setOf(
                    "protocolVersion",
                    "type",
                    "senderNodeId",
                    "authorizedNodeId",
                    "sessionHandle",
                    "requestId",
                    "payloadLength",
                    "payloadFormat"
                )
            }
            return BridgeEnvelope(
                protocolVersion = map.int("protocolVersion"),
                type = map.str("type"),
                senderNodeId = map.str("senderNodeId"),
                authorizedNodeId = map.str("authorizedNodeId"),
                sessionHandle = map.str("sessionHandle"),
                requestId = map.str("requestId"),
                payloadLength = map.int("payloadLength"),
                payloadFormat = map.str("payloadFormat"),
                extras = extras
            )
        }

        fun hello(
            senderNodeId: String,
            authorizedNodeId: String?,
            protocolVersion: Int = BridgeLimits.PROTOCOL_VERSION
        ): BridgeEnvelope = BridgeEnvelope(
            protocolVersion = protocolVersion,
            type = "hello",
            senderNodeId = senderNodeId,
            authorizedNodeId = authorizedNodeId,
            sessionHandle = null,
            requestId = null,
            payloadLength = 0,
            payloadFormat = BridgeLimits.FORMAT_JSON
        )
    }
}

enum class EnvelopeRejectReason {
    PROTOCOL_MISMATCH,
    UNAUTHORIZED_NODE,
    UNKNOWN_SESSION,
    STALE_REQUEST,
    LENGTH_MISMATCH,
    UNSUPPORTED_FORMAT,
    ACTION_COMMAND,
    INVALID_REQUEST_ID,
    UNKNOWN_TYPE,
    OVERSIZE
}

data class EnvelopeCheck(
    val accepted: Boolean,
    val reason: EnvelopeRejectReason? = null,
    val logName: String? = null
)

object EnvelopeValidator {
    fun isActionCommand(envelope: BridgeEnvelope, raw: Map<String, Any?>? = null): Boolean {
        val type = envelope.type?.lowercase().orEmpty()
        if (type in BridgeEnvelope.ACTION_TYPES) return true
        val blob = buildString {
            append(type)
            envelope.extras.values.forEach { append(' ').append(it?.toString().orEmpty()) }
            raw?.values?.forEach { append(' ').append(it?.toString().orEmpty()) }
        }.lowercase()
        val needles = listOf(
            "device action",
            "shell command",
            "launch app",
            "change setting",
            "reboot",
            "install package",
            "execute:"
        )
        return needles.any { blob.contains(it) }
    }

    fun validateControl(
        envelope: BridgeEnvelope,
        actualSenderNodeId: String,
        storedAuthorizedNodeId: String?,
        knownSessionHandle: String?,
        requireSession: Boolean,
        actualPayloadLength: Int,
        maxBytes: Int = BridgeLimits.CONTROL_MESSAGE_MAX_BYTES,
        rawSize: Int
    ): EnvelopeCheck {
        if (rawSize > maxBytes) {
            return EnvelopeCheck(false, EnvelopeRejectReason.OVERSIZE, "control_oversize")
        }
        if (envelope.protocolVersion != BridgeLimits.PROTOCOL_VERSION) {
            return EnvelopeCheck(false, EnvelopeRejectReason.PROTOCOL_MISMATCH, "protocol_mismatch")
        }
        if (isActionCommand(envelope)) {
            return EnvelopeCheck(false, EnvelopeRejectReason.ACTION_COMMAND, "action_command_rejected")
        }
        val type = envelope.type
        if (type.isNullOrBlank() || type !in BridgeEnvelope.KNOWN_TYPES) {
            return EnvelopeCheck(false, EnvelopeRejectReason.UNKNOWN_TYPE, "unknown_type")
        }
        if (storedAuthorizedNodeId != null && actualSenderNodeId != storedAuthorizedNodeId) {
            return EnvelopeCheck(false, EnvelopeRejectReason.UNAUTHORIZED_NODE, "unauthorized_node")
        }
        if (requireSession) {
            if (envelope.sessionHandle.isNullOrBlank() || envelope.sessionHandle != knownSessionHandle) {
                return EnvelopeCheck(false, EnvelopeRejectReason.UNKNOWN_SESSION, "unknown_session")
            }
        }
        if (envelope.payloadLength != null && envelope.payloadLength != actualPayloadLength) {
            return EnvelopeCheck(false, EnvelopeRejectReason.LENGTH_MISMATCH, "payload_length_mismatch")
        }
        if (envelope.payloadFormat != null &&
            envelope.payloadFormat != BridgeLimits.FORMAT_JSON &&
            envelope.payloadFormat != BridgeLimits.FORMAT_UTTERANCE &&
            envelope.payloadFormat != BridgeLimits.FORMAT_REPLY_24K &&
            envelope.payloadFormat != BridgeLimits.FORMAT_REPLY_16K
        ) {
            return EnvelopeCheck(false, EnvelopeRejectReason.UNSUPPORTED_FORMAT, "unsupported_format")
        }
        val requestId = envelope.requestId
        if (requestId != null && !BridgeLimits.isValidRequestId(requestId)) {
            return EnvelopeCheck(false, EnvelopeRejectReason.INVALID_REQUEST_ID, "invalid_request_id")
        }
        return EnvelopeCheck(true)
    }
}
