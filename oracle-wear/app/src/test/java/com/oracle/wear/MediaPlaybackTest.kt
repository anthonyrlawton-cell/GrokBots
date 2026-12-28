package com.oracle.wear

import com.oracle.wear.audio.AndroidSpeechPlayer
import com.oracle.wear.bridge.SyntheticAudio
import com.oracle.wear.bridge.WavCodec
import com.oracle.wear.bridge.WavParseResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaPlaybackTest {
    @Test
    fun twentyFourKhzReplyParsesForNativePlayback() {
        val wav = SyntheticAudio.replyWav24k()
        val parsed = WavCodec.parseReply(wav) as WavParseResult.Ok
        assertEquals(24_000, parsed.format.sampleRateHz)
        assertEquals(1, parsed.format.channels)
        assertEquals(16, parsed.format.bitsPerSample)
    }

    @Test
    fun deterministicResamplerChangesFrameCount() {
        val pcm24 = SyntheticAudio.sinePcm(100, 24_000)
        val pcm16 = AndroidSpeechPlayer.resamplePcm16(pcm24, 24_000, 16_000)
        val inFrames = pcm24.size / 2
        val outFrames = pcm16.size / 2
        assertTrue(outFrames < inFrames)
        assertEquals(((inFrames.toLong() * 16_000) / 24_000).toInt(), outFrames)
    }
}
