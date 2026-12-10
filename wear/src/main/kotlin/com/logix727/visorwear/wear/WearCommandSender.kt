package com.logix727.visorwear.wear

import android.content.Context
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await

internal object WearCommandSender {
    suspend fun send(context: Context, path: String): Result<String> = runCatching {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        val target = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull()
            ?: error("Phone not connected")
        Wearable.getMessageClient(context).sendMessage(target.id, path, ByteArray(0)).await()
        target.displayName
    }
}
