package com.oracle.wear.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import com.oracle.wear.bridge.BridgeLimits
import com.oracle.wear.bridge.WavCodec
import com.oracle.wear.bridge.WavParseResult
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
    private val _capturedFrames = MutableStateFlow(0)
    override val capturedFrames: StateFlow<Int> = _capturedFrames.asStateFlow()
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
        )
        if (minBuf <= 0) {
            throw IllegalStateException(OracleConfig.COPY_MIC_FORMAT)
        }
        val rec = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            OracleConfig.MIC_SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf.coerceAtLeast(OracleConfig.MIC_SAMPLE_RATE_HZ / 10)
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IllegalStateException(OracleConfig.COPY_MIC_FORMAT)
        }
        recorder = rec
        buffer.reset()
        _capturedFrames.value = 0
        isCapturing = true
        rec.startRecording()
        captureJob = scope.launch(Dispatchers.IO) {
            val chunk = ByteArray(minBuf.coerceAtLeast(OracleConfig.MIC_SAMPLE_RATE_HZ / 10))
            while (isActive && isCapturing) {
                val framesSoFar = synchronized(buffer) { buffer.size() / 2 }
                if (framesSoFar >= BridgeLimits.MAX_UTTERANCE_FRAMES) {
                    isCapturing = false
                    break
                }
                val read = rec.read(chunk, 0, chunk.size)
                if (read > 0) {
                    synchronized(buffer) {
                        val remainingBytes = BridgeLimits.MAX_UTTERANCE_PCM_BYTES - buffer.size()
                        if (remainingBytes <= 0) {
                            isCapturing = false
                            return@synchronized
                        }
                        val evenRead = read - (read % 2)
                        val toWrite = evenRead.coerceAtMost(remainingBytes)
                        if (toWrite > 0) buffer.write(chunk, 0, toWrite)
                        _capturedFrames.value = buffer.size() / 2
                    }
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
        return synchronized(buffer) {
            val bytes = buffer.toByteArray()
            if (bytes.size <= BridgeLimits.MAX_UTTERANCE_PCM_BYTES) bytes
            else bytes.copyOf(BridgeLimits.MAX_UTTERANCE_PCM_BYTES)
        }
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
        _capturedFrames.value = 0
    }
}

class AndroidSpeechPlayer : SpeechPlayer {
    private val _envelope = MutableStateFlow(0f)
    override val envelope: StateFlow<Float> = _envelope.asStateFlow()
    @Volatile override var isPlaying: Boolean = false
        private set
    @Volatile override var lastPlaybackPath: String = "none"
        private set
    private var track: AudioTrack? = null
    @Volatile private var muted: Boolean = false

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        if (muted) {
            track?.setVolume(0f)
        } else {
            track?.setVolume(1f)
        }
    }

    override suspend fun play(audioBytes: ByteArray) = withContext(Dispatchers.IO) {
        stop()
        if (audioBytes.isEmpty()) return@withContext
        val parsed = if (WavCodec.looksLikeWav(audioBytes)) {
            WavCodec.parseReply(audioBytes)
        } else {
            WavParseResult.Ok(
                format = com.oracle.wear.bridge.WavFormat(
                    sampleRateHz = OracleConfig.MIC_SAMPLE_RATE_HZ,
                    channels = 1,
                    bitsPerSample = 16,
                    audioFormatTag = 1,
                    dataOffset = 0,
                    dataSize = audioBytes.size,
                    totalBytes = audioBytes.size
                ),
                pcm = audioBytes
            )
        }
        val ok = parsed as? WavParseResult.Ok ?: return@withContext
        var pcm = ok.pcm
        var sampleRate = ok.format.sampleRateHz
        lastPlaybackPath = "native_${sampleRate}hz"
        val minBufNative = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufNative <= 0 && sampleRate != OracleConfig.MIC_SAMPLE_RATE_HZ) {
            pcm = resamplePcm16(pcm, sampleRate, OracleConfig.MIC_SAMPLE_RATE_HZ)
            sampleRate = OracleConfig.MIC_SAMPLE_RATE_HZ
            lastPlaybackPath = "resampled_to_16000hz"
        }
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(pcm.size.coerceAtMost(64 * 1024))
        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (audioTrack.state != AudioTrack.STATE_INITIALIZED &&
            ok.format.sampleRateHz != OracleConfig.MIC_SAMPLE_RATE_HZ
        ) {
            audioTrack.release()
            pcm = resamplePcm16(ok.pcm, ok.format.sampleRateHz, OracleConfig.MIC_SAMPLE_RATE_HZ)
            sampleRate = OracleConfig.MIC_SAMPLE_RATE_HZ
            lastPlaybackPath = "resampled_to_16000hz"
            playPcm(pcm, sampleRate)
            return@withContext
        }
        track = audioTrack
        isPlaying = true
        if (muted) audioTrack.setVolume(0f)
        audioTrack.play()
        writePcm(audioTrack, pcm, sampleRate)
        stop()
    }

    private fun playPcm(pcm: ByteArray, sampleRate: Int) {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(pcm.size.coerceAtMost(64 * 1024))
        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = audioTrack
        isPlaying = true
        if (muted) audioTrack.setVolume(0f)
        audioTrack.play()
        writePcm(audioTrack, pcm, sampleRate)
        stop()
    }

    private fun writePcm(audioTrack: AudioTrack, pcm: ByteArray, sampleRate: Int) {
        var offset = 0
        val frame = (sampleRate * 2 * OracleConfig.RMS_SAMPLE_MS / 1000).toInt().coerceAtLeast(320)
        while (isPlaying && offset < pcm.size) {
            val end = (offset + frame).coerceAtMost(pcm.size)
            val slice = pcm.copyOfRange(offset, end)
            audioTrack.write(slice, 0, slice.size)
            _envelope.value = if (muted) 0f else PcmAudio.rms(slice)
            offset = end
        }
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

    companion object {
        fun resamplePcm16(pcm: ByteArray, fromRate: Int, toRate: Int): ByteArray {
            if (fromRate == toRate || pcm.size < 2) return pcm
            val inFrames = pcm.size / 2
            val outFrames = ((inFrames.toLong() * toRate) / fromRate).toInt().coerceAtLeast(1)
            val out = ByteArray(outFrames * 2)
            for (i in 0 until outFrames) {
                val src = i.toDouble() * fromRate / toRate
                val i0 = src.toInt().coerceIn(0, inFrames - 1)
                val i1 = (i0 + 1).coerceAtMost(inFrames - 1)
                val frac = src - i0
                val s0 = sampleAt(pcm, i0)
                val s1 = sampleAt(pcm, i1)
                val mixed = (s0 + (s1 - s0) * frac).toInt().coerceIn(-32768, 32767)
                out[i * 2] = (mixed and 0xFF).toByte()
                out[i * 2 + 1] = ((mixed shr 8) and 0xFF).toByte()
            }
            return out
        }

        private fun sampleAt(pcm: ByteArray, frame: Int): Int {
            val i = frame * 2
            return ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toShort().toInt()
        }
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
