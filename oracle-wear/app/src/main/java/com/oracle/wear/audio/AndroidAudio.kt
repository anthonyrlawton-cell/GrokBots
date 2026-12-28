package com.oracle.wear.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import com.oracle.wear.config.OracleConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

class AndroidMicCapture(
    private val scope: CoroutineScope
) : MicCapture {
    private val _rms = MutableStateFlow(0f)
    override val rms: StateFlow<Float> = _rms.asStateFlow()
    @Volatile override var isCapturing: Boolean = false
        private set

    private var recorder: AudioRecord? = null
    private var captureJob: Job? = null
    private val buffer = ByteArrayOutputStream()

    @SuppressLint("MissingPermission")
    override suspend fun start() {
        abort()
        val minBuf = AudioRecord.getMinBufferSize(
            OracleConfig.MIC_SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(OracleConfig.MIC_SAMPLE_RATE_HZ / 10)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            OracleConfig.MIC_SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IllegalStateException("Microphone unavailable")
        }
        recorder = rec
        buffer.reset()
        isCapturing = true
        rec.startRecording()
        captureJob = scope.launch(Dispatchers.IO) {
            val chunk = ByteArray(minBuf)
            while (isActive && isCapturing) {
                val read = rec.read(chunk, 0, chunk.size)
                if (read > 0) {
                    synchronized(buffer) { buffer.write(chunk, 0, read) }
                    _rms.value = PcmAudio.rms(chunk.copyOf(read))
                }
                delay(OracleConfig.RMS_SAMPLE_MS)
            }
        }
    }

    override suspend fun stop(): ByteArray {
        isCapturing = false
        captureJob?.cancel()
        captureJob = null
        recorder?.let {
            try {
                it.stop()
            } catch (_: Throwable) {
            }
            it.release()
        }
        recorder = null
        _rms.value = 0f
        return synchronized(buffer) { buffer.toByteArray() }
    }

    override fun abort() {
        isCapturing = false
        captureJob?.cancel()
        captureJob = null
        recorder?.let {
            try {
                it.stop()
            } catch (_: Throwable) {
            }
            it.release()
        }
        recorder = null
        synchronized(buffer) { buffer.reset() }
        _rms.value = 0f
    }
}

class AndroidSpeechPlayer : SpeechPlayer {
    private val _envelope = MutableStateFlow(0f)
    override val envelope: StateFlow<Float> = _envelope.asStateFlow()
    @Volatile override var isPlaying: Boolean = false
        private set
    private var track: AudioTrack? = null

    override suspend fun play(pcm16le: ByteArray) = withContext(Dispatchers.IO) {
        stop()
        if (pcm16le.isEmpty()) return@withContext
        val minBuf = AudioTrack.getMinBufferSize(
            OracleConfig.MIC_SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(pcm16le.size)
        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(OracleConfig.MIC_SAMPLE_RATE_HZ)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = audioTrack
        isPlaying = true
        audioTrack.play()
        var offset = 0
        val frame = (OracleConfig.MIC_SAMPLE_RATE_HZ * 2 * OracleConfig.RMS_SAMPLE_MS / 1000).toInt().coerceAtLeast(320)
        while (isPlaying && offset < pcm16le.size) {
            val end = (offset + frame).coerceAtMost(pcm16le.size)
            val slice = pcm16le.copyOfRange(offset, end)
            audioTrack.write(slice, 0, slice.size)
            _envelope.value = PcmAudio.rms(slice)
            offset = end
        }
        stop()
    }

    override fun stop() {
        isPlaying = false
        track?.let {
            try {
                it.pause()
                it.flush()
                it.stop()
            } catch (_: Throwable) {
            }
            it.release()
        }
        track = null
        _envelope.value = 0f
    }
}

class AndroidVolumePort(context: Context) : VolumePort {
    private val audio = context.applicationContext.getSystemService(AudioManager::class.java)

    override fun mediaPercent(): Int {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        return ((cur * 100f) / max).roundToInt().coerceIn(0, 100)
    }

    override fun setMediaPercent(percent: Int) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val value = ((percent.coerceIn(0, 100) / 100f) * max).roundToInt().coerceIn(0, max)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
    }
}
