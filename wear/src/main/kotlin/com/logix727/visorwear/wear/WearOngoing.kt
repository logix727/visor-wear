package com.logix727.visorwear.wear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.logix727.visorwear.shared.GlassesSnapshot

/**
 * Shows a Wear OS Ongoing Activity chip (watch face + recents) while Live AI or recording is on,
 * so the wearer always sees it is active and can jump back with one tap.
 */
internal object WearOngoing {
    private const val CHANNEL_ID = "visor_ongoing"
    private const val NOTIF_ID = 2002

    fun update(context: Context, snap: GlassesSnapshot) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val label = when {
            snap.liveAiActive -> "Live AI listening"
            snap.recording -> "Glasses recording"
            else -> null
        }
        if (label == null) {
            nm.cancel(NOTIF_ID)
            return
        }
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Live AI & recording", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            context,
            3,
            Intent(context, WearMainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_glasses_battery)
            .setContentTitle(label)
            .setContentText(snap.name ?: "Visor")
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
        OngoingActivity.Builder(context, NOTIF_ID, builder)
            .setStaticIcon(R.drawable.ic_glasses_battery)
            .setTouchIntent(open)
            .setStatus(Status.Builder().addTemplate(label).build())
            .build()
            .apply(context)
        val notification: Notification = builder.build()
        runCatching { nm.notify(NOTIF_ID, notification) }
    }
}
