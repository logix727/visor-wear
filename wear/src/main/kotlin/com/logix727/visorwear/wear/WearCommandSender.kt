package com.logix727.visorwear.wear

import android.content.Context
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await

internal object WearCommandSender {
    suspend fun send(context: Context, path: String, payload: ByteArray = ByteArray(0)): Result<String> = runCatching {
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
