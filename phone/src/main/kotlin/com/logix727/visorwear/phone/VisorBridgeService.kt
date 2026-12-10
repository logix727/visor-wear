package com.logix727.visorwear.phone

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.logix727.visorwear.shared.WearPaths
import com.macedonga.visor.kit.Visor
import com.macedonga.visor.kit.protocol.Scope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Handles remote commands from the Wear OS watch app/tile and pushes updated glasses state back
 * over the Wear OS Data Layer.
 */
class VisorBridgeService : WearableListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMessageReceived(messageEvent: MessageEvent) {
        val path = messageEvent.path
        LeftBehindPrefs.markWatchSeen(this)
        EventLog.add(this, "Watch sent ${path.substringAfterLast('/')}")
        if (path == WearPaths.CMD_PHONE_TORCH) {
            val state = PhoneTorch.toggle(this)
            EventLog.add(this, "Phone torch: ${state ?: "unavailable"}")
            scope.launch {
                runCatching {
                    VisorStatePublisher.sendToWatches(
                        this@VisorBridgeService,
                        WearPaths.ALERT_PHONE_TORCH,
                        (if (state == true) "1" else if (state == false) "0" else "x").toByteArray(),
                    )
                }
            }
            return
        }
        if (path == WearPaths.CMD_ALARM_SILENCE) {
            LeftBehindAlarm.silence(this, tellWatch = false, why = "watch")
            return
        }
        // One shared Visor connection: while the background connection runs, it handles everything.
        if (path in WearPaths.SESSION_COMMANDS || VisorMonitorService.running.value) {
            // Long-running work lives in the monitor service, which owns the Visor connection.
            val started = runCatching {
                VisorMonitorService.command(this, path, messageEvent.data ?: ByteArray(0), fromBackground = true)
            }
            if (started.isFailure) {
                scope.launch {
                    runCatching {
                        VisorStatePublisher.publish(
                            this@VisorBridgeService,
                            VisorStatePublisher.toSnapshot(
                                context = this@VisorBridgeService,
                                installed = Visor.isInstalled(this@VisorBridgeService),
                                scopesGranted = false,
                                status = null,
                                message = "Open Visor Wear on the phone and tap Start Monitor",
                            ),
                        )
                    }
                }
            }
            return
        }
        scope.launch {
            handleCommand(path)
        }
    }

    private suspend fun handleCommand(path: String) {
        if (!Visor.isInstalled(this)) {
            VisorStatePublisher.publish(
                this,
                VisorStatePublisher.toSnapshot(
                    context = this,
                    installed = false,
                    scopesGranted = false,
                    status = null,
                    message = "Visor app not installed on phone",
                ),
            )
            return
        }

        var visor: Visor? = null
        try {
            visor = withTimeout(12_000L) { Visor.connect(this@VisorBridgeService) }
            val scopes = visor.scopes()
            val hasState = Scope.STATE in scopes
            val hasCamera = Scope.CAMERA in scopes
            val hasVoice = Scope.VOICE in scopes

            var status = if (hasState) withTimeout(5_000L) { visor.glasses.status.first() } else null
            val resultMsg = when (path) {
                WearPaths.CMD_SYNC -> if (hasState) "Synced" else "Grant State scope in phone app"
                WearPaths.CMD_PHOTO -> {
                    if (!hasCamera) {
                        "Grant Camera scope in phone app"
                    } else {
                        visor.camera.takePhoto()
                        "Photo captured"
                    }
                }
                WearPaths.CMD_VIDEO_START -> {
                    if (!hasCamera) {
                        "Grant Camera scope in phone app"
                    } else {
                        visor.camera.startVideo()
                        "Recording started"
                    }
                }
                WearPaths.CMD_VIDEO_STOP -> {
                    if (!hasCamera) {
                        "Grant Camera scope in phone app"
                    } else {
                        visor.camera.stopVideo()
                        "Recording stopped"
                    }
                }
                WearPaths.CMD_VIDEO_TOGGLE -> {
                    if (!hasCamera) {
                        "Grant Camera scope in phone app"
                    } else if (status?.recording == true) {
                        visor.camera.stopVideo()
                        "Recording stopped"
                    } else {
                        visor.camera.startVideo()
                        "Recording started"
                    }
                }
                WearPaths.CMD_RING_GLASSES -> {
                    if (!hasVoice) {
                        "Grant Voice scope in phone app"
                    } else {
                        visor.voice.speak("Here are your glasses! Here are your glasses!")
                        "Ringing glasses"
                    }
                }
                else -> "Unknown command"
            }

            if (hasState) {
                status = withTimeout(5_000L) { visor.glasses.status.first() }
            }

            VisorStatePublisher.publish(
                this,
                VisorStatePublisher.toSnapshot(
                    context = this,
                    installed = true,
                    scopesGranted = hasState && hasCamera,
                    status = status,
                    message = resultMsg,
                ),
            )
        } catch (e: Exception) {
            runCatching {
                VisorStatePublisher.publish(
                    this,
                    VisorStatePublisher.toSnapshot(
                        context = this,
                        installed = true,
                        scopesGranted = false,
                        status = null,
                        message = (e.message ?: "Visor command failed").also { EventLog.add(this@VisorBridgeService, "Bridge error: $it") },
                    ),
                )
            }
        } finally {
            runCatching { visor?.close() }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
