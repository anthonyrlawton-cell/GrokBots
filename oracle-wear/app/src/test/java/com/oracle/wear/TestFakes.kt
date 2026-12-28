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
    override var isCapturing: Boolean = false
        private set
    var startCount = 0
    var stopCount = 0
    var abortCount = 0

    override suspend fun start() {
        startCount++
        isCapturing = true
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
    var playCount = 0
    var stopCount = 0
    var lastStopAtMs: Long = 0L
    var lastPlayAtMs: Long = 0L

    override suspend fun play(pcm16le: ByteArray) {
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
