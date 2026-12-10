package com.logix727.visorwear.phone

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.IBinder
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.logix727.visorwear.shared.AiClient
import com.logix727.visorwear.shared.LeftBehindAlert
import com.logix727.visorwear.shared.PairInfo
import com.logix727.visorwear.shared.WearPaths
import com.macedonga.visor.kit.Visor
import com.macedonga.visor.kit.protocol.GlassesStatus
import com.macedonga.visor.kit.protocol.Scope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Long-lived phone service. Holds one Visor connection and:
 * - syncs glasses status, assistant turns and paired glasses to the watch,
 * - captures a last-seen GPS fix the moment the glasses disconnect and fires debounced
 *   left-behind alerts on phone + watch,
 * - runs session commands from the watch (Live AI, wrist questions, viewfinder, pair switching).
 *
 * Uses the `connectedDevice` foreground-service type (plus `location` when allowed): `dataSync`
 * is capped at 6 h/day on Android 15+, which would silently end all-day monitoring.
 */
class VisorMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    private var debounceJob: Job? = null
    private var viewfinderJob: Job? = null
    private var lightJob: Job? = null
    private var liveAi: LiveAiSession? = null

    @Volatile private var visor: Visor? = null
    @Volatile private var scopes: Set<Scope> = emptySet()
    @Volatile private var wasConnected = false
    @Volatile private var lastPosture = "unknown"
    @Volatile private var lastGlassesName = "Visor Glasses"
    @Volatile private var lastBattery: Int? = null
    @Volatile private var lastStatus: GlassesStatus? = null
    @Volatile private var lastPublishedKey: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            LeftBehindPrefs.setMonitorEnabled(this, false)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val fromBackground = intent?.getBooleanExtra(EXTRA_FROM_BACKGROUND, false) ?: true
        startForeground(
            PhoneNotifications.MONITOR_NOTIF_ID,
            PhoneNotifications.buildMonitorNotification(this, "Connecting to Visor..."),
            foregroundTypes(fromBackground),
        )
        _running.value = true
        if (monitorJob?.isActive != true) {
            monitorJob = serviceScope.launch { runMonitorLoop() }
        }

        if (intent?.action == ACTION_COMMAND) {
            val path = intent.getStringExtra(EXTRA_PATH).orEmpty()
            val payload = intent.getByteArrayExtra(EXTRA_PAYLOAD) ?: ByteArray(0)
            serviceScope.launch { handleSessionCommand(path, payload) }
        }
        return START_STICKY
    }

    /** `location` can only be claimed while location is granted and the start came from the foreground. */
    @Volatile private var hasLocationType = false

    private fun foregroundTypes(fromBackground: Boolean): Int {
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        val hasLocation = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        // Location from the background needs "Allow all the time". Once the service holds the location type,
        // keep it: a later start from a watch command used to drop it, leaving the alarm without a fix.
        val background = checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasLocation && (!fromBackground || background || hasLocationType)) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        hasLocationType = types and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION != 0
        return types
    }

    // region Visor connection loop

    private suspend fun runMonitorLoop() {
        while (serviceScope.isActive) {
            if (!Visor.isInstalled(this)) {
                PhoneNotifications.updateMonitor(this, "Visor app not installed")
                delay(15_000L)
                continue
            }

            var conn: Visor? = null
            try {
                conn = withTimeout(15_000L) { Visor.connect(this@VisorMonitorService) }
                val held = conn.scopes()
                scopes = held
                visor = conn
                if (Scope.STATE !in held) {
                    PhoneNotifications.updateMonitor(this, "Grant State scope in Visor Wear")
                    delay(10_000L)
                    continue
                }
                val granted = Scope.CAMERA in held

                coroutineScope {
                    launch {
                        conn.glasses.status.collect { handleStatusUpdate(it, granted) }
                    }
                    if (Scope.CONVERSATIONS in held) {
                        launch {
                            runCatching {
                                conn.assistant.turns.collect { turn ->
                                    if (turn.answer.isNotBlank()) recordTurn(turn.question, turn.answer, "Assistant updated")
                                }
                            }
                        }
                    }
                    if (Scope.PAIRS in held) {
                        launch {
                            runCatching {
                                conn.glasses.pairs.collect { list ->
                                    val next = list.map {
                                        PairInfo(
                                            serial = it.serial,
                                            name = it.name,
                                            active = it.active,
                                            battery = it.battery,
                                            caseBattery = it.caseBattery,
                                            lastSeenMs = it.lastSeen,
                                        )
                                    }
                                    // Visor re-sends the list on every reconnect try; only tell the watch about real changes.
                                    val changed = next.map { it.copy(lastSeenMs = null) } !=
                                        PhoneRuntimeState.pairs.value.map { it.copy(lastSeenMs = null) }
                                    PhoneRuntimeState.pairs.value = next
                                    if (changed) publish("Pairs updated")
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException && !serviceScope.isActive) throw e
                PhoneNotifications.updateMonitor(this, "Reconnecting to Visor...")
            } finally {
                visor = null
                stopLiveAi(announce = false)
                runCatching { conn?.close() }
            }
            delay(5_000L)
        }
    }

    private suspend fun publish(message: String) {
        EventLog.add(this, message)
        runCatching {
            VisorStatePublisher.publish(
                this,
                VisorStatePublisher.toSnapshot(
                    context = this,
                    installed = true,
                    scopesGranted = Scope.STATE in scopes && Scope.CAMERA in scopes,
                    status = lastStatus,
                    message = message,
                ),
            )
        }
        PhoneRuntimeState.lastEvent.value = message
    }

    private suspend fun recordTurn(question: String, answer: String, message: String) {
        LeftBehindPrefs.saveLastAssistantTurn(this, question, answer)
        publish(message)
    }

    // endregion

    // region Left-behind detection

    private suspend fun handleStatusUpdate(status: GlassesStatus, scopesGranted: Boolean) {
        lastStatus = status
        status.name?.takeIf { it.isNotBlank() }?.let { lastGlassesName = it }
        status.battery?.let { lastBattery = it }

        if (status.link.id == "connected") {
            lastPosture = derivePosture(status)
            wasConnected = true
            debounceJob?.cancel()
            debounceJob = null
            PhoneNotifications.cancelLeftBehind(this)
            walkAwayJob?.cancel()
            walkAwayJob = null
            LeftBehindAlarm.silence(this, tellWatch = true, why = "glasses reconnected")
        } else if (status.link.id == "disconnected" && wasConnected) {
            wasConnected = false
            // Grab the fix now, while the phone is still where the glasses were last in range.
            val fix = serviceScope.async { readLocationNow() }
            scheduleLeftBehindCheck(scopesGranted, fix)
        }

        // Folded or in the case, Visor retries every ~13 s (connecting → disconnected → …). Treat a
        // "connecting" that never reaches "connected" as still disconnected, and only wake the watch
        // when something it shows has changed.
        val steadyLink = if (status.link.id == "connecting" && !wasConnected) "disconnected" else status.link.id
        val key = listOf(
            steadyLink, status.battery, status.caseBattery, status.charging, status.worn,
            status.folded, status.recording, status.throttling, status.name,
        ).joinToString("|")
        if (key == lastPublishedKey) return
        lastPublishedKey = key
        val batteryLabel = status.battery?.let { "$it%" } ?: "--"
        PhoneNotifications.updateMonitor(this, "$lastGlassesName • $steadyLink • $batteryLabel")
        publish("Synced ($steadyLink)")
    }

    private fun scheduleLeftBehindCheck(scopesGranted: Boolean, fix: Deferred<Location?>) {
        debounceJob?.cancel()
        val capturedName = lastGlassesName
        val capturedPosture = lastPosture
        val capturedBattery = lastBattery

        debounceJob = serviceScope.launch {
            // No waiting: the fix taken at the disconnect is the reference, and walking away is what alarms.
            val loc = fix.await()
            if (lastStatus?.link?.id == "connected") return@launch
            val now = System.currentTimeMillis()
            LeftBehindPrefs.saveLastSeen(this@VisorMonitorService, loc?.latitude, loc?.longitude, now, capturedPosture)
            publish("Disconnected ($capturedPosture)")

            val alert = LeftBehindAlert(
                glassesName = capturedName,
                posture = capturedPosture,
                disconnectedAtMs = now,
                lat = loc?.latitude,
                lon = loc?.longitude,
                battery = capturedBattery,
            )
            if (!LeftBehindPrefs.isAlertsEnabled(this@VisorMonitorService)) return@launch
            if (loc != null) {
                // Alarm only when you actually walk away: no false alarms while they sit on your desk.
                EventLog.add(this@VisorMonitorService, "Watching for walk-away (±${loc.accuracy.toInt()} m)")
                watchWalkAway(loc, alert)
            } else {
                // No location means we can't tell home from away, so never ring: a quiet note only.
                EventLog.add(this@VisorMonitorService, "No location fix — can't watch for walk-away")
                PhoneNotifications.showLeftBehind(this@VisorMonitorService, alert, quiet = true)
            }
        }
    }

    /**
     * The glasses have no flashlight and no LED command: their white LED lights only while the camera
     * captures. So the light is a short video; it stops on the next tap or after [GLASSES_LIGHT_MS].
     */
    private suspend fun toggleGlassesLight(v: Visor, held: Set<Scope>) {
        if (lightJob?.isActive == true) {
            lightJob?.cancel()
            lightJob = null
            val stopped = stopRecording(v)
            PhoneRuntimeState.glassesLightOn.value = false
            publish(if (stopped) "Glasses light off" else "Glasses light: couldn't stop — tap Stop")
            return
        }
        when {
            lastStatus?.link?.id != "connected" -> publish("Glasses are closed or asleep — open them for the light")
            Scope.CAMERA !in held -> publish("Glasses light needs Camera access — tap Set up on the phone")
            lastStatus?.recording == true -> publish("Already recording — the light is on")
            else -> runCatching { withTimeout(15_000L) { v.camera.startVideo() } }
                .onSuccess {
                    PhoneRuntimeState.glassesLightOn.value = true
                    publish("Glasses light on (30 s)")
                    lightJob = serviceScope.launch {
                        delay(GLASSES_LIGHT_MS)
                        stopRecording(v)
                        PhoneRuntimeState.glassesLightOn.value = false
                        publish("Glasses light off")
                    }
                }
                .onFailure { publish("Glasses light failed: ${it.message ?: "glasses busy"}") }
        }
    }

    /** Stops a recording and checks the glasses really stopped; retries, since one stop can be missed. */
    private suspend fun stopRecording(v: Visor): Boolean {
        repeat(3) { attempt ->
            runCatching { withTimeout(10_000L) { v.camera.stopVideo() } }
                .onFailure { EventLog.add(this, "Stop video attempt ${attempt + 1}: ${it.message}") }
            val t0 = System.currentTimeMillis()
            while (System.currentTimeMillis() - t0 < 3_000L) {
                delay(250)
                val st = lastStatus
                if (st?.recording != true) return true
            }
        }
        return false
    }

    private var walkAwayJob: Job? = null

    private fun watchWalkAway(origin: Location, alert: LeftBehindAlert) {
        walkAwayJob?.cancel()
        walkAwayJob = serviceScope.launch {
            val started = System.currentTimeMillis()
            var strikes = 0
            while (isActive && System.currentTimeMillis() - started < WALK_AWAY_WATCH_MS) {
                // Every 10 s for 10 min (you notice within a few steps), then every 30 s, then every 2 min.
                val elapsed = System.currentTimeMillis() - started
                delay(if (elapsed < 10 * 60_000L) 10_000L else if (elapsed < 30 * 60_000L) 30_000L else 120_000L)
                if (lastStatus?.link?.id == "connected") return@launch
                val here = readLocationNow() ?: continue
                val distance = origin.distanceTo(here)
                // Indoor GPS wanders, so the bar rises with the reported accuracy of both fixes.
                val needed = (origin.accuracy + here.accuracy + 20f).coerceIn(WALK_AWAY_METERS, 200f)
                strikes = if (distance > needed) strikes + 1 else 0
                if (strikes >= 2) {
                    EventLog.add(this@VisorMonitorService, "Walked ${distance.toInt()} m away — alarm")
                    LeftBehindAlarm.start(this@VisorMonitorService, alert)
                    runCatching { VisorStatePublisher.sendLeftBehindAlert(this@VisorMonitorService, alert) }
                    return@launch
                }
            }
        }
    }

    private fun derivePosture(s: GlassesStatus): String = when {
        s.charging == true -> "in case"
        s.folded == true -> "folded"
        s.worn == true -> "worn"
        else -> "unfolded"
    }

    @SuppressLint("MissingPermission")
    private suspend fun readLocationNow(): Location? {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        val client = LocationServices.getFusedLocationProviderClient(this)
        val cts = CancellationTokenSource()
        val current = withTimeoutOrNull(12_000L) {
            runCatching {
                client.getCurrentLocation(
                    if (fine) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                    cts.token,
                ).await()
            }.getOrNull()
        }
        if (current == null) cts.cancel()
        return current ?: runCatching { client.lastLocation.await() }.getOrNull()
    }

    // endregion

    // region Session commands from the watch / phone UI

    private suspend fun handleSessionCommand(path: String, payload: ByteArray) {
        EventLog.add(this, "Command ${path.substringAfterLast('/')}")
        val v = visor ?: withTimeoutOrNull(15_000L) {
            while (visor == null) delay(250)
            visor
        }
        if (v == null) {
            publish("Visor not connected")
            return
        }
        val held = scopes
        when (path) {
            WearPaths.CMD_LIVE_AI_TOGGLE ->
                if (PhoneRuntimeState.liveAiActive.value) stopLiveAi(announce = true) else startLiveAi(v, held)
            WearPaths.CMD_LIVE_AI_START -> if (!PhoneRuntimeState.liveAiActive.value) startLiveAi(v, held)
            WearPaths.CMD_LIVE_AI_STOP -> stopLiveAi(announce = true)
            WearPaths.CMD_ASK, WearPaths.CMD_ASK_VISION -> ask(v, held, String(payload, Charsets.UTF_8).take(AiClient.MAX_QUESTION_CHARS), path == WearPaths.CMD_ASK_VISION)
            WearPaths.CMD_SYNC -> publish(if (lastStatus != null) "Synced" else "Glasses not connected")
            WearPaths.CMD_PHOTO ->
                if (Scope.CAMERA !in held) publish("Photo needs Camera access — tap Set up on the phone")
                else runCatching {
                    // Photo just takes a photo: end the light (or a forgotten recording) first.
                    if (lightJob?.isActive == true || lastStatus?.recording == true) {
                        lightJob?.cancel()
                        lightJob = null
                        stopRecording(v)
                        PhoneRuntimeState.glassesLightOn.value = false
                    }
                    withTimeout(15_000L) { v.camera.takePhoto() }
                }
                    .onSuccess { publish("Photo captured") }
                    .onFailure { publish("Photo failed: ${it.message ?: "glasses busy"}") }
            WearPaths.CMD_GLASSES_LIGHT -> toggleGlassesLight(v, held)
            WearPaths.CMD_VIDEO_START, WearPaths.CMD_VIDEO_STOP, WearPaths.CMD_VIDEO_TOGGLE -> {
                val start = when (path) {
                    WearPaths.CMD_VIDEO_START -> true
                    WearPaths.CMD_VIDEO_STOP -> false
                    else -> lastStatus?.recording != true
                }
                if (Scope.CAMERA !in held) publish("Video needs Camera access — tap Set up on the phone")
                else runCatching { withTimeout(15_000L) { if (start) v.camera.startVideo() else v.camera.stopVideo() } }
                    .onSuccess { publish(if (start) "Recording started" else "Recording stopped") }
                    .onFailure { publish("Video failed: ${it.message ?: "glasses busy"}") }
            }
            WearPaths.CMD_RING_GLASSES ->
                if (lastStatus?.link?.id != "connected") {
                    publish("Glasses are closed or asleep — can't ring. Check Where I left them.")
                } else if (Scope.VOICE !in held) {
                    publish("Ring needs Voice access — tap Set up on the phone")
                } else {
                    publish("Ringing glasses…")
                    runCatching { LoudRing.ring(this, v, held) }
                        .onSuccess { if (!it) publish("Already ringing") }
                        .onFailure { publish("Couldn't ring: glasses asleep or not connected — try Radar") }
                }
            WearPaths.CMD_VIEWFINDER_START -> startViewfinder(v, held)
            WearPaths.CMD_VIEWFINDER_STOP -> stopViewfinder("Viewfinder stopped")
            WearPaths.CMD_SELECT_PAIR -> {
                if (Scope.PAIRS !in held) {
                    publish("Grant Pairs scope in phone app")
                } else {
                    val serial = String(payload, Charsets.UTF_8).take(64)
                    runCatching { v.glasses.select(serial) }
                        .onSuccess { publish("Switched to ${it.name ?: serial}") }
                        .onFailure { publish("Switch failed: ${it.message}") }
                }
            }
        }
    }

    private suspend fun startLiveAi(v: Visor, held: Set<Scope>) {
        val missing = listOf(Scope.MICROPHONE, Scope.VOICE).filter { it !in held }
        if (missing.isNotEmpty()) {
            publish("Live AI needs ${missing.joinToString { it.id }} scope")
            return
        }
        val config = AssistantPrefs.load(this)
        if (!config.isUsable) {
            publish("Set an AI key in the phone app first")
            return
        }
        val session = LiveAiSession(
            context = this,
            visor = v,
            config = config,
            useCamera = Scope.CAMERA in held,
            scope = serviceScope,
            onTurn = { q, a -> recordTurn(q, a, "Live AI answered") },
            onEnded = { reason ->
                liveAi = null
                PhoneRuntimeState.liveAiActive.value = false
                publish(reason)
            },
        )
        liveAi = session
        PhoneRuntimeState.liveAiActive.value = true
        session.start()
        publish("Live AI on — just talk")
    }

    private suspend fun stopLiveAi(announce: Boolean) {
        val session = liveAi ?: return
        liveAi = null
        session.stop(announce)
        PhoneRuntimeState.liveAiActive.value = false
        publish("Live AI off")
    }

    /** Ask with no text: listen for one question on the glasses' own mic, then answer on the glasses. */
    private suspend fun ask(v: Visor, held: Set<Scope>, question: String, withVision: Boolean) {
        if (question.isBlank()) {
            if (PhoneRuntimeState.liveAiActive.value) {
                publish("Live AI is on — just talk")
                return
            }
            if (Scope.MICROPHONE !in held) {
                publish("Ask needs Microphone access — tap Set up on the phone")
                return
            }
            if (lastStatus?.link?.id != "connected") {
                publish("Glasses are closed or asleep — open them to ask")
                return
            }
            publish("Listening on your glasses…")
            val heard = withTimeoutOrNull(15_000L) {
                v.voice.transcripts()
                    .filter { !it.partial && it.text.isNotBlank() }
                    .first().text.trim()
            }
            if (heard == null) {
                publish("Didn't hear a question — tap Ask and speak")
                return
            }
            ask(v, held, heard.take(AiClient.MAX_QUESTION_CHARS), withVision)
            return
        }
        val config = AssistantPrefs.load(this)
        if (!config.isUsable) {
            publish("Set an AI key in the phone app first")
            return
        }
        publish("Thinking…")
        val jpeg = if (withVision && Scope.CAMERA in held) FrameGrabber.grab(this, v, maxSide = 768) else null
        if (withVision && jpeg == null) EventLog.add(this, "Ask about view: no camera frame (Visor Live not running), asking without it")
        val answer = runCatching {
            withContext(Dispatchers.IO) { AiClient(config).ask(question, jpeg) }
        }.getOrElse {
            val why = AiErrors.describe(it)
            publish("AI error: $why")
            if (Scope.VOICE in held) runCatching { v.voice.speak("Sorry, the AI isn't working. $why") }
            return
        }
        if (Scope.VOICE in held && lastStatus?.link?.id == "connected") {
            runCatching { v.voice.speak(answer) }
        }
        recordTurn(question, answer, "Answered")
    }

    private suspend fun startViewfinder(v: Visor, held: Set<Scope>) {
        if (Scope.CAMERA !in held) {
            publish("Grant Camera scope in phone app")
            return
        }
        viewfinderJob?.cancel()
        PhoneRuntimeState.viewfinderActive.value = true
        publish("Viewfinder on")
        viewfinderJob = serviceScope.launch {
            var sentAny = false
            var reason = "Viewfinder ended"
            val result = withTimeoutOrNull(VIEWFINDER_MAX_MS) {
                runCatching {
                    LiveFrames.jpegs(v, maxSide = 320, quality = 55, intervalMs = VIEWFINDER_INTERVAL_MS).collect { frame ->
                        val sent = VisorStatePublisher.sendToWatches(this@VisorMonitorService, WearPaths.VIEWFINDER_FRAME, frame)
                        if (sent == 0) throw kotlinx.coroutines.CancellationException("watch gone")
                        if (!sentAny) {
                            sentAny = true
                            EventLog.add(this@VisorMonitorService, "Viewfinder streaming")
                        }
                    }
                }.onFailure { e ->
                    if (e !is kotlinx.coroutines.CancellationException) {
                        reason = "Viewfinder: ${e.message ?: "camera unavailable"}"
                        EventLog.add(this@VisorMonitorService, reason)
                    }
                }
            }
            if (result == null) reason = "Viewfinder timed out (90 s limit)"
            // Live video needs Wi-Fi Direct between phone and glasses. If that failed, fall back to
            // still snapshots over Bluetooth: slower (a frame every few seconds) but it works anywhere.
            if (!sentAny && result != null) {
                EventLog.add(this@VisorMonitorService, "Live video failed — trying snapshots")
                publish("Live video unavailable (phone Wi-Fi?) — using snapshots")
                val deadline = System.currentTimeMillis() + VIEWFINDER_MAX_MS
                var failures = 0
                var frames = 0
                while (isActive && System.currentTimeMillis() < deadline && failures < 3) {
                    val frame = FrameGrabber.grab(this@VisorMonitorService, v, maxSide = 320, quality = 55)
                    if (frame == null) {
                        failures++
                        EventLog.add(this@VisorMonitorService, "Snapshot failed ($failures)")
                    } else {
                        failures = 0
                        if (frames++ == 0) EventLog.add(this@VisorMonitorService, "Snapshot viewfinder streaming")
                        if (VisorStatePublisher.sendToWatches(this@VisorMonitorService, WearPaths.VIEWFINDER_FRAME, frame) == 0) break
                    }
                }
                reason = if (frames == 0) "Viewfinder: glasses camera didn't respond" else "Viewfinder ended"
            }
            stopViewfinder(reason)
        }
    }

    private suspend fun stopViewfinder(message: String) {
        val job = viewfinderJob
        viewfinderJob = null
        if (job != null && job != kotlin.coroutines.coroutineContext[Job]) job.cancel()
        if (PhoneRuntimeState.viewfinderActive.value) {
            PhoneRuntimeState.viewfinderActive.value = false
            runCatching { VisorStatePublisher.sendToWatches(this, WearPaths.VIEWFINDER_ENDED, ByteArray(0)) }
            publish(message)
        }
    }

    // endregion

    override fun onDestroy() {
        _running.value = false
        PhoneRuntimeState.liveAiActive.value = false
        PhoneRuntimeState.viewfinderActive.value = false
        liveAi?.stopNow()
        debounceJob?.cancel()
        viewfinderJob?.cancel()
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Should not happen for connectedDevice, but never let the system ANR us.
        stopSelf()
    }

    companion object {
        private const val ACTION_STOP = "com.logix727.visorwear.phone.STOP_MONITOR"
        private const val ACTION_COMMAND = "com.logix727.visorwear.phone.COMMAND"
        private const val EXTRA_PATH = "path"
        private const val EXTRA_PAYLOAD = "payload"
        private const val EXTRA_FROM_BACKGROUND = "from_background"
        private const val VIEWFINDER_MAX_MS = 90_000L
        private const val WALK_AWAY_METERS = 50f
        private const val GLASSES_LIGHT_MS = 30_000L
        private const val WALK_AWAY_WATCH_MS = 3 * 60 * 60_000L
        private const val VIEWFINDER_INTERVAL_MS = 400L

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        fun start(context: Context, fromBackground: Boolean = false) {
            LeftBehindPrefs.setMonitorEnabled(context, true)
            if (!fromBackground) LeftBehindPrefs.setMonitorPaused(context, false)
            val intent = Intent(context, VisorMonitorService::class.java)
                .putExtra(EXTRA_FROM_BACKGROUND, fromBackground)
            context.startForegroundService(intent)
        }

        /** Hands a long-running watch command to the service, starting it if needed. */
        fun command(context: Context, path: String, payload: ByteArray, fromBackground: Boolean) {
            val intent = Intent(context, VisorMonitorService::class.java)
                .setAction(ACTION_COMMAND)
                .putExtra(EXTRA_PATH, path)
                .putExtra(EXTRA_PAYLOAD, payload)
                .putExtra(EXTRA_FROM_BACKGROUND, fromBackground)
            if (_running.value) context.startService(intent) else context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            LeftBehindPrefs.setMonitorPaused(context, true)
            context.startService(Intent(context, VisorMonitorService::class.java).setAction(ACTION_STOP))
        }
    }
}
