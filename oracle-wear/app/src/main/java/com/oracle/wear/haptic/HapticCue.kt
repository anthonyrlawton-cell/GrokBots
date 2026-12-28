package com.oracle.wear.haptic

enum class HapticCue {
    LIGHT_TAP,
    LISTEN_START,
    LISTEN_SEND,
    SPEAK_START,
    CANCEL,
    ERROR,
    PAIR_CONFIRM,
    READY_TICK,
    DISCONNECT
}

interface HapticPlayer {
    fun play(cue: HapticCue)
    val played: List<HapticCue>
}

class RecordingHapticPlayer : HapticPlayer {
    private val _played = mutableListOf<HapticCue>()
    override val played: List<HapticCue> get() = _played.toList()
    override fun play(cue: HapticCue) {
        _played += cue
    }
}
