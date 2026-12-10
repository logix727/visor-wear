package com.logix727.visorwear.phone

import android.content.Context
import android.content.SharedPreferences
import android.location.Location

internal data class PersistedExtras(
    val lastSeenLat: Double? = null,
    val lastSeenLon: Double? = null,
    val lastSeenAtMs: Long? = null,
    val lastPosture: String? = null,
    val lastAssistantQuestion: String? = null,
    val lastAssistantAnswer: String? = null,
)

internal object LeftBehindPrefs {
    private const val PREFS = "visor_wear_prefs"
    private const val KEY_ALERTS_ENABLED = "alerts_enabled"
    private const val KEY_MONITOR_ENABLED = "monitor_enabled"
    private const val KEY_WATCH_SEEN = "watch_seen_at"
    private const val KEY_MONITOR_PAUSED = "monitor_paused"
    private const val KEY_DEBOUNCE_SEC = "debounce_sec"
    private const val KEY_SAFE_LAT = "safe_lat"
    private const val KEY_SAFE_LON = "safe_lon"
    private const val KEY_SAFE_RADIUS_M = "safe_radius_m"
    private const val KEY_LAST_LAT = "last_lat"
    private const val KEY_LAST_LON = "last_lon"
    private const val KEY_LAST_AT = "last_at_ms"
    private const val KEY_LAST_POSTURE = "last_posture"
    private const val KEY_LAST_Q = "last_q"
    private const val KEY_LAST_A = "last_a"

    private const val DEFAULT_DEBOUNCE_SEC = 30
    private const val DEFAULT_SAFE_RADIUS_M = 120f

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isAlertsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ALERTS_ENABLED, true)

    fun setAlertsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ALERTS_ENABLED, enabled).apply()
    }

    fun isMonitorEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MONITOR_ENABLED, false)

    fun setMonitorEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MONITOR_ENABLED, enabled).apply()
    }

    fun getDebounceSeconds(context: Context): Int =
        prefs(context).getInt(KEY_DEBOUNCE_SEC, DEFAULT_DEBOUNCE_SEC).coerceIn(5, 300)

    fun setSafeZone(context: Context, lat: Double, lon: Double, radiusMeters: Float = DEFAULT_SAFE_RADIUS_M) {
        prefs(context).edit()
            .putString(KEY_SAFE_LAT, lat.toString())
            .putString(KEY_SAFE_LON, lon.toString())
            .putFloat(KEY_SAFE_RADIUS_M, radiusMeters)
            .apply()
    }

    fun clearSafeZone(context: Context) {
        prefs(context).edit()
            .remove(KEY_SAFE_LAT)
            .remove(KEY_SAFE_LON)
            .apply()
    }

    fun getSafeZone(context: Context): Pair<Double, Double>? {
        val p = prefs(context)
        val lat = p.getString(KEY_SAFE_LAT, null)?.toDoubleOrNull() ?: return null
        val lon = p.getString(KEY_SAFE_LON, null)?.toDoubleOrNull() ?: return null
        return lat to lon
    }

    fun isInSafeZone(context: Context, lat: Double, lon: Double): Boolean {
        val (safeLat, safeLon) = getSafeZone(context) ?: return false
        val radius = prefs(context).getFloat(KEY_SAFE_RADIUS_M, DEFAULT_SAFE_RADIUS_M)
        val dist = FloatArray(1)
        Location.distanceBetween(safeLat, safeLon, lat, lon, dist)
        return dist[0] <= radius
    }

    fun saveLastSeen(context: Context, lat: Double?, lon: Double?, atMs: Long, posture: String) {
        prefs(context).edit().apply {
            if (lat != null && lon != null) {
                putString(KEY_LAST_LAT, lat.toString())
                putString(KEY_LAST_LON, lon.toString())
            }
            putLong(KEY_LAST_AT, atMs)
            putString(KEY_LAST_POSTURE, posture)
            apply()
        }
    }

    fun saveLastAssistantTurn(context: Context, question: String, answer: String) {
        prefs(context).edit()
            .putString(KEY_LAST_Q, question)
            .putString(KEY_LAST_A, answer)
            .apply()
    }

    /** True only after the user explicitly paused the background connection. */
    fun isMonitorPaused(context: Context): Boolean = prefs(context).getBoolean(KEY_MONITOR_PAUSED, false)

    fun setMonitorPaused(context: Context, paused: Boolean) {
        prefs(context).edit().putBoolean(KEY_MONITOR_PAUSED, paused).apply()
    }

    /** Remembered when the watch app first talks to the phone, so setup can tick "Watch app". */
    fun markWatchSeen(context: Context) {
        prefs(context).edit().putLong(KEY_WATCH_SEEN, System.currentTimeMillis()).apply()
    }

    fun watchSeenAtMs(context: Context): Long? =
        prefs(context).getLong(KEY_WATCH_SEEN, 0L).takeIf { it > 0L }

    fun loadExtras(context: Context): PersistedExtras {
        val p = prefs(context)
        val lastAt = p.getLong(KEY_LAST_AT, 0L).takeIf { it > 0L }
        return PersistedExtras(
            lastSeenLat = p.getString(KEY_LAST_LAT, null)?.toDoubleOrNull(),
            lastSeenLon = p.getString(KEY_LAST_LON, null)?.toDoubleOrNull(),
            lastSeenAtMs = lastAt,
            lastPosture = p.getString(KEY_LAST_POSTURE, null),
            lastAssistantQuestion = p.getString(KEY_LAST_Q, null),
            lastAssistantAnswer = p.getString(KEY_LAST_A, null),
        )
    }
}
