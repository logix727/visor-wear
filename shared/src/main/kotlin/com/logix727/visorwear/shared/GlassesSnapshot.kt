package com.logix727.visorwear.shared

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val sharedJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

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
    val serial: String? = null,
    val firmware: String? = null,
    val throttling: Boolean = false,
    val liveAiActive: Boolean = false,
    /** The glasses' LED is on as a light (a short clip is recording for it). */
    val glassesLightOn: Boolean = false,
    val viewfinderActive: Boolean = false,
    val pairs: List<PairInfo> = emptyList(),
    val storageFreeMb: Long? = null,
    val storageTotalMb: Long? = null,
    val lastSeenLat: Double? = null,
    val lastSeenLon: Double? = null,
    val lastSeenAtMs: Long? = null,
    val lastPosture: String? = null,
    val lastAssistantQuestion: String? = null,
    val lastAssistantAnswer: String? = null,
    /** Phone has a usable AI provider configured (Live AI / Ask need it). */
    val aiReady: Boolean = false,
    /** Phone background monitor is running (Live AI / viewfinder / alerts need it). */
    val monitorOn: Boolean = false,
    /** How the watch reaches the glasses right now: "phone", "direct" (watch Bluetooth) or "lte" (AI only). */
    val route: String = "phone",
    /** The phone's camera flashlight is on (toggled from the watch). */
    val phoneTorchOn: Boolean = false,
    val updatedAtMs: Long = 0L,
    val lastStatusMessage: String = "Waiting for phone sync",
) {
    fun toJson(): String = sharedJson.encodeToString(this)

    companion object {
        fun fromJson(raw: String): GlassesSnapshot =
            runCatching { sharedJson.decodeFromString<GlassesSnapshot>(raw) }.getOrDefault(GlassesSnapshot())
    }
}

/**
 * Payload sent from :phone to :wear when the glasses stay disconnected beyond the left-behind debounce.
 */
@Serializable
data class LeftBehindAlert(
    val glassesName: String,
    val posture: String,
    val disconnectedAtMs: Long,
    val lat: Double? = null,
    val lon: Double? = null,
    val battery: Int? = null,
) {
    fun toJson(): String = sharedJson.encodeToString(this)

    companion object {
        fun fromJson(raw: String): LeftBehindAlert =
            runCatching { sharedJson.decodeFromString<LeftBehindAlert>(raw) }.getOrDefault(
                LeftBehindAlert(
                    glassesName = "Visor Glasses",
                    posture = "disconnected",
                    disconnectedAtMs = System.currentTimeMillis(),
                ),
            )
    }
}

/** One paired pair of glasses as listed by Visor (`Scope.PAIRS`). */
@Serializable
data class PairInfo(
    val serial: String,
    val name: String? = null,
    val active: Boolean = false,
    val battery: Int? = null,
    val caseBattery: Int? = null,
    val lastSeenMs: Long? = null,
)
