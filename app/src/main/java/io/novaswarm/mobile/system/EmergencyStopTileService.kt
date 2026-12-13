package io.novaswarm.mobile.system

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.novaswarm.mobile.data.NovaSwarmStore
import io.novaswarm.mobile.network.ConnectionLadder
import io.novaswarm.mobile.network.NovaSwarmApiClient
import io.novaswarm.mobile.network.SignedRequestContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Android Quick Settings Tile for immediate NovaSwarm emergency stop.
 */
class EmergencyStopTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        CoroutineScope(Dispatchers.IO).launch {
            val prefs = NovaSwarmStore(applicationContext).preferencesFlow.first()
            val tile = qsTile ?: return@launch
            when {
                prefs.pairedConfig == null -> {
                    tile.state = Tile.STATE_UNAVAILABLE
                    tile.label = "NovaSwarm"
                    tile.subtitle = "Nincs párosítva"
                }
                prefs.cachedLockdownActive -> {
                    tile.state = Tile.STATE_ACTIVE
                    tile.label = "LOCKDOWN"
                    tile.subtitle = "Aktív"
                }
                else -> {
                    tile.state = Tile.STATE_INACTIVE
                    tile.label = "Vészleáll."
                    tile.subtitle = "Készenlét"
                }
            }
            tile.updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        CoroutineScope(Dispatchers.IO).launch {
            val store = NovaSwarmStore(applicationContext)
            val prefs = store.preferencesFlow.first()
            val paired = prefs.pairedConfig ?: return@launch
            val priv = store.getPrivateKeyBytes() ?: return@launch
            val candidate = ConnectionLadder().orderedCandidates(
                endpoints = paired.endpoints,
                lastWorkingRoute = paired.lastWorkingRoute,
            ).firstOrNull() ?: return@launch

            val res = NovaSwarmApiClient().triggerEmergencyStop(
                SignedRequestContext(
                    baseUrl = candidate.baseUrl,
                    route = candidate.route,
                    deviceId = paired.deviceId,
                    privateKeyBytes = priv,
                ),
                reason = "Gyorsbeállítások csempe vészleállítás",
            )
            if (res.isSuccess) {
                store.updateCachedOverview(lockdownActive = true, pendingApprovals = 0)
                NovaSwarmWidgetProvider.refreshAll(applicationContext)
                qsTile?.apply {
                    state = Tile.STATE_ACTIVE
                    label = "LOCKDOWN"
                    subtitle = "Elküldve"
                    updateTile()
                }
            }
        }
    }
}
