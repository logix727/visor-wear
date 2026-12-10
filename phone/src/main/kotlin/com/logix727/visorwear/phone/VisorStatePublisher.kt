package com.logix727.visorwear.phone

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.logix727.visorwear.shared.GlassesSnapshot
import com.logix727.visorwear.shared.WearPaths
import com.macedonga.visor.kit.protocol.GlassesStatus
import kotlinx.coroutines.tasks.await

internal object VisorStatePublisher {

    fun toSnapshot(
        installed: Boolean,
        scopesGranted: Boolean,
        status: GlassesStatus?,
        message: String,
    ): GlassesSnapshot = GlassesSnapshot(
        visorInstalled = installed,
        visorScopesGranted = scopesGranted,
        paired = status?.paired ?: false,
        link = status?.link?.id ?: "disconnected",
        model = status?.model,
        name = status?.name,
        battery = status?.battery,
        caseBattery = status?.caseBattery,
        charging = status?.charging == true,
        worn = status?.worn == true,
        folded = status?.folded == true,
        recording = status?.recording == true,
        updatedAtMs = System.currentTimeMillis(),
        lastStatusMessage = message,
    )

    suspend fun publish(context: Context, snapshot: GlassesSnapshot) {
        val request = PutDataMapRequest.create(WearPaths.STATE_DATA_ITEM).apply {
            dataMap.putString(WearPaths.STATE_JSON_KEY, snapshot.toJson())
            dataMap.putLong("ts", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context).putDataItem(request).await()
    }
}
