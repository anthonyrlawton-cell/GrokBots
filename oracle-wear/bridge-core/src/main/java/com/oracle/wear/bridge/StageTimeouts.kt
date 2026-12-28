package com.oracle.wear.bridge

data class StageTimeouts(
    val transcribeMs: Long = 90_000L,
    val chatMs: Long = 150_000L,
    val speakMs: Long = 120_000L
) {
    companion object {
        val LIVE = StageTimeouts()
        val TEST = StageTimeouts(transcribeMs = 2_000L, chatMs = 3_000L, speakMs = 2_000L)
    }
}
