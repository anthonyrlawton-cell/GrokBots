package com.oracle.wear.transport

enum class MockScenario(
    val id: String,
    val label: String
) {
    HAPPY_PATH("MOCK-01", "Normal 400ms"),
    HIGH_LATENCY("MOCK-02", "Slow 1500ms"),
    CANCEL_HOLD("MOCK-03", "Cancel hold"),
    DROP_MID_REQUEST("MOCK-04", "Drop mid-request"),
    FORCE_TIMEOUT("MOCK-05", "Force timeout"),
    PAIRING("MOCK-06", "Pairing / unpairing"),
    GATEWAY_ERROR("MOCK-07A", "Gateway error"),
    EMPTY_SPEECH("MOCK-07B", "Empty speech");

    companion object {
        fun fromId(id: String): MockScenario =
            entries.firstOrNull { it.id == id } ?: HAPPY_PATH
    }
}
