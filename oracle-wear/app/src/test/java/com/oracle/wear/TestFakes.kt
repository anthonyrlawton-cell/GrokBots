package com.oracle.wear

import com.oracle.wear.audio.MicCapture
import com.oracle.wear.audio.PcmAudio
import com.oracle.wear.audio.SpeechPlayer
import com.oracle.wear.audio.VolumePort
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class FakeMicCapture(
    var payload: ByteArray = PcmAudio.voicedUtterance()
) : MicCapture {
    private val _rms = MutableStateFlow(0f)
    override val rms: StateFlow<Float> = _rms
    private val _capturedFrames = MutableStateFlow(0)
    override val capturedFrames: StateFlow<Int> = _capturedFrames
    override var isCapturing: Boolean = false
        private set
    var startCount = 0
    var stopCount = 0
    var abortCount = 0

    override suspend fun start() {
        startCount++
        isCapturing = true
        _capturedFrames.value = payload.size / 2
        _rms.value = if (payload.isEmpty()) 0f else PcmAudio.rms(payload)
    }

    override suspend fun stop(): ByteArray {
        stopCount++
        isCapturing = false
        _rms.value = 0f
        return payload
    }

    override fun abort() {
        abortCount++
        isCapturing = false
        _rms.value = 0f
        _capturedFrames.value = 0
    }

    fun setLevel(value: Float) {
        _rms.value = value
    }
}

class FakeSpeechPlayer(
    private val playDurationMs: Long = 1_200L
) : SpeechPlayer {
    private val _envelope = MutableStateFlow(0f)
    override val envelope: StateFlow<Float> = _envelope
    override var isPlaying: Boolean = false
        private set
    override var lastPlaybackPath: String = "fake"
        private set
    var playCount = 0
    var stopCount = 0
    var lastStopAtMs: Long = 0L
    var lastPlayAtMs: Long = 0L
    var lastPayloadSize: Int = 0
    var lastPayload: ByteArray? = null
    var lastRateHz: Int = 0
    var mutedFlag: Boolean = false

    override fun setMuted(muted: Boolean) {
        mutedFlag = muted
        if (muted && isPlaying) stop()
    }

    override suspend fun play(audioBytes: ByteArray) {
        lastPayloadSize = audioBytes.size
        lastPayload = audioBytes
        lastRateHz = (com.oracle.wear.bridge.WavCodec.parseReply(audioBytes) as? com.oracle.wear.bridge.WavParseResult.Ok)
            ?.format?.sampleRateHz ?: 0
        playCount++
        isPlaying = true
        lastPlayAtMs = System.currentTimeMillis()
        _envelope.value = 0.4f
        try {
            delay(playDurationMs)
        } finally {
            isPlaying = false
            _envelope.value = 0f
        }
    }

    override fun stop() {
        stopCount++
        lastStopAtMs = System.currentTimeMillis()
        isPlaying = false
        _envelope.value = 0f
    }
}

class FakeVolumePort(initial: Int = 70) : VolumePort {
    private var percent = initial
    override fun mediaPercent(): Int = percent
    override fun setMediaPercent(percent: Int) {
        this.percent = percent.coerceIn(0, 100)
    }
}
