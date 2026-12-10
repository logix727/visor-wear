package com.logix727.visorwear.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.VibrationEffect
import android.os.VibratorManager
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

/**
 * "You walked away from your glasses" alarm: alarm sound at full alarm volume (plays in silent mode),
 * continuous vibration, and a full-screen Silence screen. Rings until silenced here or on the watch,
 * or until the glasses reconnect. Safety cap: 10 minutes.
 */
internal object LeftBehindAlarm {
    private const val CHANNEL = "visor_alarm"
    private const val NOTIF_ID = 1003
    private const val MAX_RING_MS = 10 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var player: AudioTrack? = null
    private var capJob: Job? = null
    private var savedAlarmVolume: Int? = null

    private val _ringing = MutableStateFlow<LeftBehindAlert?>(null)
    val ringing: StateFlow<LeftBehindAlert?> = _ringing.asStateFlow()

    fun start(context: Context, alert: LeftBehindAlert) {
        val app = context.applicationContext
        if (_ringing.value != null) return
        _ringing.value = alert
        EventLog.add(app, "ALARM: walked away from glasses")
        scope.launch {
            showFullScreen(app, alert)
            playSound(app)
            vibrate(app)
            capJob = launch {
                delay(MAX_RING_MS)
                silence(app, tellWatch = true, why = "alarm timed out")
            }
        }
    }

    fun silence(context: Context, tellWatch: Boolean, why: String) {
        val app = context.applicationContext
        if (_ringing.value == null) return
        _ringing.value = null
        EventLog.add(app, "Alarm silenced ($why)")
        scope.launch {
            capJob?.cancel()
            runCatching { player?.stop() }
            runCatching { player?.release() }
            player = null
            savedAlarmVolume?.let { v ->
                runCatching { app.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, v, 0) }
            }
            savedAlarmVolume = null
            runCatching { app.getSystemService(VibratorManager::class.java).defaultVibrator.cancel() }
            app.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
            if (tellWatch) launch(Dispatchers.IO) {
                runCatching { VisorStatePublisher.sendToWatches(app, WearPaths.ALERT_ALARM_SILENCED, ByteArray(0)) }
            }
        }
    }

    private fun playSound(context: Context) {
        val am = context.getSystemService(AudioManager::class.java)
        // Full volume on the alarm stream, put back when silenced.
        runCatching {
            savedAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        }
        val pcm = FinderTone.loop()
        player = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(FinderTone.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
                .apply {
                    write(pcm, 0, pcm.size)
                    setLoopPoints(0, pcm.size, -1)
                    play()
                }
        }.onFailure { EventLog.add(context, "Alarm sound failed: ${it.javaClass.simpleName}") }.getOrNull()
    }

    private fun vibrate(context: Context) {
        runCatching {
            val pattern = longArrayOf(0, 800, 400, 800, 400)
            val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
            val effect = VibrationEffect.createWaveform(pattern, 0)
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                vibrator.vibrate(effect, android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_ALARM))
            } else {
                vibrator.vibrate(effect)
            }
        }
    }

    private fun showFullScreen(context: Context, alert: LeftBehindAlert) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Left-behind alarm", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Rings when you walk away from your glasses"
                setSound(null, null) // the alarm sound is played directly, at alarm volume
                setBypassDnd(true)
            },
        )
        val screen = PendingIntent.getActivity(
            context, 5,
            Intent(context, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val silence = PendingIntent.getBroadcast(
            context, 6, Intent(context, AlarmSilenceReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("You left your glasses behind!")
            .setContentText("${alert.glassesName} are back where you were. Tap to see the map.")
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setFullScreenIntent(screen, true)
            .setContentIntent(screen)
            .addAction(Notification.Action.Builder(null, "Silence", silence).build())
            .build()
        nm.notify(NOTIF_ID, n)
    }
}
