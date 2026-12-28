package com.oracle.wear.phonebridge.gateway

import com.oracle.wear.bridge.JsonLite
import com.oracle.wear.bridge.bool
import com.oracle.wear.bridge.str

data class GatewayStatus(
    val status: String,
    val version: String,
    val epoch: String,
    val remembered: Boolean,
    val brain: String,
    val voice: String
)

object GatewayStatusParser {
    fun parse(httpStatus: Int, body: String): GatewayCallResult<GatewayStatus> {
        if (httpStatus != 200) {
            return GatewayCallResult.Http(httpStatus)
        }
        val map = JsonLite.decodeObjectOrNull(body)
            ?: return GatewayCallResult.Transport(GatewayErrors.STATUS_MALFORMED)
        val status = map.str("status")
        val version = map.str("version")
        val epochValue = map["epoch"]
        val remembered = map.bool("remembered")
        val brain = map.str("brain")
        val voice = map.str("voice")
        if (status == null || version == null || remembered == null || brain == null || voice == null) {
            if (epochValue != null && epochValue !is String) {
                return GatewayCallResult.Transport(GatewayErrors.STATUS_EPOCH_INVALID)
            }
            if (status != null && status != "paired") {
                return GatewayCallResult.Transport(GatewayErrors.STATUS_UNPAIRED)
            }
            if (version != null && version != "0.5") {
                return GatewayCallResult.Transport(GatewayErrors.STATUS_VERSION_MISMATCH)
            }
            return GatewayCallResult.Transport(GatewayErrors.STATUS_MALFORMED)
        }
        if (status != "paired") {
            return GatewayCallResult.Transport(GatewayErrors.STATUS_UNPAIRED)
        }
        if (version != "0.5") {
            return GatewayCallResult.Transport(GatewayErrors.STATUS_VERSION_MISMATCH)
        }
        val epoch = epochValue as? String
        if (epoch == null || epoch.trim().isEmpty()) {
            return GatewayCallResult.Transport(GatewayErrors.STATUS_EPOCH_INVALID)
        }
        return GatewayCallResult.Ok(
            GatewayStatus(
                status = status,
                version = version,
                epoch = epoch,
                remembered = remembered,
                brain = brain,
                voice = voice
            )
        )
    }
}

data class TranscribeResponse(val text: String, val serverMs: Long)

data class ChatResponse(
    val reply: String,
    val voice: String?,
    val serverMs: Long,
    val reused: Boolean,
    val speechIdRaw: Any?,
    val speechIdPresent: Boolean
) {
    val usableSpeechId: String?
        get() {
            val value = speechIdRaw as? String ?: return null
            return value.trim().takeIf { it.isNotEmpty() }
        }
}
