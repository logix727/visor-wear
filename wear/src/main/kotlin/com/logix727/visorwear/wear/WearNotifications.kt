package com.logix727.visorwear.wear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.logix727.visorwear.shared.LeftBehindAlert

internal object WearNotifications {
    private const val CHANNEL_ID = "visor_wear_left_behind"
    private const val NOTIF_ID = 2001

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Glasses Left Behind",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Alerts when your Meta glasses disconnect outside a Safe Zone"
            enableVibration(true)
        }
        nm.createNotificationChannel(channel)
    }

    fun showLeftBehind(context: Context, alert: LeftBehindAlert) {
        ensureChannel(context)
        vibrate(context)

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, WearMainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_glasses_battery)
            .setContentTitle("Glasses Left Behind!")
            .setContentText("${alert.glassesName} disconnected (${alert.posture})")
            .setAutoCancel(true)
            .setContentIntent(openIntent)

        if (alert.lat != null && alert.lon != null) {
            val geoUri = Uri.parse("geo:${alert.lat},${alert.lon}?q=${alert.lat},${alert.lon}(Visor+Glasses)")
            val mapIntent = PendingIntent.getActivity(
                context,
                1,
                Intent(Intent.ACTION_VIEW, geoUri),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(Notification.Action.Builder(null, "Map", mapIntent).build())
        }

        nm.notify(NOTIF_ID, builder.build())
    }

    fun cancelLeftBehind(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
    }

    /** Short confirmation buzz (Live AI toggled, profile received). */
    fun tick(context: Context) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Vibrator::class.java)
            }
            vibrator?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK))
        }
    }

    private fun vibrate(context: Context) {
        runCatching {
            val effect = VibrationEffect.createWaveform(longArrayOf(0, 350, 150, 350, 150, 500), -1)
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Vibrator::class.java)
            }
            vibrator?.vibrate(effect)
        }
    }
}
