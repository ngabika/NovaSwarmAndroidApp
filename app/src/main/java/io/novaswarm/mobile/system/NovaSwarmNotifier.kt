package io.novaswarm.mobile.system

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Local notification builder supporting Google-free ntfy / UnifiedPush alerts
 * with actionable buttons (Jóváhagy, Elutasít, Vészleállítás).
 */
object NovaSwarmNotifier {
    const val CHANNEL_APPROVALS = "novaswarm_approvals"
    const val CHANNEL_EMERGENCY = "novaswarm_emergency"

    const val ACTION_APPROVE = "io.novaswarm.mobile.ACTION_NOTIF_APPROVE"
    const val ACTION_REJECT = "io.novaswarm.mobile.ACTION_NOTIF_REJECT"
    const val ACTION_EMERGENCY_STOP = "io.novaswarm.mobile.ACTION_NOTIF_EMERGENCY_STOP"
    const val EXTRA_APPROVAL_ID = "extra_approval_id"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val approvalsChannel = NotificationChannel(
            CHANNEL_APPROVALS,
            context.getString(R.string.notif_channel_approvals),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notif_channel_approvals_desc)
        }

        val emergencyChannel = NotificationChannel(
            CHANNEL_EMERGENCY,
            context.getString(R.string.notif_channel_emergency),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notif_channel_emergency_desc)
            enableVibration(true)
        }

        manager.createNotificationChannel(approvalsChannel)
        manager.createNotificationChannel(emergencyChannel)
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun showApprovalNotification(
        context: Context,
        approvalId: String,
        title: String,
        body: String,
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val notifId = approvalId.hashCode() and 0x7FFFFFFF
        val openIntent = PendingIntent.getActivity(
            context,
            notifId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val approveIntent = PendingIntent.getBroadcast(
            context,
            notifId + 1,
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = ACTION_APPROVE
                putExtra(EXTRA_APPROVAL_ID, approvalId)
                putExtra(EXTRA_NOTIFICATION_ID, notifId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val rejectIntent = PendingIntent.getBroadcast(
            context,
            notifId + 2,
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = ACTION_REJECT
                putExtra(EXTRA_APPROVAL_ID, approvalId)
                putExtra(EXTRA_NOTIFICATION_ID, notifId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = PendingIntent.getBroadcast(
            context,
            notifId + 3,
            Intent(context, NotificationActionReceiver::class.java).apply {
                action = ACTION_EMERGENCY_STOP
                putExtra(EXTRA_NOTIFICATION_ID, notifId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_APPROVALS)
            .setSmallIcon(R.drawable.ic_tile_shield)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .addAction(0, context.getString(R.string.action_approve), approveIntent)
            .addAction(0, context.getString(R.string.action_reject), rejectIntent)
            .addAction(0, context.getString(R.string.action_emergency_stop), stopIntent)
            .build()

        NotificationManagerCompat.from(context).notify(notifId, notification)
    }

    fun showEmergencyNotification(context: Context, title: String, body: String) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val notifId = 900_001
        val openIntent = PendingIntent.getActivity(
            context,
            notifId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_EMERGENCY)
            .setSmallIcon(R.drawable.ic_tile_shield)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        NotificationManagerCompat.from(context).notify(notifId, notification)
    }
}
