package com.oracle.wear.phonebridge

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque

/**
 * Owns watch-bridge sessions. sessionHandle values are opaque and in-memory only.
 * Never a PC token.
 */
class PhoneBridgeSessionManager(
    private val terminalCap: Int = 50
) {
    @Volatile
    var authorizedWatchNodeId: String? = null

    @Volatile
    var sessionHandle: String? = null
        private set

    @Volatile
    var epoch: String? = null

    @Volatile
    var sessionExpired: Boolean = false

    @Volatile
    var activeRequestId: String? = null

    private val canceled = ConcurrentHashMap.newKeySet<String>()
    private val terminal = ConcurrentLinkedDeque<String>()

    fun authorize(nodeId: String) {
        authorizedWatchNodeId = nodeId
    }

    fun issueHandle(): String {
        val handle = "sess-" + UUID.randomUUID().toString()
        sessionHandle = handle
        sessionExpired = false
        return handle
    }

    fun clearSession() {
        sessionHandle = null
        epoch = null
        activeRequestId = null
    }

    fun markExpired() {
        sessionExpired = true
        sessionHandle = null
    }

    fun isAuthorized(actualSender: String): Boolean {
        val stored = authorizedWatchNodeId ?: return false
        return stored == actualSender
    }

    fun isKnownSession(handle: String?): Boolean =
        !handle.isNullOrBlank() && handle == sessionHandle && !sessionExpired

    fun beginTurn(requestId: String): Boolean {
        val current = activeRequestId
        if (current != null && current != requestId) return false
        activeRequestId = requestId
        return true
    }

    fun cancel(requestId: String) {
        canceled += requestId
        markTerminal(requestId)
        if (activeRequestId == requestId) activeRequestId = null
    }

    fun isCanceled(requestId: String): Boolean = canceled.contains(requestId)

    fun isTerminal(requestId: String): Boolean = terminal.contains(requestId) || canceled.contains(requestId)

    fun markTerminal(requestId: String) {
        terminal.remove(requestId)
        terminal.addLast(requestId)
        while (terminal.size > terminalCap) {
            terminal.pollFirst()
        }
        if (activeRequestId == requestId) activeRequestId = null
    }

    fun invalidateEpoch() {
        epoch = null
    }
}
