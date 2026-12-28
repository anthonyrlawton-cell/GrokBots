package com.oracle.wear.state

import com.oracle.wear.bridge.BridgeLimits
import com.oracle.wear.config.OracleConfig
import java.util.ArrayDeque
import java.util.UUID

class RequestTracker(
    private val capacity: Int = OracleConfig.TERMINAL_REQUEST_BUFFER
) {
    var activeRequestId: String? = null
        private set

    private val terminal = ArrayDeque<String>(capacity)
    private val terminalSet = HashSet<String>(capacity)

    fun mint(): String {
        val id = UUID.randomUUID().toString()
        require(BridgeLimits.isValidRequestId(id)) { "minted requestId failed format check" }
        activeRequestId = id
        return id
    }

    fun markTerminal(id: String?) {
        if (id.isNullOrBlank()) return
        if (activeRequestId == id) activeRequestId = null
        if (terminalSet.add(id)) {
            terminal.addLast(id)
            while (terminal.size > capacity) {
                val dropped = terminal.removeFirst()
                terminalSet.remove(dropped)
            }
        }
    }

    fun isTerminal(id: String): Boolean = terminalSet.contains(id)

    fun isActive(id: String): Boolean = activeRequestId == id

    fun shouldDiscard(id: String): Boolean = !isActive(id) || isTerminal(id)

    fun snapshotTerminal(): List<String> = terminal.toList()
}
