package io.novaswarm.mobile.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.novaswarm.mobile.data.NovaSwarmStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Lightweight, Google-free UnifiedPush / ntfy distributor receiver.
 * Works with ntfy, Gotify, or any UnifiedPush distributor without Play Services / FCM.
 */
class UnifiedPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val store = NovaSwarmStore(context.applicationContext)
                when (action) {
                    "org.unifiedpush.android.connector.NEW_ENDPOINT" -> {
                        val endpoint = intent.getStringExtra("endpoint").orEmpty()
                        if (endpoint.isNotBlank()) {
                            store.updateUnifiedPushEndpoint(endpoint)
                        }
                    }
                    "org.unifiedpush.android.connector.UNREGISTERED",
                    "org.unifiedpush.android.connector.REGISTRATION_FAILED",
                    -> {
                        store.updateUnifiedPushEndpoint("")
                    }
                    "org.unifiedpush.android.connector.MESSAGE" -> {
                        val rawBytes = intent.getByteArrayExtra("message")
                        val rawText = rawBytes?.decodeToString()
                            ?: intent.getStringExtra("message").orEmpty()
                        handleIncomingPushPayload(context.applicationContext, rawText)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun handleIncomingPushPayload(context: Context, rawText: String) {
        if (rawText.isBlank()) return
        val parsed = runCatching { JSONObject(rawText) }.getOrNull()
        val type = parsed?.optString("type").orEmpty()
        val title = parsed?.optString("title")?.takeIf { it.isNotBlank() } ?: "NovaSwarm értesítés"
        val body = parsed?.optString("body")?.takeIf { it.isNotBlank() } ?: rawText.take(240)
        val approvalId = parsed?.optString("approvalId").orEmpty()

        when {
            type.equals("lockdown", ignoreCase = true) || type.equals("emergency", ignoreCase = true) -> {
                NovaSwarmNotifier.showEmergencyNotification(context, title, body)
            }
            approvalId.isNotBlank() -> {
                NovaSwarmNotifier.showApprovalNotification(context, approvalId, title, body)
            }
            else -> {
                NovaSwarmNotifier.showEmergencyNotification(context, title, body)
            }
        }
    }
}
