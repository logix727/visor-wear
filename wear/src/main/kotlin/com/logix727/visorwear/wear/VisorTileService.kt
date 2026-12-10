package com.logix727.visorwear.wear

import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.material3.ButtonColors
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.buttonGroup
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textButton
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.types.LayoutString
import androidx.wear.tiles.Material3TileService
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders.Tile
import androidx.wear.tiles.tile
import androidx.wear.tiles.timeline
import androidx.wear.tiles.timelineEntry
import com.logix727.visorwear.shared.SetupHint
import com.logix727.visorwear.shared.WearPaths

private const val ACTION_PHOTO = "cmd_photo"
private const val ACTION_VIDEO = "cmd_video"
private const val ACTION_LIVE_AI = "cmd_live_ai"
private const val ACTION_SYNC = "cmd_sync"
private const val ACTION_LIGHT = "cmd_glasses_light"
private const val ACTION_RING = "cmd_ring"
private const val ACTION_PHONE_LIGHT = "cmd_phone_light"
private const val ACTION_SILENCE = "cmd_silence"

/**
 * The one tile. Batteries on top, and buttons that follow the situation:
 * awake → Photo, Video, Ask, Light, Ring; asleep/away → Radar, Phone light, Ask, Retry;
 * alarm ringing → one big Silence. Edge button opens the phone app (or Fix / End Live AI).
 */
class VisorTileService : Material3TileService() {

    override suspend fun MaterialScope.tileResponse(requestParams: RequestBuilders.TileRequest): Tile {
        val before = WearStateStore.load(this@VisorTileService)
        when (requestParams.currentState.lastClickableId) {
            ACTION_LIVE_AI -> if (before.liveAiActive || SetupHint.aiBlocker(before) == null) {
                WearStateStore.save(this@VisorTileService, before.copy(liveAiActive = !before.liveAiActive))
                WearCommandSender.send(this@VisorTileService, WearPaths.CMD_LIVE_AI_TOGGLE)
            }
            ACTION_PHOTO -> WearCommandSender.send(this@VisorTileService, WearPaths.CMD_PHOTO)
            ACTION_VIDEO -> WearCommandSender.send(this@VisorTileService, WearPaths.CMD_VIDEO_TOGGLE)
            ACTION_SYNC -> WearCommandSender.send(this@VisorTileService, WearPaths.CMD_SYNC)
            ACTION_LIGHT -> WearCommandSender.send(this@VisorTileService, WearPaths.CMD_GLASSES_LIGHT)
            ACTION_RING -> WearCommandSender.send(this@VisorTileService, WearPaths.CMD_RING_GLASSES)
            ACTION_PHONE_LIGHT -> WearCommandSender.send(this@VisorTileService, WearPaths.CMD_PHONE_TORCH)
            ACTION_SILENCE -> WatchAlarm.silence(this@VisorTileService, tellPhone = true, why = "tile")
        }

        val snap = WearStateStore.load(this@VisorTileService)
        val linkBadge = when (snap.link) {
            "connected" -> "Connected"
            "connecting" -> "Connecting"
            else -> "Offline"
        }
        val hint = SetupHint.of(snap)
        // Instant feedback: say what the tap is doing without waiting for the phone's round trip.
        val pending = when (requestParams.currentState.lastClickableId) {
            ACTION_PHOTO -> "Taking photo…"
            ACTION_VIDEO -> if (before.recording) "Stopping video…" else "Starting video…"
            ACTION_LIVE_AI -> "Ending Live AI…"
            ACTION_LIGHT -> if (before.glassesLightOn) "Light off…" else "Glasses light on…"
            ACTION_RING -> "Ringing…"
            ACTION_PHONE_LIGHT -> "Phone light…"
            ACTION_SYNC -> "Checking…"
            else -> null
        }
        val headerText = when {
            pending != null -> pending
            hint != null -> hint
            snap.liveAiActive -> "Live AI • listening"
            snap.glassesLightOn -> "Glasses light on"
            snap.recording -> "${snap.name ?: "Visor"} • REC"
            snap.link != "connected" -> "Asleep or away • open them"
            else -> "${snap.name ?: "Visor"} • $linkBadge"
        }
        val storageSuffix = snap.storageFreeMb?.let { mb ->
            if (mb >= 1024L) " • ${"%.1f".format(mb / 1024.0)}G" else " • ${mb}M"
        }.orEmpty()
        val batteryText = "Glasses ${snap.battery?.let { "$it%" } ?: "--"}${if (snap.charging) "⚡" else ""} • Case ${snap.caseBattery?.let { "$it%" } ?: "--"}"
        // Batteries are the headline; the status (or the one thing to fix) goes underneath.
        val routeSuffix = if (snap.route == "direct") " • direct" else ""
        val metricsText = headerText + routeSuffix + storageSuffix

        fun click(id: String) = ModifiersBuilders.Clickable.Builder()
            .setId(id)
            .setOnClick(ActionBuilders.LoadAction.Builder().build())
            .build()

        fun launch(id: String, cls: Class<*>, boolExtra: String?) = ModifiersBuilders.Clickable.Builder()
            .setId(id)
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(packageName)
                            .setClassName(cls.name)
                            .apply { if (boolExtra != null) addKeyToExtraMapping(boolExtra, ActionBuilders.booleanExtra(true)) }
                            .build(),
                    )
                    .build(),
            )
            .build()

        val openApp = ModifiersBuilders.Clickable.Builder()
            .setId("open_app")
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(packageName)
                            .setClassName(WearMainActivity::class.java.name)
                            .build(),
                    )
                    .build(),
            )
            .build()
        val alarmOn = WatchAlarm.ringing.value != null

        val idle = ButtonColors(
            containerColor = colorScheme.secondaryContainer,
            labelColor = colorScheme.onSecondaryContainer,
        )

        return tile(
            timeline = timeline(
                timelineEntry(
                    primaryLayout(
                        titleSlot = { text(text = LayoutString(batteryText)) },
                        labelForBottomSlot = { text(text = LayoutString(metricsText)) },
                        mainSlot = {
                            fun btn(id: String, label: String, colors: ButtonColors = idle, onClick: ModifiersBuilders.Clickable = click(id)) =
                                textButton(onClick = onClick, labelContent = { text(text = LayoutString(label)) }, colors = colors)
                            fun row(vararg items: LayoutElementBuilders.LayoutElement) =
                                buttonGroup(height = DimensionBuilders.weight(1f)) { items.forEach { buttonGroupItem { it } } }
                            fun grid(top: List<LayoutElementBuilders.LayoutElement>, bottom: List<LayoutElementBuilders.LayoutElement>) =
                                LayoutElementBuilders.Column.Builder()
                                    .setWidth(DimensionBuilders.expand())
                                    .setHeight(DimensionBuilders.expand())
                                    .addContent(row(*top.toTypedArray()))
                                    .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(DimensionBuilders.dp(4f)).build())
                                    .addContent(row(*bottom.toTypedArray()))
                                    .build()
                            val danger = ButtonColors(containerColor = colorScheme.error, labelColor = colorScheme.onError)
                            val lit = ButtonColors(containerColor = colorScheme.primary, labelColor = colorScheme.onPrimary)
                            val ask = btn("tile_ask", "Ask", onClick = launch("tile_ask", WearMainActivity::class.java, WearMainActivity.EXTRA_ASK))
                            when {
                                alarmOn -> row(btn(ACTION_SILENCE, "SILENCE", danger))
                                snap.link != "connected" -> grid(
                                    listOf(
                                        btn("tile_radar", "Radar", onClick = launch("tile_radar", WatchRadarActivity::class.java, null)),
                                        btn(ACTION_PHONE_LIGHT, if (snap.phoneTorchOn) "Phone ✓" else "Phone 🔦", if (snap.phoneTorchOn) lit else idle),
                                    ),
                                    listOf(ask, btn(ACTION_SYNC, "Retry")),
                                )
                                else -> grid(
                                    listOf(
                                        btn(ACTION_PHOTO, "Photo"),
                                        if (snap.recording && !snap.glassesLightOn) btn(ACTION_VIDEO, "Stop", danger) else btn(ACTION_VIDEO, "Video"),
                                    ),
                                    listOf(
                                        ask,
                                        btn(ACTION_LIGHT, if (snap.glassesLightOn) "Off" else "Light", if (snap.glassesLightOn) lit else idle),
                                        btn(ACTION_RING, "Ring"),
                                    ),
                                )
                            }
                        },
                        bottomSlot = {
                            textEdgeButton(
                                onClick = when {
                                    hint != null -> openApp
                                    snap.liveAiActive -> click(ACTION_LIVE_AI)
                                    else -> launch("open_phone", OpenOnPhoneActivity::class.java, null)
                                },
                                labelContent = {
                                    text(text = LayoutString(if (hint != null) "Fix" else if (snap.liveAiActive) "End Live AI" else "Phone app"))
                                },
                            )
                        },
                    ),
                ),
            ),
        )
    }
}
