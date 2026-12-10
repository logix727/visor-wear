package com.logix727.visorwear.wear.direct

import android.content.Context
import com.logix727.visorwear.wear.EventLog
import com.logix727.visorwear.wear.WearCommandSender

/**
 * Decides which host holds the glasses. Auto: the phone while it is reachable, the watch when it is
 * gone. Manual modes pin one side. Called when the phone appears or disappears, and when the mode changes.
 */
internal object LinkSwitcher {
    suspend fun evaluate(context: Context, reason: String) {
        val mode = LinkMode.get(context)
        val phone = WearCommandSender.phoneNearby(context)
        val wantWatch = when (mode) {
            LinkMode.PHONE -> false
            LinkMode.WATCH -> true
            LinkMode.AUTO -> !phone
        }
        if (wantWatch && DirectLink.hasIdentity(context)) {
            if (!DirectLink.active.value) {
                EventLog.add(context, "Switch → watch ($reason, ${mode.label})")
                DirectLinkService.start(context)
            }
        } else if (DirectLink.active.value || !wantWatch) {
            if (DirectLink.active.value) EventLog.add(context, "Switch → phone ($reason, ${mode.label})")
            DirectLinkService.stop(context)
        }
    }
}
