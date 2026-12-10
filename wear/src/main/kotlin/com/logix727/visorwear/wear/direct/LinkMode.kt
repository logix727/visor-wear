package com.logix727.visorwear.wear.direct

import android.content.Context

/** How the watch reaches the glasses. AUTO: via the phone while it is around, directly when it is gone. */
enum class LinkMode(val label: String) {
    AUTO("Auto"),
    PHONE("Phone only"),
    WATCH("Watch only");

    fun next(): LinkMode = entries[(ordinal + 1) % entries.size]

    companion object {
        private const val PREFS = "visor_wear_link"
        private const val KEY = "mode"

        fun get(context: Context): LinkMode =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
                ?.let { runCatching { valueOf(it) }.getOrNull() } ?: AUTO

        fun set(context: Context, mode: LinkMode) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, mode.name).apply()
        }
    }
}
