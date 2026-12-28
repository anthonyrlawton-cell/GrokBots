package com.oracle.wear.bridge

/**
 * Confirmed v0.5 media limits plus Milestone 2A proposal caps.
 * Do not round or reinterpret the confirmed values.
 */
object BridgeLimits {
    const val PROTOCOL_VERSION = 1
    const val CAPABILITY = "oracle_phone_bridge_v1"

    const val PATH_HELLO = "/oracle/v1/hello"
    const val PATH_STATUS = "/oracle/v1/status"
    const val PATH_EVENT = "/oracle/v1/event"
    const val PATH_CANCEL = "/oracle/v1/cancel"
    const val PATH_UTTERANCE_PREFIX = "/oracle/v1/utterance/"
    const val PATH_REPLY_PREFIX = "/oracle/v1/reply/"

    const val SAMPLE_RATE_UTTERANCE_HZ = 16_000
    const val SAMPLE_RATE_REPLY_HZ = 24_000
    const val CHANNELS_MONO = 1
    const val BITS_PER_SAMPLE = 16
    const val PCM_FORMAT_TAG = 1

    const val MAX_UTTERANCE_MS = 12_000L
    const val MAX_UTTERANCE_FRAMES = 192_000
    const val MAX_UTTERANCE_BYTES = 385_000
    const val MAX_REPLY_BYTES = 4_194_304
    const val CANONICAL_WAV_HEADER_BYTES = 44
    const val MAX_UTTERANCE_PCM_BYTES = MAX_UTTERANCE_FRAMES * 2

    const val CONTROL_MESSAGE_MAX_BYTES = 8_192
    const val CHANNEL_METADATA_MAX_BYTES = 2_048

    const val REQUEST_ID_PATTERN = "^[A-Za-z0-9_-]{10,80}$"
    const val CHAT_TEXT_MIN = 1
    const val CHAT_TEXT_MAX = 1_800

    const val SILENCE_MIN_MS = 300
    const val SILENCE_MIN_FRAMES = 4_800
    const val SILENCE_RMS_MIN = 150.0
    const val SILENCE_PEAK_MIN = 400

    const val FORMAT_UTTERANCE = "audio/wav;rate=16000;ch=1;pcm16le"
    const val FORMAT_REPLY_24K = "audio/wav;rate=24000;ch=1;pcm16le"
    const val FORMAT_REPLY_16K = "audio/wav;rate=16000;ch=1;pcm16le"
    const val FORMAT_JSON = "application/json"

    val REQUEST_ID_REGEX = Regex(REQUEST_ID_PATTERN)

    fun utterancePath(requestId: String): String = PATH_UTTERANCE_PREFIX + requestId
    fun replyPath(requestId: String): String = PATH_REPLY_PREFIX + requestId

    fun requestIdFromUtterancePath(path: String): String? =
        path.removePrefix(PATH_UTTERANCE_PREFIX).takeIf { path.startsWith(PATH_UTTERANCE_PREFIX) && it.isNotEmpty() }

    fun requestIdFromReplyPath(path: String): String? =
        path.removePrefix(PATH_REPLY_PREFIX).takeIf { path.startsWith(PATH_REPLY_PREFIX) && it.isNotEmpty() }

    fun isValidRequestId(requestId: String?): Boolean =
        !requestId.isNullOrBlank() && REQUEST_ID_REGEX.matches(requestId)

    fun replyFormatForRate(sampleRateHz: Int): String = when (sampleRateHz) {
        SAMPLE_RATE_REPLY_HZ -> FORMAT_REPLY_24K
        SAMPLE_RATE_UTTERANCE_HZ -> FORMAT_REPLY_16K
        else -> "audio/wav;rate=$sampleRateHz;ch=1;pcm16le"
    }
}
