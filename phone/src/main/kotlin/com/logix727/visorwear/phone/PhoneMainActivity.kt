@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.logix727.visorwear.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.android.gms.location.LocationServices
import com.google.android.gms.wearable.Wearable
import com.logix727.visorwear.shared.AiConfig
import com.logix727.visorwear.shared.AiPresets
import com.logix727.visorwear.shared.InvalidBackupException
import com.logix727.visorwear.shared.StandaloneProfile
import com.logix727.visorwear.shared.IdentityTransfer
import com.logix727.visorwear.shared.VisorBackup
import com.logix727.visorwear.shared.WearPaths
import com.logix727.visorwear.shared.WrongPassphraseException
import com.macedonga.visor.kit.RequestScopes
import com.macedonga.visor.kit.Visor
import com.macedonga.visor.kit.protocol.GlassesStatus
import com.macedonga.visor.kit.protocol.Scope
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class PhoneMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            VisorWearTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    PhoneScreen(this)
                }
            }
        }
    }
}

private val REQUIRED_SCOPES = setOf(Scope.STATE, Scope.CAMERA)
private val REQUESTED_SCOPES = setOf(
    Scope.STATE, Scope.CAMERA, Scope.VOICE, Scope.CONVERSATIONS, Scope.MICROPHONE, Scope.PAIRS, Scope.SETTINGS, Scope.NOTIFY,
)
private const val VISOR_RELEASES = "https://github.com/macedonga/visor/releases/latest"

private fun Context.granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

/** Runtime permissions the monitor needs; requested together in one go. */
private fun monitorPermissions(): Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
}.toTypedArray()

/**
 * Sends the AI settings to the watch so standalone (LTE) mode works without any extra step.
 * Glasses owner keys are deliberately NOT sent until the direct BLE link (v0.6) needs them.
 */
private suspend fun pushProfileToWatch(context: Context, ai: AiConfig): Boolean {
    if (!ai.isUsable) return false
    val base = AssistantPrefs.loadProfile(context) ?: StandaloneProfile()
    val profile = base.copy(
        ai = ai,
        identities = base.identities.map { it.copy(privateKeyPemB64 = "", devicePublicKeyB64 = null) }, // never sent
        importedAtMs = System.currentTimeMillis(),
    )
    return runCatching {
        VisorStatePublisher.sendToWatches(context, WearPaths.STANDALONE_PROFILE, profile.toJson().toByteArray())
    }.getOrDefault(0) > 0
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun CheckRow(done: Boolean, label: String, hint: String?) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            if (done) "✓" else "○",
            color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Bold,
        )
        Column {
            Text(label, fontWeight = if (done) FontWeight.Normal else FontWeight.SemiBold)
            if (!done && hint != null) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PhoneScreen(activity: ComponentActivity) {
    val scope = rememberCoroutineScope()
    val installed = remember { Visor.isInstalled(activity) }
    val monitorRunning by VisorMonitorService.running.collectAsState()
    val liveAiActive by PhoneRuntimeState.liveAiActive.collectAsState()
    val lastEvent by PhoneRuntimeState.lastEvent.collectAsState()

    var visor by remember { mutableStateOf<Visor?>(null) }
    var heldScopes by remember { mutableStateOf<Set<Scope>>(emptySet()) }
    var status by remember { mutableStateOf<GlassesStatus?>(null) }
    var watchNodes by remember { mutableStateOf<List<String>>(emptyList()) }
    var watchSeen by remember { mutableStateOf(LeftBehindPrefs.watchSeenAtMs(activity) != null) }
    var message by remember { mutableStateOf<String?>(null) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var settingUp by remember { mutableStateOf(false) }

    var alertsEnabled by remember { mutableStateOf(LeftBehindPrefs.isAlertsEnabled(activity)) }
    var safeZone by remember { mutableStateOf(LeftBehindPrefs.getSafeZone(activity)) }
    var extras by remember { mutableStateOf(LeftBehindPrefs.loadExtras(activity)) }

    var ai by remember { mutableStateOf(AssistantPrefs.load(activity)) }
    var aiSaved by remember { mutableStateOf(ai.isUsable) }
    var showAiEditor by remember { mutableStateOf(!ai.isUsable) }
    var showBackupImport by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    // True while the backup picker is open to hand the owner key to the watch (not for AI import).
    var backupForWatch by remember { mutableStateOf(false) }
    var watchPassphrase by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }

    var radarJob by remember { mutableStateOf<Job?>(null) }
    var radarText by remember { mutableStateOf<String?>(null) }

    val scopesOk = REQUESTED_SCOPES.all { it in heldScopes }
    val minimumOk = REQUIRED_SCOPES.all { it in heldScopes }
    val watchOk = watchNodes.isNotEmpty() && watchSeen
    val allDone = installed && scopesOk && monitorRunning && aiSaved && watchOk

    fun openUrl(url: String) = runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    // Step 3 of setup: start the always-on monitor (permissions are optional — it runs without them).
    val askMonitorPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        VisorMonitorService.start(activity)
        settingUp = false
        refreshTrigger++
    }

    fun startMonitorWithPermissions() {
        val missing = monitorPermissions().filterNot { activity.granted(it) }
        if (missing.isEmpty()) {
            VisorMonitorService.start(activity)
            settingUp = false
        } else {
            askMonitorPermissions.launch(missing.toTypedArray())
        }
    }

    // Step 2 of setup: Visor scopes, then continue straight into the monitor step.
    val askScopes = rememberLauncherForActivityResult(RequestScopes()) { granted ->
        heldScopes = granted
        refreshTrigger++
        if (settingUp && REQUIRED_SCOPES.all { it in granted }) startMonitorWithPermissions() else settingUp = false
    }

    /** The single "Set up" button: does whatever is still missing, in order. */
    fun runSetup() {
        when {
            !installed -> openUrl(VISOR_RELEASES)
            !scopesOk -> {
                settingUp = true
                askScopes.launch(REQUESTED_SCOPES)
            }
            !monitorRunning -> {
                settingUp = true
                startMonitorWithPermissions()
            }
            !aiSaved -> showAiEditor = true
            else -> message = "Open Visor on the watch once (Play Store → \"Apps on your phone\" or adb)"
        }
    }

    fun saveAi(config: AiConfig) {
        ai = config
        AssistantPrefs.save(activity, config)
        aiSaved = config.isUsable
        if (config.isUsable) {
            showAiEditor = false
            scope.launch {
                val sent = pushProfileToWatch(activity, config)
                message = if (sent) "AI ready — also copied to the watch" else "AI ready"
                VisorStatePublisher.publish(
                    activity,
                    VisorStatePublisher.toSnapshot(activity, installed, minimumOk, status, "AI ready"),
                )
            }
        } else {
            message = "Paste an API key first"
        }
    }

    fun saveSafeZoneHere() {
        scope.launch {
            @SuppressLint("MissingPermission")
            val loc = runCatching {
                LocationServices.getFusedLocationProviderClient(activity).lastLocation.await()
            }.getOrNull()
            if (loc != null) {
                LeftBehindPrefs.setSafeZone(activity, loc.latitude, loc.longitude)
                safeZone = loc.latitude to loc.longitude
                message = "Home saved — no alerts here"
            } else {
                message = "Location not ready yet — open Maps once and try again"
            }
        }
    }

    val askBackgroundLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        message = if (ok) "Alarm can use location" else "Pick \"Allow all the time\" in Location so the alarm works"
        if (ok) VisorMonitorService.start(activity)
    }
    val askLocationForAlarm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        message = if (r.values.any { it }) "Now tap the button again for \"all the time\"" else "Location permission denied"
    }
    val askLocationForSafeZone = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result -> if (result.values.any { it }) saveSafeZoneHere() else message = "Location permission denied" }

    fun startRadar() {
        radarJob?.cancel()
        radarText = "Scanning… walk around slowly"
        radarJob = scope.launch {
            var best: RadarHit? = null
            runCatching {
                BleRadar.scan(activity, status?.name).collect { hit ->
                    val prev = best
                    best = if (prev == null || hit.address == prev.address || hit.rssi > prev.rssi ||
                        System.currentTimeMillis() - prev.atMs > 4_000
                    ) hit else prev
                    best?.let { radarText = "${it.heat}\n${it.name} • ${it.rssi} dBm" }
                }
            }.onFailure { radarText = "Radar: ${it.message}" }
        }
    }

    val askBluetooth = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result -> if (result.values.all { it }) startRadar() else radarText = "Bluetooth permission denied" }

    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = "Opening backup…"
            val forWatch = backupForWatch
            backupForWatch = false
            val pass = (if (forWatch) watchPassphrase else passphrase).toCharArray()
            runCatching {
                withContext(Dispatchers.Default) {
                    val raw = activity.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            require(out.size() <= MAX_BACKUP_BYTES) { "File too large to be a Visor backup" }
                        }
                        out.toString(Charsets.UTF_8.name())
                    } ?: error("Could not read file")
                    VisorBackup.toProfile(VisorBackup.open(raw, pass))
                }
            }.onSuccess { imported ->
                if (forWatch) {
                    // Direct link opt-in: send the one owner identity straight to the watch.
                    // It is never stored on the phone, and the watch seals it in its Keystore.
                    val id = imported.currentIdentity
                    watchPassphrase = ""
                    message = when {
                        id == null || id.privateKeyPemB64.isBlank() || id.glassesAddress.isBlank() ->
                            "That backup has no glasses key — in Visor, export with keys included"
                        VisorStatePublisher.sendToWatches(activity, WearPaths.WATCH_IDENTITY, IdentityTransfer.encode(id)) > 0 ->
                            "Watch can now reach your glasses directly when your phone is away"
                        else -> "Watch not reachable — open Visor Wear on the watch and try again"
                    }
                    EventLog.add(activity, "Direct link key sent to watch: ${id != null}")
                    return@onSuccess
                }
                // Keep only what we use: Visor already holds the glasses owner keys, so don't copy them.
                val profile = imported.copy(
                    identities = imported.identities.map { it.copy(privateKeyPemB64 = "", devicePublicKeyB64 = null) },
                )
                AssistantPrefs.saveProfile(activity, profile)
                passphrase = ""
                showBackupImport = false
                if (profile.ai.isUsable) {
                    saveAi(profile.ai)
                } else {
                    message = "Backup had no AI key — in Visor, export the backup with keys included"
                }
            }.onFailure {
                message = when (it) {
                    is WrongPassphraseException -> "Wrong passphrase"
                    is InvalidBackupException -> "That isn't a Visor backup (${it.message})"
                    else -> "Couldn't import: ${it.message}"
                }
            }
            pass.fill(' ')
        }
    }

    // Auto-start the monitor whenever Visor access is already granted (no button to remember).
    LaunchedEffect(minimumOk, monitorRunning) {
        if (minimumOk && !monitorRunning && !LeftBehindPrefs.isMonitorPaused(activity)) {
            runCatching { VisorMonitorService.start(activity) }
        }
    }

    LaunchedEffect(installed, refreshTrigger, monitorRunning) {
        extras = LeftBehindPrefs.loadExtras(activity)
        watchSeen = LeftBehindPrefs.watchSeenAtMs(activity) != null
        watchNodes = runCatching {
            Wearable.getNodeClient(activity).connectedNodes.await().map { it.displayName }
        }.getOrDefault(emptyList())
        if (!installed) return@LaunchedEffect
        try {
            val conn = visor ?: withTimeout(10_000L) { Visor.connect(activity) }.also { visor = it }
            heldScopes = conn.scopes()
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            message = "Visor didn't answer — open Visor once, then come back"
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Screen recomposed or closed mid-connect: drop the half-made connection, nothing to show.
            visor = null
            throw e
        } catch (e: Exception) {
            visor = null
            message = "Can't reach Visor: ${e.message}"
        }
    }

    LaunchedEffect(lastEvent) {
        if (lastEvent.isNotBlank()) {
            extras = LeftBehindPrefs.loadExtras(activity)
            watchSeen = LeftBehindPrefs.watchSeenAtMs(activity) != null
        }
    }

    val currentVisor = visor
    LaunchedEffect(currentVisor, heldScopes) {
        if (currentVisor != null && Scope.STATE in heldScopes) {
            runCatching { currentVisor.glasses.status.collect { status = it } }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            radarJob?.cancel()
            runCatching { visor?.close() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Visor Wear", style = MaterialTheme.typography.headlineMedium)
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }

        // ---------- Setup checklist (collapses to one line when everything is done) ----------
        if (!allDone) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Setup", style = MaterialTheme.typography.titleMedium)
                    CheckRow(installed, "Visor app", "Install Visor and pair your glasses first")
                    CheckRow(scopesOk, "Allow Visor Wear in Visor", "One approval screen in Visor")
                    CheckRow(monitorRunning, "Keep connected in background", "Lets the watch work with the phone in your pocket")
                    CheckRow(aiSaved, "AI assistant", "Pick one and paste a key — Gemini is free")
                    CheckRow(watchOk, "Watch app", if (watchNodes.isEmpty()) "Watch not connected to this phone" else "Open Visor on the watch once")
                    Button(onClick = { runSetup() }, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            when {
                                !installed -> "Get Visor"
                                !scopesOk || !monitorRunning -> "Set up"
                                !aiSaved -> "Set up AI"
                                else -> "Almost done"
                            },
                        )
                    }
                }
            }
        }

        // ---------- Glasses at a glance ----------
        SectionCard("Glasses") {
            val s = status
            if (s == null) {
                Text(if (minimumOk) "Waiting for glasses…" else "Finish setup to see your glasses")
            } else {
                Text(
                    "${s.name ?: "Glasses"} • ${s.link.id}" +
                        (if (s.recording == true) " • REC" else "") +
                        (if (s.worn == true) " • worn" else ""),
                    fontWeight = FontWeight.SemiBold,
                )
                Text("Glasses ${s.battery?.let { "$it%" } ?: "--"}   •   Case ${s.caseBattery?.let { "$it%" } ?: "--"}")
                if (s.throttling == true) Text("Glasses are hot — camera features may slow down", color = MaterialTheme.colorScheme.error)
            }
            if (allDone) Text("✓ All set up", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }

        // ---------- Live AI ----------
        if (aiSaved && minimumOk) {
            Button(
                onClick = { VisorMonitorService.command(activity, WearPaths.CMD_LIVE_AI_TOGGLE, ByteArray(0), fromBackground = false) },
                shapes = ButtonDefaults.shapes(),
                colors = if (liveAiActive) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(if (liveAiActive) "Stop Live AI" else "Start Live AI — just talk") }
            Text(
                "While Live AI is on, what the glasses hear and see is sent to your AI provider. " +
                    "It turns itself off after 10 quiet minutes.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // ---------- AI assistant ----------
        SectionCard("AI assistant") {
            if (!showAiEditor && aiSaved) {
                val label = AiPresets.forProvider(ai.provider)?.label ?: ai.provider
                Text("$label • ${ai.model}")
                TextButton(onClick = { showAiEditor = true }) { Text("Change") }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiPresets.all.forEach { p ->
                        FilterChip(
                            selected = ai.provider.equals(p.provider, ignoreCase = true),
                            onClick = { ai = ai.copy(provider = p.provider, model = p.model, baseUrl = "") },
                            label = { Text(p.label) },
                        )
                    }
                }
                val preset = AiPresets.forProvider(ai.provider)
                preset?.let {
                    Text(it.note, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { openUrl(it.keyUrl) }) { Text("Get a ${it.label} key ↗") }
                }
                OutlinedTextField(
                    value = ai.apiKey,
                    onValueChange = { ai = ai.copy(apiKey = it.trim()) },
                    label = { Text("Paste API key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = { saveAi(ai) }, enabled = ai.apiKey.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Text("Save")
                }
                FilledTonalButton(
                    onClick = {
                        message = "Testing AI…"
                        scope.launch { message = AiCheck.run(activity) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Test AI") }
                TextButton(onClick = { showBackupImport = !showBackupImport }) {
                    Text(if (showBackupImport) "Hide backup import" else "Or: use the key from a Visor backup")
                }
                if (showBackupImport) {
                    Text(
                        "In Visor: Settings → Backup → export with keys + a passphrase. Then pick the file here.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text("Backup passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FilledTonalButton(
                        onClick = { pickBackup.launch(arrayOf("application/json", "application/octet-stream", "*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Pick backup file") }
                }
            }
        }

        // ---------- Find my glasses ----------
        SectionCard("Find my glasses") {
            // Expressive connected button group: shapes morph when pressed.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                FilledTonalButton(
                    shapes = ButtonDefaults.shapes(ButtonGroupDefaults.connectedLeadingButtonShape, ButtonGroupDefaults.connectedLeadingButtonPressShape),
                    onClick = {
                        scope.launch {
                            val v = visor ?: return@launch
                            if (status?.link?.id != "connected") {
                                message = "Glasses are closed or asleep — they can't ring until opened. Use Map."
                                return@launch
                            }
                            message = "Ringing glasses…"
                            runCatching { LoudRing.ring(activity, v, heldScopes) }
                                .onSuccess { if (!it) message = "Already ringing" }
                                .onFailure { message = "Glasses not connected — try the map or radar" }
                        }
                    },
                    enabled = currentVisor != null && Scope.VOICE in heldScopes,
                    modifier = Modifier.weight(1f),
                ) { Text("Ring") }
                val lat = extras.lastSeenLat
                val lon = extras.lastSeenLon
                FilledTonalButton(
                    shapes = ButtonDefaults.shapes(RoundedCornerShape(8.dp), ButtonGroupDefaults.connectedMiddleButtonPressShape),
                    onClick = { openUrl("geo:$lat,$lon?q=$lat,$lon(Glasses)") },
                    enabled = lat != null && lon != null,
                    modifier = Modifier.weight(1f),
                ) { Text("Map") }
                FilledTonalButton(
                    shapes = ButtonDefaults.shapes(ButtonGroupDefaults.connectedTrailingButtonShape, ButtonGroupDefaults.connectedTrailingButtonPressShape),
                    onClick = {
                        if (radarJob?.isActive == true) {
                            radarJob?.cancel()
                            radarJob = null
                            radarText = null
                        } else {
                            askBluetooth.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT))
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(if (radarJob?.isActive == true) "Stop" else "Radar") }
            }
            radarText?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
            extras.lastSeenAtMs?.let { at ->
                Text(
                    "Last disconnected ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(at))} (${extras.lastPosture ?: "?"})",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Alert me if I leave them behind")
                Switch(checked = alertsEnabled, onCheckedChange = {
                    alertsEnabled = it
                    LeftBehindPrefs.setAlertsEnabled(activity, it)
                })
            }
            Text(
                "If your glasses disconnect and you then walk about 80 m away, your phone and watch ring a loud " +
                    "alarm (even on silent) until you tap Silence. Leaving them on your desk at home won't set it off.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!activity.granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) {
                FilledTonalButton(
                    onClick = {
                        if (activity.granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
                            askBackgroundLocation.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        } else {
                            askLocationForAlarm.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Allow location \"all the time\" (the alarm needs it)") }
            }
            val nm = activity.getSystemService(android.app.NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 34 && nm?.canUseFullScreenIntent() == false) {
                TextButton(onClick = {
                    runCatching {
                        activity.startActivity(
                            Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${activity.packageName}")),
                        )
                    }
                }) { Text("Allow the alarm to show over the lock screen") }
            }
            FilledTonalButton(
                onClick = {
                    LeftBehindAlarm.start(
                        activity,
                        com.logix727.visorwear.shared.LeftBehindAlert(
                            glassesName = status?.name ?: "Glasses",
                            posture = "test",
                            disconnectedAtMs = System.currentTimeMillis(),
                            lat = extras.lastSeenLat,
                            lon = extras.lastSeenLon,
                            battery = status?.battery,
                        ).also { alert ->
                            scope.launch { runCatching { VisorStatePublisher.sendLeftBehindAlert(activity, alert) } }
                        },
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Test alarm (phone + watch)") }
        }

        // ---------- Everything else ----------
        Text(
            if (showMore) "▴ Less" else "▾ More",
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable { showMore = !showMore }.padding(vertical = 4.dp),
        )
        if (showMore) {
            SectionCard("Details") {
                Text("Watch: ${watchNodes.joinToString().ifEmpty { "not connected" }}")
                Text("Background: ${if (monitorRunning) "on" else "off"}")
                Text("Visor access: ${heldScopes.joinToString { it.id }.ifEmpty { "none" }}", style = MaterialTheme.typography.bodySmall)
                status?.firmware?.let { Text("Glasses firmware $it", style = MaterialTheme.typography.bodySmall) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(
                        onClick = {
                            scope.launch {
                                val v = visor ?: return@launch
                                runCatching { v.camera.takePhoto() }
                                    .onSuccess { message = "Photo taken" }
                                    .onFailure { message = "Photo failed: ${it.message}" }
                            }
                        },
                        enabled = currentVisor != null && Scope.CAMERA in heldScopes,
                        modifier = Modifier.weight(1f),
                    ) { Text("Test photo") }
                    FilledTonalButton(
                        onClick = {
                            scope.launch {
                                val sent = pushProfileToWatch(activity, ai)
                                message = if (sent) "AI copied to watch" else "Watch not reachable"
                            }
                        },
                        enabled = aiSaved,
                        modifier = Modifier.weight(1f),
                    ) { Text("Copy AI to watch") }
                }
                FilledTonalButton(
                    onClick = {
                        if (monitorRunning) VisorMonitorService.stop(activity) else startMonitorWithPermissions()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (monitorRunning) "Pause background connection" else "Resume background connection") }
            }
            SectionCard("Watch without phone") {
                Text(
                    "Let the watch connect to your glasses itself when your phone is away (Photo, Video, battery). " +
                        "This copies your glasses' owner key from a Visor backup to the watch, where it's locked in the " +
                        "watch's secure storage. It's not kept on this phone. Only do this on your own watch.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = watchPassphrase,
                    onValueChange = { watchPassphrase = it },
                    label = { Text("Visor backup passphrase") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                FilledTonalButton(
                    onClick = {
                        backupForWatch = true
                        pickBackup.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
                    },
                    enabled = watchPassphrase.isNotBlank() && watchNodes.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Pick Visor backup → send to watch") }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

private const val MAX_BACKUP_BYTES = 8 * 1024 * 1024
