package com.oracle.wear.pairing

import android.content.Context
import com.oracle.wear.config.OracleConfig
import com.oracle.wear.transport.PairingInfo

class AndroidPairingStore(context: Context) : PairingStore {
    private val prefs = context.applicationContext.getSharedPreferences(
        OracleConfig.PREFS_NAME,
        Context.MODE_PRIVATE
    )

    override fun load(): PairingInfo? {
        val id = prefs.getString(OracleConfig.PREF_PAIRING_ID, null) ?: return null
        val name = prefs.getString(OracleConfig.PREF_BRIDGE_DISPLAY_NAME, null) ?: return null
        val simulated = prefs.getBoolean(OracleConfig.PREF_IS_SIMULATED, true)
        val nodeId = prefs.getString(OracleConfig.PREF_AUTHORIZED_NODE_ID, null)
        return PairingInfo(id, name, simulated, nodeId)
    }

    override fun save(info: PairingInfo) {
        prefs.edit()
            .putString(OracleConfig.PREF_PAIRING_ID, info.pairingId)
            .putString(OracleConfig.PREF_BRIDGE_DISPLAY_NAME, info.bridgeDisplayName)
            .putBoolean(OracleConfig.PREF_IS_SIMULATED, info.isSimulated)
            .putString(OracleConfig.PREF_AUTHORIZED_NODE_ID, info.authorizedNodeId)
            .apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }
}
