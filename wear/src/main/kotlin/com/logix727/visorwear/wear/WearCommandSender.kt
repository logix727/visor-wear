package com.logix727.visorwear.wear

import android.content.Context
import com.google.android.gms.wearable.Wearable
import com.logix727.visorwear.shared.WearPaths
import com.logix727.visorwear.wear.direct.DirectLink
import kotlinx.coroutines.tasks.await

internal object WearCommandSender {
    @Volatile private var cachedPhone: String? = null

    suspend fun send(context: Context, path: String, payload: ByteArray = ByteArray(0)): Result<String> = runCatching {
        // Watch holds the glasses itself: do what we can locally.
        if (DirectLink.active.value) {
            val done = when (path) {
                WearPaths.CMD_PHOTO -> DirectLink.photo()
                WearPaths.CMD_VIDEO_TOGGLE -> DirectLink.toggleVideo()
                WearPaths.CMD_GLASSES_LIGHT -> DirectLink.toggleLight(context)
                WearPaths.CMD_SYNC -> true
                else -> null
            }
            if (done != null) {
                EventLog.add(context, "Direct ${path.substringAfterLast('/')}: ${if (done) "ok" else "failed"}")
                if (!done) error(if (DirectLink.ready) "Glasses didn't respond" else "Glasses still connecting to watch")
                return@runCatching "watch"
            }
        }
        val client = Wearable.getMessageClient(context)
        // Fast path: reuse the phone we talked to last (skips a node lookup on every tap).
        cachedPhone?.let { id ->
            val sent = runCatching { client.sendMessage(id, path, payload).await() }
            if (sent.isSuccess) return@runCatching "phone"
            cachedPhone = null
        }
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        val target = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull()
            ?: error("Phone not connected")
        client.sendMessage(target.id, path, payload).await()
        cachedPhone = target.id
        target.displayName
    }

    /** True when the paired phone is reachable over Bluetooth/Wi-Fi (used to steer standalone mode). */
    suspend fun phoneNearby(context: Context): Boolean = runCatching {
        Wearable.getNodeClient(context).connectedNodes.await().any { it.isNearby }
    }.getOrDefault(false)
}
