package com.logix727.visorwear.phone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the left-behind monitor after a reboot or app update when the user had it switched on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (LeftBehindPrefs.isMonitorEnabled(context)) {
                    runCatching { VisorMonitorService.start(context, fromBackground = true) }
                }
            }
        }
    }
}
