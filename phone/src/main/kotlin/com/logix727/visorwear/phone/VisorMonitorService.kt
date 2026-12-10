package com.logix727.visorwear.phone

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import com.google.android.gms.location.LocationServices
import com.macedonga.visor.kit.Visor
import com.macedonga.visor.kit.protocol.GlassesStatus
import com.macedonga.visor.kit.protocol.Scope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/**
 * Foreground monitor service that stays subscribed to Visor status + assistant turns,
 * syncs updates to Wear OS, records last-seen GPS on disconnect, and fires phone + watch
 * left-behind alerts after a configurable debounce outside configured Safe Zones.
 */
class VisorMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    private var debounceJob: Job? = null

    @Volatile
    private var wasConnected = false

    @Volatile
    private var lastPosture = "unknown"

    @Volatile
    private var lastGlassesName = "Visor Glasses"

    @Volatile
    private var lastBattery: Int? = null

    @Volatile
    private var lastStatus: GlassesStatus? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notif = PhoneNotifications.buildMonitorNotification(this, "Connecting to Visor...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                PhoneNotifications.MONITOR_NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(PhoneNotifications.MONITOR_NOTIF_ID, notif)
        }

        _running.value = true
        if (monitorJob?.isActive != true) {
            monitorJob = serviceScope.launch { runMonitorLoop() }
        }
        return START_STICKY
    }

    private suspend fun runMonitorLoop() {
        while (serviceScope.isActive) {
            if (!Visor.isInstalled(this)) {
                PhoneNotifications.updateMonitor(this, "Visor app not installed")
                delay(15_000L)
                continue
            }

            var visor: Visor? = null
            try {
                visor = withTimeout(15_000L) { Visor.connect(this@VisorMonitorService) }
                val scopes = visor.scopes()
                val hasState = Scope.STATE in scopes
                val hasCamera = Scope.CAMERA in scopes
                val hasConversations = Scope.CONVERSATIONS in scopes

                if (!hasState) {
                    PhoneNotifications.updateMonitor(this, "Grant State scope in Visor Wear")
                    delay(10_000L)
                    continue
                }

                coroutineScope {
                    launch {
                        visor.glasses.status.collect { status ->
                            handleStatusUpdate(status, scopesGranted = hasState && hasCamera)
                        }
                    }

                    if (hasConversations) {
                        launch {
                            runCatching {
                                visor.assistant.turns.collect { turn ->
                                    if (turn.answer.isNotBlank()) {
                                        LeftBehindPrefs.saveLastAssistantTurn(
                                            this@VisorMonitorService,
                                            turn.question,
                                            turn.answer,
                                        )
                                        VisorStatePublisher.publish(
                                            this@VisorMonitorService,
                                            VisorStatePublisher.toSnapshot(
                                                context = this@VisorMonitorService,
                                                installed = true,
                                                scopesGranted = hasState && hasCamera,
                                                status = lastStatus,
                                                message = "Assistant updated",
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                PhoneNotifications.updateMonitor(this, "Reconnecting to Visor...")
            } finally {
                runCatching { visor?.close() }
            }

            delay(5_000L)
        }
    }

    private suspend fun handleStatusUpdate(status: GlassesStatus, scopesGranted: Boolean) {
        lastStatus = status
        status.name?.takeIf { it.isNotBlank() }?.let { lastGlassesName = it }
        status.battery?.let { lastBattery = it }

        val posture = derivePosture(status)
        if (status.link.id == "connected") {
            lastPosture = posture
            wasConnected = true
            debounceJob?.cancel()
            debounceJob = null
            PhoneNotifications.cancelLeftBehind(this)
        } else if (status.link.id == "disconnected" && wasConnected) {
            wasConnected = false
            scheduleLeftBehindCheck(scopesGranted)
        }

        val batteryLabel = status.battery?.let { "$it%" } ?: "--"
        PhoneNotifications.updateMonitor(
            this,
            "$lastGlassesName • ${status.link.id} • $batteryLabel",
        )

        runCatching {
            VisorStatePublisher.publish(
                this,
                VisorStatePublisher.toSnapshot(
                    context = this,
                    installed = true,
                    scopesGranted = scopesGranted,
                    status = status,
                    message = "Synced (${status.link.id})",
                ),
            )
        }
    }

    private fun scheduleLeftBehindCheck(scopesGranted: Boolean) {
        debounceJob?.cancel()
        val capturedName = lastGlassesName
        val capturedPosture = lastPosture
        val capturedBattery = lastBattery

        debounceJob = serviceScope.launch {
            val debounceSec = LeftBehindPrefs.getDebounceSeconds(this@VisorMonitorService)
            delay(debounceSec * 1_000L)

            if (lastStatus?.link?.id == "connected") return@launch

            val loc = readLastLocation()
            val now = System.currentTimeMillis()
            LeftBehindPrefs.saveLastSeen(
                context = this@VisorMonitorService,
                lat = loc?.latitude,
                lon = loc?.longitude,
                atMs = now,
                posture = capturedPosture,
            )

            runCatching {
                VisorStatePublisher.publish(
                    this@VisorMonitorService,
                    VisorStatePublisher.toSnapshot(
                        context = this@VisorMonitorService,
                        installed = true,
                        scopesGranted = scopesGranted,
                        status = lastStatus,
                        message = "Disconnected ($capturedPosture)",
                    ),
                )
            }

            val alertsOn = LeftBehindPrefs.isAlertsEnabled(this@VisorMonitorService)
            val inSafeZone = loc != null && LeftBehindPrefs.isInSafeZone(
                this@VisorMonitorService,
                loc.latitude,
                loc.longitude,
            )

            if (alertsOn && !inSafeZone) {
                val alert = com.logix727.visorwear.shared.LeftBehindAlert(
                    glassesName = capturedName,
                    posture = capturedPosture,
                    disconnectedAtMs = now,
                    lat = loc?.latitude,
                    lon = loc?.longitude,
                    battery = capturedBattery,
                )
                PhoneNotifications.showLeftBehind(this@VisorMonitorService, alert)
                runCatching {
                    VisorStatePublisher.sendLeftBehindAlert(this@VisorMonitorService, alert)
                }
            }
        }
    }

    private fun derivePosture(s: GlassesStatus): String = when {
        s.caseBattery != null || s.charging == true -> "in case"
        s.folded == true -> "folded"
        s.worn == true -> "worn"
        else -> "unfolded"
    }

    @SuppressLint("MissingPermission")
    private suspend fun readLastLocation(): Location? {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        return runCatching {
            LocationServices.getFusedLocationProviderClient(this).lastLocation.await()
        }.getOrNull()
    }

    override fun onDestroy() {
        _running.value = false
        debounceJob?.cancel()
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_STOP = "com.logix727.visorwear.phone.STOP_MONITOR"

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, VisorMonitorService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, VisorMonitorService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
