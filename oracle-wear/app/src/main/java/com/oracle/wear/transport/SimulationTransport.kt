package com.oracle.wear.transport

/**
 * Optional Milestone 1 simulation controls. Production transports do not implement this.
 * [OracleTransport] remains the only required client boundary.
 */
interface SimulationTransport {
    val scenario: MockScenario
    val sendUtteranceCount: Int

    fun setScenario(scenario: MockScenario)
    fun restorePairing(info: PairingInfo)
}
