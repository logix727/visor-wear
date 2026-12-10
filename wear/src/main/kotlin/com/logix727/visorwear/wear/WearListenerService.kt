package com.logix727.visorwear.wear

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import com.logix727.visorwear.shared.GlassesSnapshot
import com.logix727.visorwear.shared.WearPaths

class WearListenerService : WearableListenerService() {
    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == WearPaths.STATE_DATA_ITEM) {
                val raw = DataMapItem.fromDataItem(event.dataItem).dataMap.getString(WearPaths.STATE_JSON_KEY)
                if (!raw.isNullOrBlank()) {
                    WearStateStore.save(this, GlassesSnapshot.fromJson(raw))
                }
            }
        }
    }
}
