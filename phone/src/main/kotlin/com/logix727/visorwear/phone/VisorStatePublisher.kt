package com.logix727.visorwear.phone

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.logix727.visorwear.shared.GlassesSnapshot
import com.logix727.visorwear.shared.LeftBehindAlert
import com.logix727.visorwear.shared.WearPaths
import com.macedonga.visor.kit.protocol.GlassesStatus
import kotlinx.coroutines.tasks.await

internal object VisorStatePublisher {

    fun toSnapshot(
        context: Context,
        installed: Boolean,
        scopesGranted: Boolean,
        status: GlassesStatus?,
        message: String,
    ): GlassesSnapshot {
        val extras = LeftBehindPrefs.loadExtras(context)
        return GlassesSnapshot(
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
            serial = status?.serial,
            firmware = status?.firmware,
            throttling = status?.throttling == true,
            liveAiActive = PhoneRuntimeState.liveAiActive.value,
            glassesLightOn = PhoneRuntimeState.glassesLightOn.value,
            viewfinderActive = PhoneRuntimeState.viewfinderActive.value,
            pairs = PhoneRuntimeState.pairs.value,
            aiReady = AssistantPrefs.load(context).isUsable,
            monitorOn = VisorMonitorService.running.value,
            lastSeenLat = extras.lastSeenLat,
            lastSeenLon = extras.lastSeenLon,
            lastSeenAtMs = extras.lastSeenAtMs,
            lastPosture = extras.lastPosture,
            lastAssistantQuestion = extras.lastAssistantQuestion,
            lastAssistantAnswer = extras.lastAssistantAnswer,
            updatedAtMs = System.currentTimeMillis(),
            lastStatusMessage = message,
        )
    }

    suspend fun publish(context: Context, snapshot: GlassesSnapshot) {
        val request = PutDataMapRequest.create(WearPaths.STATE_DATA_ITEM).apply {
            dataMap.putString(WearPaths.STATE_JSON_KEY, snapshot.toJson())
            dataMap.putLong("ts", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context).putDataItem(request).await()
    }

    /** Sends a message to every connected watch node; failures per node are ignored. */
    suspend fun sendToWatches(context: Context, path: String, payload: ByteArray): Int {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        val messageClient = Wearable.getMessageClient(context)
        var sent = 0
        for (node in nodes) {
            runCatching { messageClient.sendMessage(node.id, path, payload).await() }.onSuccess { sent++ }
        }
        return sent
    }

    suspend fun sendLeftBehindAlert(context: Context, alert: LeftBehindAlert) {
        val payload = alert.toJson().toByteArray(Charsets.UTF_8)
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        val messageClient = Wearable.getMessageClient(context)
        for (node in nodes) {
            runCatching {
                messageClient.sendMessage(node.id, WearPaths.ALERT_LEFT_BEHIND, payload).await()
            }
        }
    }
}
