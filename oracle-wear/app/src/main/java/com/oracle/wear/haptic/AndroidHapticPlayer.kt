package com.oracle.wear.haptic

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import com.oracle.wear.config.OracleConfig

class AndroidHapticPlayer(context: Context) : HapticPlayer {
    private val app = context.applicationContext
    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
        app.getSystemService(VibratorManager::class.java).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        app.getSystemService(Vibrator::class.java)
    }
    private val _played = mutableListOf<HapticCue>()
    override val played: List<HapticCue> get() = _played.toList()

    override fun play(cue: HapticCue) {
        _played += cue
        if (!hapticsEnabled()) return
        if (!vibrator.hasVibrator()) return
        val effect = when (cue) {
            HapticCue.LISTEN_START -> oneShot(OracleConfig.HAPTIC_LISTEN_START_MS, OracleConfig.HAPTIC_LISTEN_START_AMP)
            HapticCue.LISTEN_SEND -> oneShot(OracleConfig.HAPTIC_SEND_MS, OracleConfig.HAPTIC_SEND_AMP)
            HapticCue.SPEAK_START -> oneShot(OracleConfig.HAPTIC_SPEAK_START_MS, OracleConfig.HAPTIC_SPEAK_START_AMP)
            HapticCue.CANCEL -> waveform(OracleConfig.HAPTIC_CANCEL_TIMINGS, OracleConfig.HAPTIC_CANCEL_AMPS)
            HapticCue.ERROR -> waveform(OracleConfig.HAPTIC_ERROR_TIMINGS, OracleConfig.HAPTIC_ERROR_AMPS)
            HapticCue.PAIR_CONFIRM -> oneShot(OracleConfig.HAPTIC_PAIR_MS, OracleConfig.HAPTIC_PAIR_AMP)
            HapticCue.LIGHT_TAP -> oneShot(OracleConfig.HAPTIC_LIGHT_MS, OracleConfig.HAPTIC_LIGHT_AMP)
            HapticCue.READY_TICK -> oneShot(OracleConfig.HAPTIC_READY_MS, OracleConfig.HAPTIC_READY_AMP)
            HapticCue.DISCONNECT -> oneShot(OracleConfig.HAPTIC_DISCONNECT_MS, OracleConfig.HAPTIC_DISCONNECT_AMP)
        }
        vibrator.vibrate(effect)
    }

    private fun hapticsEnabled(): Boolean {
        return try {
            Settings.System.getInt(app.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 1
        } catch (_: Throwable) {
            true
        }
    }

    private fun oneShot(ms: Long, amp: Int): VibrationEffect =
        VibrationEffect.createOneShot(ms, amp.coerceIn(1, 255))

    private fun waveform(timings: LongArray, amps: IntArray): VibrationEffect =
        VibrationEffect.createWaveform(timings, amps, -1)
}
