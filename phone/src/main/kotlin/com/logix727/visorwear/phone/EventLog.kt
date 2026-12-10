package com.logix727.visorwear.phone

import android.content.Context
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tiny on-device activity log (last 40 events) for troubleshooting. Never pass secrets, keys,
 * questions or AI answers here: only command names and outcomes. Also mirrored to logcat with
 * tag "VisorWear" so `adb logcat -s VisorWear` shows exactly what happened during a test.
 */
internal object EventLog {
    private const val PREFS = "visor_wear_events"
    private const val KEY = "events"
    private const val MAX = 40

    @Synchronized
    fun add(context: Context, event: String) {
        val line = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()) + "  " + event.take(160).replace('\n', ' ')
        Log.i("VisorWear", line)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val next = (listOf(line) + read(context)).take(MAX)
        prefs.edit().putString(KEY, next.joinToString("\n")).apply()
    }

    fun read(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
}
