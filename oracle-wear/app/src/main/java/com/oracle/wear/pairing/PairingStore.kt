package com.oracle.wear.pairing

import com.oracle.wear.transport.PairingInfo

interface PairingStore {
    fun load(): PairingInfo?
    fun save(info: PairingInfo)
    fun clear()
}

class InMemoryPairingStore : PairingStore {
    private var info: PairingInfo? = null
    override fun load(): PairingInfo? = info
    override fun save(info: PairingInfo) {
        this.info = info
    }
    override fun clear() {
        info = null
    }
}
