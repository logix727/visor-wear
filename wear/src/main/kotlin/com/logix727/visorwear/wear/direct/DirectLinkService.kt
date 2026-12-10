package com.logix727.visorwear.wear.direct

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.logix727.visorwear.wear.EventLog
import com.logix727.visorwear.wear.R
import com.logix727.visorwear.wear.WearCommandSender
import com.logix727.visorwear.wear.WearMainActivity
import com.logix727.visorwear.wear.WearStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps the watch's own glasses session alive (foreground, connectedDevice). In Auto it waits a short
 * grace period before taking over (a phone blip must not steal the glasses), and hands back as soon as
 * the phone returns.
 */
class DirectLinkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, notification(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        scope.coroutineContext[kotlinx.coroutines.Job]?.children?.forEach { it.cancel() }
        scope.launch {
            val mode = LinkMode.get(this@DirectLinkService)
            if (mode == LinkMode.AUTO) {
                delay(GRACE_MS)
                if (WearCommandSender.phoneNearby(this@DirectLinkService)) {
                    EventLog.add(this@DirectLinkService, "Phone came back — staying on phone")
                    stopSelf()
                    return@launch
                }
            }
            DirectLink.start(this@DirectLinkService)
            // Auto: watch for the phone and hand the glasses back to it.
            while (LinkMode.get(this@DirectLinkService) == LinkMode.AUTO) {
                delay(CHECK_MS)
                if (WearCommandSender.phoneNearby(this@DirectLinkService)) {
                    EventLog.add(this@DirectLinkService, "Phone is back — handing glasses back")
                    stopSelf()
                    return@launch
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        DirectLink.stop(this)
        val snap = WearStateStore.state.value
        if (snap.route == "direct") WearStateStore.save(this, snap.copy(route = "phone", link = "disconnected"))
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIF_ID = 2003
        private const val CHANNEL = "visor_direct"
        private const val GRACE_MS = 20_000L
        private const val CHECK_MS = 15_000L

        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, DirectLinkService::class.java)) }
                .onFailure { EventLog.add(context, "Direct link: couldn't start (${it.javaClass.simpleName})") }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, DirectLinkService::class.java))
        }

        private fun notification(context: Context): Notification {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Glasses on watch", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(
                context, 4, Intent(context, WearMainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            return Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_glasses_battery)
                .setContentTitle("Glasses connected to watch")
                .setContentText("Your phone is away")
                .setOngoing(true)
                .setContentIntent(open)
                .build()
        }
    }
}
