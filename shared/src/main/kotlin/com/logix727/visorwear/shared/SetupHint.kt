package com.logix727.visorwear.shared

/**
 * One plain-language line telling the wearer what (if anything) is in the way, shared by the watch
 * app, Tile and tests. Returns null when everything is ready.
 */
object SetupHint {
    /** Snapshots older than this mean the phone side is not syncing. */
    const val STALE_MS = 30 * 60_000L

    fun of(s: GlassesSnapshot, nowMs: Long = System.currentTimeMillis()): String? = when {
        s.updatedAtMs == 0L -> "Open Visor Wear on your phone"
        !s.visorInstalled -> "Install Visor on your phone"
        !s.visorScopesGranted -> "Finish setup on your phone"
        !s.monitorOn && nowMs - s.updatedAtMs > STALE_MS -> "Open Visor Wear on your phone"
        s.link == "connecting" -> "Glasses connecting…"
        s.link != "connected" && s.charging -> "Glasses are in the case"
        s.link != "connected" -> "Glasses not connected"
        else -> null
    }

    /** Why Live AI / Ask can't run right now, or null if they can. */
    fun aiBlocker(s: GlassesSnapshot): String? = when {
        of(s) != null -> of(s)
        !s.aiReady -> "Add an AI key on your phone"
        else -> null
    }
}
