package com.logix727.visorwear.shared

/**
 * Wear OS Data Layer paths shared between the :phone bridge and :wear companion.
 */
object WearPaths {
    const val STATE_DATA_ITEM = "/visor/state"
    const val STATE_JSON_KEY = "snapshot_json"

    const val CMD_PHOTO = "/visor/cmd/photo"
    const val CMD_VIDEO_TOGGLE = "/visor/cmd/video_toggle"
    const val CMD_VIDEO_START = "/visor/cmd/video_start"
    const val CMD_VIDEO_STOP = "/visor/cmd/video_stop"
    const val CMD_SYNC = "/visor/cmd/sync"
    const val CMD_RING_GLASSES = "/visor/cmd/ring_glasses"

    const val ALERT_LEFT_BEHIND = "/visor/alert/left_behind"
}
