package io.novaswarm.mobile.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import io.novaswarm.mobile.data.NovaSwarmStore
import io.novaswarm.mobile.network.ConnectionLadder
import io.novaswarm.mobile.network.IdempotencyKeyManager
import io.novaswarm.mobile.network.NovaSwarmApiClient
import io.novaswarm.mobile.network.SignedRequestContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val approvalId = intent.getStringExtra(NovaSwarmNotifier.EXTRA_APPROVAL_ID)
        val notifId = intent.getIntExtra(NovaSwarmNotifier.EXTRA_NOTIFICATION_ID, -1)
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val store = NovaSwarmStore(context.applicationContext)
                val prefs = store.preferencesFlow.first()
                val paired = prefs.pairedConfig ?: return@launch
                val privateKey = store.getPrivateKeyBytes() ?: return@launch
                val candidate = ConnectionLadder().orderedCandidates(
                    endpoints = paired.endpoints,
                    lastWorkingRoute = paired.lastWorkingRoute,
                ).firstOrNull() ?: return@launch

                val ctx = SignedRequestContext(
                    baseUrl = candidate.baseUrl,
                    route = candidate.route,
                    deviceId = paired.deviceId,
                    privateKeyBytes = privateKey,
                )
                val api = NovaSwarmApiClient()
                when (action) {
                    NovaSwarmNotifier.ACTION_APPROVE -> {
                        if (!approvalId.isNullOrBlank()) {
                            api.submitApprovalDecision(
                                ctx = ctx,
                                approvalId = approvalId,
                                approve = true,
                                idempotencyKey = IdempotencyKeyManager().createOneShotKey(),
                            )
                        }
                    }
                    NovaSwarmNotifier.ACTION_REJECT -> {
                        if (!approvalId.isNullOrBlank()) {
                            api.submitApprovalDecision(
                                ctx = ctx,
                                approvalId = approvalId,
                                approve = false,
                                idempotencyKey = IdempotencyKeyManager().createOneShotKey(),
                            )
                        }
                    }
                    NovaSwarmNotifier.ACTION_EMERGENCY_STOP -> {
                        api.triggerEmergencyStop(ctx, "Értesítés gomb: vészleállítás")
                        store.updateCachedOverview(lockdownActive = true, pendingApprovals = 0)
                        NovaSwarmWidgetProvider.refreshAll(context.applicationContext)
                        NovaSwarmNotifier.showEmergencyNotification(
                            context.applicationContext,
                            "Vészleállítás aktiválva",
                            "A NovaSwarm lockdown parancs elküldve.",
                        )
                    }
                }
                if (notifId >= 0) {
                    NotificationManagerCompat.from(context).cancel(notifId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
