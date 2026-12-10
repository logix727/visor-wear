package com.logix727.visorwear.wear

import androidx.wear.protolayout.ActionBuilders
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
import com.logix727.visorwear.shared.WearPaths

private const val ACTION_PHOTO = "cmd_photo"
private const val ACTION_VIDEO = "cmd_video"
private const val ACTION_SYNC = "cmd_sync"

class VisorTileService : Material3TileService() {

    override suspend fun MaterialScope.tileResponse(requestParams: RequestBuilders.TileRequest): Tile {
        when (requestParams.currentState.lastClickableId) {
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
        val headerText = "${snap.name ?: "Visor"} • $linkBadge"
        val storageSuffix = snap.storageFreeMb?.let { mb ->
            if (mb >= 1024L) " • ${"%.1f".format(mb / 1024.0)}G" else " • ${mb}M"
        }.orEmpty()
        val metricsText = "G ${snap.battery?.let { "$it%" } ?: "--"} • C ${snap.caseBattery?.let { "$it%" } ?: "--"}$storageSuffix"

        val photoClick = ModifiersBuilders.Clickable.Builder()
            .setId(ACTION_PHOTO)
            .setOnClick(ActionBuilders.LoadAction.Builder().build())
            .build()

        val videoClick = ModifiersBuilders.Clickable.Builder()
            .setId(ACTION_VIDEO)
            .setOnClick(ActionBuilders.LoadAction.Builder().build())
            .build()

        val syncClick = ModifiersBuilders.Clickable.Builder()
            .setId(ACTION_SYNC)
            .setOnClick(ActionBuilders.LoadAction.Builder().build())
            .build()

        return tile(
            timeline = timeline(
                timelineEntry(
                    primaryLayout(
                        titleSlot = {
                            text(text = LayoutString(headerText))
                        },
                        labelForBottomSlot = {
                            text(text = LayoutString(metricsText))
                        },
                        mainSlot = {
                            buttonGroup {
                                buttonGroupItem {
                                    textButton(
                                        onClick = photoClick,
                                        labelContent = { text(text = LayoutString("Photo")) },
                                    )
                                }
                                buttonGroupItem {
                                    textButton(
                                        onClick = videoClick,
                                        labelContent = {
                                            text(text = LayoutString(if (snap.recording) "Stop" else "Video"))
                                        },
                                        colors = if (snap.recording) {
                                            ButtonColors(
                                                containerColor = colorScheme.error,
                                                labelColor = colorScheme.onError,
                                            )
                                        } else {
                                            ButtonColors(
                                                containerColor = colorScheme.secondaryContainer,
                                                labelColor = colorScheme.onSecondaryContainer,
                                            )
                                        },
                                    )
                                }
                            }
                        },
                        bottomSlot = {
                            textEdgeButton(
                                onClick = syncClick,
                                labelContent = { text(text = LayoutString("Sync")) },
                            )
                        },
                    ),
                ),
            ),
        )
    }
}
