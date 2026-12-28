package com.oracle.wear.audio

import kotlinx.coroutines.flow.StateFlow

interface MicCapture {
    val rms: StateFlow<Float>
    val isCapturing: Boolean
    suspend fun start()
    suspend fun stop(): ByteArray
    fun abort()
}

interface SpeechPlayer {
    val envelope: StateFlow<Float>
    val isPlaying: Boolean
    suspend fun play(pcm16le: ByteArray)
    fun stop()
}

interface VolumePort {
    fun mediaPercent(): Int
    fun setMediaPercent(percent: Int)
}

interface ClockPort {
    fun nowMs(): Long
}

object SystemClockPort : ClockPort {
    override fun nowMs(): Long = System.currentTimeMillis()
}
