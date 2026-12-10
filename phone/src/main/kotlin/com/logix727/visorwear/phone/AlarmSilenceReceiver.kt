package com.logix727.visorwear.phone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** "Silence" action on the alarm notification. */
class AlarmSilenceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        LeftBehindAlarm.silence(context, tellWatch = true, why = "phone notification")
    }
}
