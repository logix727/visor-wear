package com.logix727.visorwear.wear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.VibrationEffect
import android.os.Vibrator
import com.logix727.visorwear.shared.FinderTone
import com.logix727.visorwear.shared.LeftBehindAlert
import com.logix727.visorwear.shared.WearPaths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Wrist side of the left-behind alarm: finder chirp on the watch speaker + strong buzz until silenced. */
internal object WatchAlarm {
    private const val CHANNEL = "visor_alarm"
    private const val NOTIF_ID = 2004
    private const val MAX_RING_MS = 10 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var track: AudioTrack? = null
    private var cap: Job? = null
    private var savedVolume: Int? = null

    private val _ringing = MutableStateFlow<LeftBehindAlert?>(null)
    val ringing: StateFlow<LeftBehindAlert?> = _ringing.asStateFlow()

    fun start(context: Context, alert: LeftBehindAlert) {
        val app = context.applicationContext
        if (_ringing.value != null) return
        _ringing.value = alert
        EventLog.add(app, "ALARM on watch")
        refreshTile(app)
        scope.launch {
            showFullScreen(app)
            play(app)
            vibrator(app)?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 300, 700, 300), 0))
            cap = launch {
                delay(MAX_RING_MS)
                silence(app, tellPhone = true, why = "timed out")
            }
        }
    }

    fun silence(context: Context, tellPhone: Boolean, why: String) {
        val app = context.applicationContext
        if (_ringing.value == null) return
        _ringing.value = null
        EventLog.add(app, "Watch alarm silenced ($why)")
        refreshTile(app)
        scope.launch {
            cap?.cancel()
            runCatching { track?.stop() }
            runCatching { track?.release() }
            track = null
            savedVolume?.let { runCatching { app.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, it, 0) } }
            savedVolume = null
            vibrator(app)?.cancel()
            app.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
            if (tellPhone) launch(Dispatchers.IO) { WearCommandSender.send(app, WearPaths.CMD_ALARM_SILENCE) }
        }
    }

    private fun refreshTile(context: Context) {
        runCatching { androidx.wear.tiles.TileService.getUpdater(context).requestUpdate(VisorTileService::class.java) }
    }

    private fun vibrator(context: Context): Vibrator? =
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }

    private fun play(context: Context) {
        val am = context.getSystemService(AudioManager::class.java)
        runCatching {
            savedVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        }
        val pcm = FinderTone.loop()
        track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(FinderTone.SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
                .apply {
                    write(pcm, 0, pcm.size)
                    setLoopPoints(0, pcm.size, -1)
                    play()
                }
        }.onFailure { EventLog.add(context, "Watch alarm sound failed: ${it.javaClass.simpleName}") }.getOrNull()
    }

    private fun showFullScreen(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Left-behind alarm", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                setBypassDnd(true)
            },
        )
        val screen = PendingIntent.getActivity(
            context, 7, Intent(context, WatchAlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        nm.notify(
            NOTIF_ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_glasses_battery)
                .setContentTitle("Glasses left behind!")
                .setContentText("Tap to silence")
                .setCategory(Notification.CATEGORY_ALARM)
                .setOngoing(true)
                .setFullScreenIntent(screen, true)
                .setContentIntent(screen)
                .build(),
        )
        // Also open it straight away when the watch allows it.
        runCatching { context.startActivity(Intent(context, WatchAlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
