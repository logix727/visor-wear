package com.logix727.visorwear.wear

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.logix727.visorwear.shared.GlassesSnapshot
import com.logix727.visorwear.shared.LeftBehindAlert
import com.logix727.visorwear.shared.WearPaths

class WearListenerService : WearableListenerService() {
    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == WearPaths.STATE_DATA_ITEM) {
                val raw = DataMapItem.fromDataItem(event.dataItem).dataMap.getString(WearPaths.STATE_JSON_KEY)
                if (!raw.isNullOrBlank()) {
                    val snap = GlassesSnapshot.fromJson(raw)
                    WearStateStore.save(this, snap)
                    if (snap.link == "connected") {
                        WearNotifications.cancelLeftBehind(this)
                    }
                }
            }
        }
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path == WearPaths.ALERT_LEFT_BEHIND) {
            val alert = LeftBehindAlert.fromJson(String(messageEvent.data, Charsets.UTF_8))
            WearNotifications.showLeftBehind(this, alert)
        }
    }
}
