package com.logix727.visorwear.shared

/**
 * Wear OS Data Layer paths shared between the :phone bridge and :wear companion.
 */
object WearPaths {
    const val STATE_DATA_ITEM = "/visor/state"
    const val STATE_JSON_KEY = "snapshot_json"

    const val CMD_PREFIX = "/visor/cmd"
    const val CMD_PHOTO = "/visor/cmd/photo"
    const val CMD_VIDEO_TOGGLE = "/visor/cmd/video_toggle"
    const val CMD_VIDEO_START = "/visor/cmd/video_start"
    const val CMD_VIDEO_STOP = "/visor/cmd/video_stop"
    const val CMD_SYNC = "/visor/cmd/sync"
    const val CMD_RING_GLASSES = "/visor/cmd/ring_glasses"

    /** v0.2.0 — hands-free Live AI session (camera frame + wearer speech -> AI -> glasses speaker). */
    const val CMD_LIVE_AI_TOGGLE = "/visor/cmd/live_ai_toggle"
    const val CMD_LIVE_AI_START = "/visor/cmd/live_ai_start"
    const val CMD_LIVE_AI_STOP = "/visor/cmd/live_ai_stop"

    /** v0.3.0 — wrist prompt (UTF-8 question payload), viewfinder, multi-pair switcher (UTF-8 serial payload). */
    const val CMD_ASK = "/visor/cmd/ask"
    const val CMD_ASK_VISION = "/visor/cmd/ask_vision"
    const val CMD_VIEWFINDER_START = "/visor/cmd/viewfinder_start"
    const val CMD_VIEWFINDER_STOP = "/visor/cmd/viewfinder_stop"
    const val CMD_SELECT_PAIR = "/visor/cmd/select_pair"

    /** Phone -> watch messages. */
    const val ALERT_PREFIX = "/visor/alert"
    const val ALERT_LEFT_BEHIND = "/visor/alert/left_behind"
    const val VIEWFINDER_FRAME = "/visor/alert/viewfinder_frame"
    const val VIEWFINDER_ENDED = "/visor/alert/viewfinder_ended"

    /** v0.4.0 — phone -> watch standalone profile (JSON [StandaloneProfile]). */
    const val STANDALONE_PROFILE = "/visor/alert/standalone_profile"

    /** Commands whose work outlives a single message and are run inside the phone's monitor service. */
    /** Glasses light: lights the glasses' white LED (by recording a short clip). Toggle; auto-off after 30 s. */
    const val CMD_GLASSES_LIGHT = "/visor/cmd/glasses_light"

    /** Phone flashlight, toggled from the watch; the phone answers with ALERT_PHONE_TORCH ("1"/"0"). */
    const val CMD_PHONE_TORCH = "/visor/cmd/phone_torch"
    const val ALERT_PHONE_TORCH = "/visor/alert/phone_torch"

    /** Left-behind alarm: either side silences both. Watch → phone command, phone → watch alert. */
    const val CMD_ALARM_SILENCE = "/visor/cmd/alarm_silence"
    const val ALERT_ALARM_SILENCED = "/visor/alert/alarm_silenced"

    /** Phone → watch: the glasses owner identity, sent only when the user opts in to the direct link. */
    const val WATCH_IDENTITY = "/visor/alert/watch_identity"

    /** Wear capability the phone app advertises; the watch watches it to know when the phone is gone. */
    const val CAPABILITY_PHONE = "visor_wear_phone"

    val SESSION_COMMANDS = setOf(
        CMD_LIVE_AI_TOGGLE, CMD_LIVE_AI_START, CMD_LIVE_AI_STOP,
        CMD_ASK, CMD_ASK_VISION, CMD_VIEWFINDER_START, CMD_VIEWFINDER_STOP, CMD_SELECT_PAIR, CMD_RING_GLASSES, CMD_GLASSES_LIGHT,
    )
}
