package com.logix727.visorwear.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.logix727.visorwear.shared.LeftBehindAlert

internal object PhoneNotifications {
    const val MONITOR_CHANNEL_ID = "visor_monitor"
    const val LEFT_BEHIND_CHANNEL_ID = "visor_left_behind"
    const val MONITOR_NOTIF_ID = 1001
    private const val LEFT_BEHIND_NOTIF_ID = 1002

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val monitor = NotificationChannel(
            MONITOR_CHANNEL_ID,
            "Visor Glasses Monitor",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Keeps Visor glasses status synced to Wear OS and detects disconnects"
        }
        val leftBehind = NotificationChannel(
            LEFT_BEHIND_CHANNEL_ID,
            "Left-Behind Alerts",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Alerts when your Meta glasses disconnect unexpectedly"
            enableVibration(true)
        }
        nm.createNotificationChannel(monitor)
        nm.createNotificationChannel(leftBehind)
    }

    fun buildMonitorNotification(context: Context, text: String): Notification {
        ensureChannels(context)
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, PhoneMainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(context, MONITOR_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Visor Wear Monitor")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()
    }

    fun updateMonitor(context: Context, text: String) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.notify(MONITOR_NOTIF_ID, buildMonitorNotification(context, text))
    }

    fun showLeftBehind(context: Context, alert: LeftBehindAlert, quiet: Boolean = false) {
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val openIntent = PendingIntent.getActivity(
            context,
            1,
            Intent(context, PhoneMainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Quiet: the silent monitor channel, so a note without a location never makes a sound.
        val builder = Notification.Builder(context, if (quiet) MONITOR_CHANNEL_ID else LEFT_BEHIND_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("Glasses left behind?")
            .setContentText("${alert.glassesName} disconnected (${alert.posture})")
            .setAutoCancel(true)
            .setContentIntent(openIntent)

        if (alert.lat != null && alert.lon != null) {
            val geoUri = Uri.parse("geo:${alert.lat},${alert.lon}?q=${alert.lat},${alert.lon}(Visor+Glasses)")
            val mapIntent = PendingIntent.getActivity(
                context,
                2,
                Intent(Intent.ACTION_VIEW, geoUri),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(
                Notification.Action.Builder(null, "Open Map", mapIntent)
            .build(),
            )
        }

        nm.notify(LEFT_BEHIND_NOTIF_ID, builder.build())
    }

    fun cancelLeftBehind(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(LEFT_BEHIND_NOTIF_ID)
    }
}
