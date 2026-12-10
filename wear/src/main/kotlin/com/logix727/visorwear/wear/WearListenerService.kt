package com.logix727.visorwear.wear

import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.logix727.visorwear.shared.GlassesSnapshot
import com.logix727.visorwear.shared.LeftBehindAlert
import com.logix727.visorwear.shared.StandaloneProfile
import com.logix727.visorwear.shared.IdentityTransfer
import com.logix727.visorwear.shared.WearPaths
import com.logix727.visorwear.wear.direct.DirectLink
import com.logix727.visorwear.wear.direct.LinkSwitcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WearListenerService : WearableListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCapabilityChanged(capabilityInfo: CapabilityInfo) {
        if (capabilityInfo.name != WearPaths.CAPABILITY_PHONE) return
        val nearby = capabilityInfo.nodes.any { it.isNearby }
        EventLog.add(this, if (nearby) "Phone in reach" else "Phone out of reach")
        scope.launch { LinkSwitcher.evaluate(this@WearListenerService, if (nearby) "phone back" else "phone gone") }
    }

    override fun onDestroy() {
        // Let in-flight switch decisions finish; they are short.
        super.onDestroy()
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == WearPaths.STATE_DATA_ITEM) {
                val raw = DataMapItem.fromDataItem(event.dataItem).dataMap.getString(WearPaths.STATE_JSON_KEY)
                // While the watch holds the glasses itself, its own state is the truth.
                if (!raw.isNullOrBlank() && !DirectLink.active.value) {
                    val previous = WearStateStore.state.value
                    val snap = GlassesSnapshot.fromJson(raw)
                    WearStateStore.save(this, snap)
                    if (snap.link == "connected") WearNotifications.cancelLeftBehind(this)
                    if (snap.liveAiActive != previous.liveAiActive) WearNotifications.tick(this)
                }
            }
        }
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        when (messageEvent.path) {
            WearPaths.ALERT_LEFT_BEHIND -> {
                val alert = LeftBehindAlert.fromJson(String(messageEvent.data, Charsets.UTF_8))
                WatchAlarm.start(this, alert)
            }
            WearPaths.ALERT_PHONE_TORCH -> {
                val v = String(messageEvent.data, Charsets.UTF_8)
                val snap = WearStateStore.state.value
                WearStateStore.save(
                    this,
                    snap.copy(
                        phoneTorchOn = v == "1",
                        lastStatusMessage = when (v) {
                            "1" -> "Phone light on"
                            "0" -> "Phone light off"
                            else -> "Phone has no light / camera busy"
                        },
                    ),
                )
            }
            WearPaths.ALERT_ALARM_SILENCED -> WatchAlarm.silence(this, tellPhone = false, why = "phone")
            WearPaths.VIEWFINDER_FRAME -> WearViewfinderStore.onFrame(messageEvent.data)
            WearPaths.VIEWFINDER_ENDED -> WearViewfinderStore.onEnded()
            WearPaths.WATCH_IDENTITY -> {
                // Owner key for the direct link: sealed into the Keystore at once, never logged.
                runCatching {
                    val id = IdentityTransfer.decode(messageEvent.data)
                    DirectLink.importIdentity(this, id)
                }.onFailure { EventLog.add(this, "Direct link: identity rejected (${it.javaClass.simpleName})") }
                messageEvent.data.fill(0)
                WearNotifications.tick(this)
                scope.launch { LinkSwitcher.evaluate(this@WearListenerService, "identity received") }
            }
            WearPaths.STANDALONE_PROFILE -> {
                StandaloneProfile.fromJson(String(messageEvent.data, Charsets.UTF_8))?.let {
                    StandaloneStore.save(this, it)
                    WearNotifications.tick(this)
                }
            }
        }
    }
}
