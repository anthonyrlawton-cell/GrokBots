package com.oracle.wear.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WavAndGuardTest {
    @Test
    fun utteranceWavHasCanonicalHeaderFields() {
        val pcm = SyntheticAudio.voicedUtterancePcm(800)
        val wav = WavCodec.encodeUtteranceWav(pcm)
        val parsed = WavCodec.parseUtterance(wav) as WavParseResult.Ok
        assertEquals(1, parsed.format.audioFormatTag)
        assertEquals(1, parsed.format.channels)
        assertEquals(16_000, parsed.format.sampleRateHz)
        assertEquals(16, parsed.format.bitsPerSample)
        assertEquals(44, parsed.format.dataOffset)
        assertEquals(pcm.size, parsed.format.dataSize)
        assertEquals(384_044, WavCodec.encodeUtteranceWav(ByteArray(BridgeLimits.MAX_UTTERANCE_PCM_BYTES)).size)
    }

    @Test
    fun chunkWalkerFindsDataAfterExtraChunk() {
        val wav = WavCodec.encodeReplyWav(SyntheticAudio.sinePcm(200, 24_000), 24_000)
        val withJunk = WavCodec.withExtraChunk(wav, "JUNK", byteArrayOf(9, 9, 9))
        val parsed = WavCodec.parseReply(withJunk) as WavParseResult.Ok
        assertEquals(24_000, parsed.format.sampleRateHz)
        assertTrue(parsed.format.dataOffset > 44)
        assertEquals(parsed.format.dataSize, parsed.pcm.size)
    }

    @Test
    fun zeroLengthChunkAdvancesToChunkData() {
        val wav = WavCodec.encodeReplyWav(SyntheticAudio.sinePcm(80, 24_000), 24_000)
        val withEmpty = WavCodec.withExtraChunk(wav, "JUNK", ByteArray(0))
        val parsed = WavCodec.parseReply(withEmpty) as WavParseResult.Ok
        assertEquals(24_000, parsed.format.sampleRateHz)
        assertTrue(parsed.format.dataOffset > 44)
    }

    @Test
    fun replyParserAccepts16kAnd24kAndRejectsBadFormats() {
        assertTrue(WavCodec.parseReply(SyntheticAudio.replyWav24k()) is WavParseResult.Ok)
        assertTrue(WavCodec.parseReply(SyntheticAudio.replyWav16k()) is WavParseResult.Ok)
        assertTrue(WavCodec.parseReply(byteArrayOf(1, 2, 3)) is WavParseResult.Rejected)
        val stereo = WavCodec.encodeReplyWav(SyntheticAudio.sinePcm(100, 24_000), 24_000).clone()
        stereo[22] = 2
        assertTrue(WavCodec.parseReply(stereo) is WavParseResult.Rejected)
        val truncated = SyntheticAudio.replyWav24k().copyOf(40)
        assertTrue(WavCodec.parseReply(truncated) is WavParseResult.Rejected)
        val oversize = ByteArray(BridgeLimits.MAX_REPLY_BYTES + 1)
        assertEquals("oversize", (WavCodec.parseReply(oversize) as WavParseResult.Rejected).reason)
    }

    @Test
    fun twelveSecondBoundaryFramesAndBytes() {
        val exact = ByteArray(BridgeLimits.MAX_UTTERANCE_PCM_BYTES)
        // fill with a tone so silence guard is not the subject of this test
        val tone = SyntheticAudio.voicedUtterancePcm(12_000)
        assertEquals(BridgeLimits.MAX_UTTERANCE_FRAMES, tone.size / 2)
        val wav = WavCodec.encodeUtteranceWav(tone)
        assertTrue(wav.size <= BridgeLimits.MAX_UTTERANCE_BYTES)
        assertTrue(WavCodec.parseUtterance(wav) is WavParseResult.Ok)
        val tooMany = WavCodec.encodeUtteranceWav(ByteArray(BridgeLimits.MAX_UTTERANCE_PCM_BYTES + 2) { 1 })
        assertTrue(WavCodec.parseUtterance(tooMany) is WavParseResult.Rejected)
        assertEquals(192_000, BridgeLimits.MAX_UTTERANCE_FRAMES)
        assertEquals(385_000, BridgeLimits.MAX_UTTERANCE_BYTES)
        exact.size
    }

    @Test
    fun silenceAndShortClipRejected() {
        assertEquals("too_short", UtteranceGuard.rejectReason(SyntheticAudio.voicedUtterancePcm(200)))
        assertEquals("rms_low", UtteranceGuard.rejectReason(SyntheticAudio.silentUtterancePcm(800)))
        val quiet = ByteArray(BridgeLimits.SILENCE_MIN_FRAMES * 2)
        for (i in quiet.indices step 2) {
            quiet[i] = 50
        }
        assertTrue(UtteranceGuard.isRejected(quiet))
        assertEquals(null, UtteranceGuard.rejectReason(SyntheticAudio.voicedUtterancePcm(800)))
    }

    @Test
    fun requestIdFormatAndUuidShape() {
        assertTrue(BridgeLimits.isValidRequestId("abc1234567"))
        assertTrue(BridgeLimits.isValidRequestId(java.util.UUID.randomUUID().toString()))
        assertTrue(!BridgeLimits.isValidRequestId("short"))
        assertTrue(!BridgeLimits.isValidRequestId("bad id with spaces"))
    }

    @Test
    fun channelCapAbortsWhenExceeded() {
        val payload = ByteArray(BridgeLimits.MAX_UTTERANCE_BYTES + 8) { 7 }
        val meta = BridgeEnvelope(
            protocolVersion = 1,
            type = "utterance_meta",
            senderNodeId = "w",
            authorizedNodeId = "p",
            sessionHandle = "s",
            requestId = "abcdefghij",
            payloadLength = payload.size,
            payloadFormat = BridgeLimits.FORMAT_UTTERANCE
        )
        val framed = ChannelFraming.encode(meta, payload)
        try {
            ChannelFraming.decode(framed, BridgeLimits.MAX_UTTERANCE_BYTES)
            throw AssertionError("expected cap")
        } catch (cap: ChannelCapExceeded) {
            assertTrue(cap.received > BridgeLimits.MAX_UTTERANCE_BYTES)
        }
    }
}
