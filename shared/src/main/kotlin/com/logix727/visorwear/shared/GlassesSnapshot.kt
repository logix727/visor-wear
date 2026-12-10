package com.logix727.visorwear.shared

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Serializable snapshot of Visor + glasses state synced from :phone to :wear.
 */
@Serializable
data class GlassesSnapshot(
    val visorInstalled: Boolean = false,
    val visorScopesGranted: Boolean = false,
    val paired: Boolean = false,
    val link: String = "disconnected",
    val model: String? = null,
    val name: String? = null,
    val battery: Int? = null,
    val caseBattery: Int? = null,
    val charging: Boolean = false,
    val worn: Boolean = false,
    val folded: Boolean = false,
    val recording: Boolean = false,
    val updatedAtMs: Long = 0L,
    val lastStatusMessage: String = "Waiting for phone sync",
) {
    fun toJson(): String = json.encodeToString(this)

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun fromJson(raw: String): GlassesSnapshot =
            runCatching { json.decodeFromString<GlassesSnapshot>(raw) }.getOrDefault(GlassesSnapshot())
    }
}
