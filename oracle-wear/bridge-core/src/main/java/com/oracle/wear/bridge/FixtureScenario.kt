package com.oracle.wear.bridge

enum class FixtureScenario(
    val id: String,
    val label: String
) {
    HAPPY_PATH("FIX-01", "Happy path 24 kHz"),
    REPLY_16K("FIX-02", "16 kHz WAV reply"),
    HTTP_401("FIX-03-401", "401 unpaired"),
    HTTP_409_EPOCH("FIX-03-409E", "409 epoch mismatch"),
    HTTP_409_CONFLICT("FIX-03-409C", "409 request conflict"),
    HTTP_429("FIX-03-429", "429 busy"),
    HTTP_400("FIX-03-400", "400 invalid input"),
    HTTP_503("FIX-03-503", "503 processing failure"),
    TIMEOUT_TRANSCRIBE("FIX-04-T", "Transcribe never completes"),
    TIMEOUT_CHAT("FIX-04-C", "Chat never completes"),
    TIMEOUT_SPEAK("FIX-04-S", "Speak never completes"),
    DISCONNECT_MID_REQUEST("FIX-05", "Disconnect mid-request"),
    LATE_AFTER_CANCEL("FIX-06", "Late reply after cancel"),
    REUSED_ONCE("FIX-07-1", "reused true once"),
    REUSED_TWICE("FIX-07-2", "reused true twice"),
    PROTOCOL_MISMATCH("FIX-08", "protocolVersion != 1"),
    UNAUTHORIZED_NODE("FIX-09", "Non-authorized node"),
    UNKNOWN_SESSION("FIX-10", "Unknown sessionHandle"),
    MALFORMED_WAV("FIX-11", "Malformed / oversize WAV"),
    ACTION_COMMAND("FIX-12", "Action-command payload"),
    FIXTURE_RESTART("FIX-13", "Fixture restart"),
    TEXT_ONLY("FIX-TEXT", "Reply without speech_id"),
    SPEAK_FAIL("FIX-SPEAK-FAIL", "Speak-stage failure");

    companion object {
        fun fromId(id: String): FixtureScenario =
            entries.firstOrNull { it.id == id } ?: HAPPY_PATH
    }
}

enum class FixtureErrorStage {
    TRANSCRIBE,
    CHAT,
    SPEAK
}
