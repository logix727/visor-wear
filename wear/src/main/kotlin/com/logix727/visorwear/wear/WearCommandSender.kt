package com.logix727.visorwear.wear

import android.content.Context
import com.google.android.gms.wearable.Wearable
import com.logix727.visorwear.shared.WearPaths
import com.logix727.visorwear.wear.direct.DirectLink
import kotlinx.coroutines.tasks.await

internal object WearCommandSender {
    suspend fun send(context: Context, path: String, payload: ByteArray = ByteArray(0)): Result<String> = runCatching {
        // Watch holds the glasses itself: do what we can locally.
        if (DirectLink.active.value) {
            val done = when (path) {
                WearPaths.CMD_PHOTO -> DirectLink.photo()
                WearPaths.CMD_VIDEO_TOGGLE -> DirectLink.toggleVideo()
                WearPaths.CMD_SYNC -> true
                else -> null
            }
            if (done != null) {
                EventLog.add(context, "Direct ${path.substringAfterLast('/')}: ${if (done) "ok" else "failed"}")
                if (!done) error(if (DirectLink.ready) "Glasses didn't respond" else "Glasses still connecting to watch")
                return@runCatching "watch"
            }
        }
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        val target = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull()
            ?: error("Phone not connected")
        Wearable.getMessageClient(context).sendMessage(target.id, path, payload).await()
        target.displayName
    }

    /** True when the paired phone is reachable over Bluetooth/Wi-Fi (used to steer standalone mode). */
    suspend fun phoneNearby(context: Context): Boolean = runCatching {
        Wearable.getNodeClient(context).connectedNodes.await().any { it.isNearby }
    }.getOrDefault(false)
}
