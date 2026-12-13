package io.novaswarm.mobile.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import io.novaswarm.mobile.data.NovaSwarmStore
import io.novaswarm.mobile.network.ConnectionLadder
import io.novaswarm.mobile.network.NovaSwarmApiClient
import io.novaswarm.mobile.network.SignedRequestContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class NovaSwarmWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = NovaSwarmStore(context.applicationContext).preferencesFlow.first()
                for (id in appWidgetIds) {
                    updateWidget(context, appWidgetManager, id, prefs.cachedStatusText)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_WIDGET_EMERGENCY_STOP -> {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val store = NovaSwarmStore(context.applicationContext)
                        val prefs = store.preferencesFlow.first()
                        val paired = prefs.pairedConfig
                        val priv = store.getPrivateKeyBytes()
                        if (paired != null && priv != null) {
                            val candidate = ConnectionLadder().orderedCandidates(
                                endpoints = paired.endpoints,
                                lastWorkingRoute = paired.lastWorkingRoute,
                            ).firstOrNull()
                            if (candidate != null) {
                                val res = NovaSwarmApiClient().triggerEmergencyStop(
                                    SignedRequestContext(
                                        baseUrl = candidate.baseUrl,
                                        route = candidate.route,
                                        deviceId = paired.deviceId,
                                        privateKeyBytes = priv,
                                    ),
                                    reason = "Kezdőképernyő widget vészleállítás",
                                )
                                if (res.isSuccess) {
                                    store.updateCachedOverview(lockdownActive = true, pendingApprovals = 0)
                                }
                            }
                        }
                        refreshAll(context.applicationContext)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            ACTION_WIDGET_REFRESH -> refreshAll(context.applicationContext)
        }
    }

    companion object {
        const val ACTION_WIDGET_EMERGENCY_STOP = "io.novaswarm.mobile.ACTION_WIDGET_EMERGENCY_STOP"
        const val ACTION_WIDGET_REFRESH = "io.novaswarm.mobile.ACTION_WIDGET_REFRESH"

        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, NovaSwarmWidgetProvider::class.java))
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.IO).launch {
                val prefs = NovaSwarmStore(context.applicationContext).preferencesFlow.first()
                for (id in ids) {
                    updateWidget(context, manager, id, prefs.cachedStatusText)
                }
            }
        }

        private fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int,
            statusText: String,
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_novaswarm)
            views.setTextViewText(R.id.widget_status, statusText)

            val openIntent = PendingIntent.getActivity(
                context,
                appWidgetId,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, openIntent)

            val stopIntent = PendingIntent.getBroadcast(
                context,
                appWidgetId + 1000,
                Intent(context, NovaSwarmWidgetProvider::class.java).apply {
                    action = ACTION_WIDGET_EMERGENCY_STOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_btn_stop, stopIntent)

            manager.updateAppWidget(appWidgetId, views)
        }
    }
}
