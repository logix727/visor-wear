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

/** Glanceable glasses status + Photo / Video / Live AI wrist triggers. */
class VisorTileService : Material3TileService() {

    override suspend fun MaterialScope.tileResponse(requestParams: RequestBuilders.TileRequest): Tile {
        val before = WearStateStore.load(this@VisorTileService)
        when (requestParams.currentState.lastClickableId) {
            ACTION_LIVE_AI -> if (before.liveAiActive || SetupHint.aiBlocker(before) == null) {
                WearCommandSender.send(this@VisorTileService, WearPaths.CMD_LIVE_AI_TOGGLE)
            }
            ACTION_PHOTO -> WearCommandSender.send(this@VisorTileService, WearPaths.CMD_PHOTO)
            ACTION_VIDEO -> WearCommandSender.send(this@VisorTileService, WearPaths.CMD_VIDEO_TOGGLE)
            ACTION_SYNC -> WearCommandSender.send(this@VisorTileService, WearPaths.CMD_SYNC)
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
            else -> null
        }
        val headerText = when {
            pending != null -> pending
            hint != null -> hint
            snap.liveAiActive -> "Live AI • listening"
            snap.recording -> "${snap.name ?: "Visor"} • REC"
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
        val aiBlocked = !snap.liveAiActive && SetupHint.aiBlocker(snap) != null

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
                            // 2 x 2: capture on top, Ask + Light below.
                            fun row(vararg items: LayoutElementBuilders.LayoutElement) =
                                buttonGroup(height = DimensionBuilders.weight(1f)) { items.forEach { buttonGroupItem { it } } }
                            LayoutElementBuilders.Column.Builder()
                                .setWidth(DimensionBuilders.expand())
                                .setHeight(DimensionBuilders.expand())
                                .addContent(
                                    row(
                                        textButton(
                                            onClick = click(ACTION_PHOTO),
                                            labelContent = { text(text = LayoutString("Photo")) },
                                        ),
                                        textButton(
                                            onClick = click(ACTION_VIDEO),
                                            labelContent = { text(text = LayoutString(if (snap.recording) "Stop" else "Video")) },
                                            colors = if (snap.recording) {
                                                ButtonColors(containerColor = colorScheme.error, labelColor = colorScheme.onError)
                                            } else {
                                                idle
                                            },
                                        ),
                                    ),
                                )
                                .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(DimensionBuilders.dp(4f)).build())
                                .addContent(
                                    row(
                                        textButton(
                                            onClick = launch("tile_ask", WearMainActivity::class.java, WearMainActivity.EXTRA_ASK),
                                            labelContent = { text(text = LayoutString("Ask")) },
                                            colors = idle,
                                        ),
                                        textButton(
                                            onClick = launch("tile_light", FlashlightActivity::class.java, null),
                                            labelContent = { text(text = LayoutString("Light")) },
                                            colors = idle,
                                        ),
                                    ),
                                )
                                .build()
                        },
                        bottomSlot = {
                            textEdgeButton(
                                onClick = if (hint != null) openApp else if (snap.liveAiActive) click(ACTION_LIVE_AI) else openApp,
                                labelContent = {
                                    text(text = LayoutString(if (hint != null) "Fix" else if (snap.liveAiActive) "End Live AI" else "More"))
                                },
                            )
                        },
                    ),
                ),
            ),
        )
    }
}
