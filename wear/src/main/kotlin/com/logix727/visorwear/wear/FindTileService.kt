package com.logix727.visorwear.wear

import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ModifiersBuilders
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

private const val ACTION_RING = "find_ring"

/** "Find Glasses" tile: last-seen info + Ring / Radar / Map in one swipe. */
class FindTileService : Material3TileService() {

    override suspend fun MaterialScope.tileResponse(requestParams: RequestBuilders.TileRequest): Tile {
        if (requestParams.currentState.lastClickableId == ACTION_RING) {
            WearCommandSender.send(this@FindTileService, WearPaths.CMD_RING_GLASSES)
            EventLog.add(this@FindTileService, "Tile: ring")
        }
        val snap = WearStateStore.load(this@FindTileService)
        val status = when (snap.link) {
            "connected" -> "With your phone"
            "connecting" -> "Connecting…"
            else -> snap.lastSeenAtMs?.let { "Last seen ${ago(System.currentTimeMillis() - it)}" } ?: "Not connected"
        }

        fun launch(id: String, cls: Class<*>) = ModifiersBuilders.Clickable.Builder()
            .setId(id)
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder().setPackageName(packageName).setClassName(cls.name).build(),
                    )
                    .build(),
            )
            .build()
        val ring = ModifiersBuilders.Clickable.Builder()
            .setId(ACTION_RING)
            .setOnClick(ActionBuilders.LoadAction.Builder().build())
            .build()

        return tile(
            timeline = timeline(
                timelineEntry(
                    primaryLayout(
                        titleSlot = {
                            text(
                                text = LayoutString(
                                    "Glasses ${snap.battery?.let { "$it%" } ?: "--"} • Case ${snap.caseBattery?.let { "$it%" } ?: "--"}",
                                ),
                            )
                        },
                        labelForBottomSlot = { text(text = LayoutString(status)) },
                        mainSlot = {
                            buttonGroup {
                                buttonGroupItem {
                                    textButton(onClick = ring, labelContent = { text(text = LayoutString("Ring")) })
                                }
                                buttonGroupItem {
                                    textButton(
                                        onClick = launch("find_radar", WatchRadarActivity::class.java),
                                        labelContent = { text(text = LayoutString("Radar")) },
                                    )
                                }
                            }
                        },
                        bottomSlot = {
                            textEdgeButton(
                                onClick = launch("find_open", WearMainActivity::class.java),
                                labelContent = { text(text = LayoutString("Open")) },
                            )
                        },
                    ),
                ),
            ),
        )
    }

    private fun ago(ms: Long): String {
        val min = ms / 60_000
        return when {
            min < 1 -> "just now"
            min < 60 -> "${min}m ago"
            min < 48 * 60 -> "${min / 60}h ago"
            else -> "${min / (24 * 60)}d ago"
        }
    }
}
