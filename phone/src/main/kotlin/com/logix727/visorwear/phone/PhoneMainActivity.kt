package com.logix727.visorwear.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.android.gms.location.LocationServices
import com.google.android.gms.wearable.Wearable
import com.logix727.visorwear.shared.InvalidBackupException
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
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    PhoneBridgeScreen(this)
                }
            }
        }
    }
}

private val REQUIRED_SCOPES = setOf(Scope.STATE, Scope.CAMERA)
private val REQUESTED_SCOPES = setOf(
    Scope.STATE, Scope.CAMERA, Scope.VOICE, Scope.CONVERSATIONS, Scope.MICROPHONE, Scope.PAIRS,
)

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
private fun PhoneBridgeScreen(activity: ComponentActivity) {
    val scope = rememberCoroutineScope()
    val installed = remember { Visor.isInstalled(activity) }
    val monitorRunning by VisorMonitorService.running.collectAsState()
    val liveAiActive by PhoneRuntimeState.liveAiActive.collectAsState()
    val lastEvent by PhoneRuntimeState.lastEvent.collectAsState()

    var visor by remember { mutableStateOf<Visor?>(null) }
    var heldScopes by remember { mutableStateOf<Set<Scope>>(emptySet()) }
    var status by remember { mutableStateOf<GlassesStatus?>(null) }
    var watchNodes by remember { mutableStateOf<List<String>>(emptyList()) }
    var message by remember { mutableStateOf(if (installed) "Connecting to Visor..." else "Visor is not installed") }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    var alertsEnabled by remember { mutableStateOf(LeftBehindPrefs.isAlertsEnabled(activity)) }
    var safeZone by remember { mutableStateOf(LeftBehindPrefs.getSafeZone(activity)) }
    var extras by remember { mutableStateOf(LeftBehindPrefs.loadExtras(activity)) }

    var ai by remember { mutableStateOf(AssistantPrefs.load(activity)) }
    var passphrase by remember { mutableStateOf("") }
    var profileSummary by remember {
        mutableStateOf(AssistantPrefs.loadProfile(activity)?.let { "Backup imported: ${it.identities.size} glasses identity(s)" })
    }

    var radarJob by remember { mutableStateOf<Job?>(null) }
    var radarText by remember { mutableStateOf<String?>(null) }

    val askScopes = rememberLauncherForActivityResult(RequestScopes()) { granted ->
        heldScopes = granted
        refreshTrigger++
    }

    val askMonitorPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        VisorMonitorService.start(activity)
        message = "Background monitor started"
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
                message = "Home Safe Zone saved"
            } else {
                message = "Location unavailable yet — open Maps once and retry"
            }
        }
    }

    val askLocationForSafeZone = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.any { it }) saveSafeZoneHere() else message = "Location permission denied"
    }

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
                    best?.let { radarText = "${it.name}: ${it.rssi} dBm\n${it.heat}" }
                }
            }.onFailure { radarText = "Radar: ${it.message}" }
        }
    }

    val askBluetooth = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.all { it }) startRadar() else radarText = "Bluetooth permission denied"
    }

    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = "Opening backup… (takes a few seconds)"
            val pass = passphrase.toCharArray()
            runCatching {
                withContext(Dispatchers.Default) {
                    val raw = activity.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                        ?: error("Could not read file")
                    VisorBackup.toProfile(VisorBackup.open(raw, pass))
                }
            }.onSuccess { profile ->
                AssistantPrefs.saveProfile(activity, profile)
                if (profile.ai.apiKey.isNotBlank()) {
                    ai = profile.ai
                    AssistantPrefs.save(activity, profile.ai)
                }
                passphrase = ""
                profileSummary = "Backup imported: ${profile.identities.size} glasses identity(s), AI ${profile.ai.provider}/${profile.ai.model}" +
                    if (profile.ai.apiKey.isBlank()) " (no API key — export the backup with keys)" else ""
                message = "Visor backup imported"
            }.onFailure {
                message = when (it) {
                    is WrongPassphraseException -> "Wrong passphrase (or the backup is damaged)"
                    is InvalidBackupException -> "Not a usable Visor backup: ${it.message}"
                    else -> "Import failed: ${it.message}"
                }
            }
            pass.fill(' ')
        }
    }

    LaunchedEffect(installed, refreshTrigger, monitorRunning) {
        extras = LeftBehindPrefs.loadExtras(activity)
        watchNodes = runCatching {
            Wearable.getNodeClient(activity).connectedNodes.await().map { it.displayName }
        }.getOrDefault(emptyList())

        if (!installed) return@LaunchedEffect
        runCatching {
            val conn = visor ?: withTimeout(10_000L) { Visor.connect(activity) }.also { visor = it }
            heldScopes = conn.scopes()
            message = if (REQUESTED_SCOPES.all { it in heldScopes }) {
                "Connected to Visor (all scopes granted)"
            } else if (REQUIRED_SCOPES.all { it in heldScopes }) {
                "Connected — grant the remaining scopes for Live AI, Ring, Q&A and pair switching"
            } else {
                "Grant Visor access to sync with watch"
            }
        }.onFailure { err ->
            message = "Visor connection error: ${err.message}"
        }
    }

    LaunchedEffect(lastEvent) {
        if (lastEvent.isNotBlank()) {
            message = lastEvent
            extras = LeftBehindPrefs.loadExtras(activity)
        }
    }

    val currentVisor = visor
    LaunchedEffect(currentVisor, heldScopes) {
        if (currentVisor != null && Scope.STATE in heldScopes) {
            currentVisor.glasses.status.collect { s ->
                status = s
                extras = LeftBehindPrefs.loadExtras(activity)
                if (!monitorRunning) {
                    runCatching {
                        VisorStatePublisher.publish(
                            activity,
                            VisorStatePublisher.toSnapshot(
                                context = activity,
                                installed = true,
                                scopesGranted = REQUIRED_SCOPES.all { it in heldScopes },
                                status = s,
                                message = "Synced from phone",
                            ),
                        )
                    }
                }
            }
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
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Visor Wear Bridge", style = MaterialTheme.typography.headlineMedium)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        if (installed && !REQUESTED_SCOPES.all { it in heldScopes }) {
            Button(onClick = { askScopes.launch(REQUESTED_SCOPES) }, modifier = Modifier.fillMaxWidth()) {
                Text("Grant Visor Access")
            }
        }

        SectionCard("Glasses") {
            val s = status
            Text("Visor installed: ${if (installed) "Yes" else "No"}")
            Text("Scopes: ${heldScopes.joinToString { it.id }.ifEmpty { "None" }}")
            Text("Link: ${s?.link?.id ?: "unknown"} | Name: ${s?.name ?: "-"}")
            Text("Glasses battery: ${s?.battery?.let { "$it%" } ?: "-"} | Case: ${s?.caseBattery?.let { "$it%" } ?: "-"}")
            Text("Recording: ${if (s?.recording == true) "Yes" else "No"} | Worn: ${if (s?.worn == true) "Yes" else "No"}")
            if (s?.firmware != null) Text("Firmware: ${s.firmware}${if (s.throttling == true) " | THERMAL THROTTLING" else ""}")
        }

        SectionCard("Background Monitor") {
            Text(
                if (monitorRunning) "Running — keeps the watch synced, powers Live AI and left-behind alerts."
                else "Off — start it so the watch Tile, Live AI and alerts work with the phone in your pocket.",
            )
            Button(
                onClick = {
                    if (monitorRunning) {
                        VisorMonitorService.stop(activity)
                        message = "Background monitor stopped"
                    } else {
                        val perms = buildList {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
                            add(Manifest.permission.ACCESS_FINE_LOCATION)
                            add(Manifest.permission.ACCESS_COARSE_LOCATION)
                        }.toTypedArray()
                        askMonitorPermissions.launch(perms)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (monitorRunning) "Stop Monitor" else "Start Monitor") }
        }

        SectionCard("Live AI (hands-free)") {
            Text(
                "Talk normally while wearing the glasses: each sentence plus what the camera sees goes to your AI, " +
                    "and the answer plays on the glasses. Say \"stop\" to end. Also on the watch Tile.",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(
                onClick = {
                    VisorMonitorService.command(activity, WearPaths.CMD_LIVE_AI_TOGGLE, ByteArray(0), fromBackground = false)
                },
                enabled = installed && ai.isUsable,
                colors = if (liveAiActive) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (liveAiActive) "Stop Live AI" else "Start Live AI") }
            if (!ai.isUsable) Text("Set up the AI provider below first.", color = MaterialTheme.colorScheme.error)
        }

        SectionCard("AI Provider") {
            OutlinedTextField(
                value = ai.provider,
                onValueChange = { ai = ai.copy(provider = it.uppercase().trim()) },
                label = { Text("Provider (GEMINI, OPENAI, CLAUDE, GROQ, OPENROUTER, GROK, OPENAI_COMPATIBLE)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = ai.model,
                onValueChange = { ai = ai.copy(model = it.trim()) },
                label = { Text("Model") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = ai.apiKey,
                onValueChange = { ai = ai.copy(apiKey = it.trim()) },
                label = { Text("API key (stored encrypted)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = ai.baseUrl,
                onValueChange = { ai = ai.copy(baseUrl = it.trim()) },
                label = { Text("Base URL (optional override)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            FilledTonalButton(
                onClick = {
                    AssistantPrefs.save(activity, ai)
                    message = if (ai.isUsable) "AI settings saved" else "Saved — but provider/key/model incomplete"
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save AI Settings") }
        }

        SectionCard("Visor Backup → Standalone Watch") {
            Text(
                "In Visor: Settings → Backup → export WITH keys and a passphrase. Import it here to reuse your " +
                    "AI key, then send it to the watch for LTE mode (no phone).",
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    onClick = { pickBackup.launch(arrayOf("application/json", "application/octet-stream", "*/*")) },
                    modifier = Modifier.weight(1f),
                ) { Text("Import Backup") }
                FilledTonalButton(
                    onClick = {
                        scope.launch {
                            val profile = AssistantPrefs.loadProfile(activity)
                                ?: com.logix727.visorwear.shared.StandaloneProfile(ai = ai, importedAtMs = System.currentTimeMillis())
                            val toSend = if (profile.ai.apiKey.isBlank()) profile.copy(ai = ai) else profile
                            if (!toSend.ai.isUsable) {
                                message = "Nothing to send — set an AI key first"
                                return@launch
                            }
                            val sent = runCatching {
                                VisorStatePublisher.sendToWatches(activity, WearPaths.STANDALONE_PROFILE, toSend.toJson().toByteArray())
                            }.getOrDefault(0)
                            message = if (sent > 0) "Standalone profile sent to watch" else "Watch not reachable"
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Send to Watch") }
            }
            profileSummary?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }

        SectionCard("Left-Behind Alerts & Find My Glasses") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Alert phone + watch on disconnect")
                Switch(
                    checked = alertsEnabled,
                    onCheckedChange = { enabled ->
                        alertsEnabled = enabled
                        LeftBehindPrefs.setAlertsEnabled(activity, enabled)
                    },
                )
            }

            FilledTonalButton(
                onClick = {
                    if (safeZone != null) {
                        LeftBehindPrefs.clearSafeZone(activity)
                        safeZone = null
                        message = "Home Safe Zone cleared"
                    } else {
                        val fine = activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        val coarse = activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (!fine && !coarse) {
                            askLocationForSafeZone.launch(
                                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                            )
                        } else {
                            saveSafeZoneHere()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (safeZone != null) "Clear Home Safe Zone" else "Set Home Safe Zone Here") }

            val lat = extras.lastSeenLat
            val lon = extras.lastSeenLon
            extras.lastSeenAtMs?.let { at ->
                val timeText = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(at))
                Text("Last disconnected: $timeText (${extras.lastPosture ?: "unknown"})")
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    onClick = {
                        scope.launch {
                            val v = visor ?: return@launch
                            message = "Ringing glasses..."
                            runCatching {
                                v.voice.speak("Here are your glasses! Here are your glasses!")
                                message = "Chime sent to glasses"
                            }.onFailure { message = "Ring failed: ${it.message}" }
                        }
                    },
                    enabled = currentVisor != null && Scope.VOICE in heldScopes,
                    modifier = Modifier.weight(1f),
                ) { Text("Ring Glasses") }

                if (lat != null && lon != null) {
                    FilledTonalButton(
                        onClick = {
                            val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(Visor+Glasses)")
                            activity.startActivity(Intent(Intent.ACTION_VIEW, uri))
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("Last Seen Map") }
                }
            }

            FilledTonalButton(
                onClick = {
                    if (radarJob?.isActive == true) {
                        radarJob?.cancel()
                        radarJob = null
                        radarText = null
                    } else {
                        askBluetooth.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (radarJob?.isActive == true) "Stop Hot/Cold Radar" else "Hot/Cold Bluetooth Radar") }
            radarText?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
            Text(
                "Google Find Hub can't enroll Meta glasses (no Fast Pair/FMDN in their firmware). " +
                    "For offline tracking, keep a Find Hub tag (e.g. Pebblebee/Chipolo card, Moto Tag) in the case.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionCard("Connected Watch") {
            Text(if (watchNodes.isEmpty()) "No Wear OS watch connected" else watchNodes.joinToString(", "))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(
                    onClick = {
                        scope.launch {
                            runCatching {
                                VisorStatePublisher.publish(
                                    activity,
                                    VisorStatePublisher.toSnapshot(
                                        context = activity,
                                        installed = installed,
                                        scopesGranted = REQUIRED_SCOPES.all { it in heldScopes },
                                        status = status,
                                        message = "Manual sync",
                                    ),
                                )
                                message = "Pushed state to watch"
                            }.onFailure { message = "Sync failed: ${it.message}" }
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Sync to Watch") }

                FilledTonalButton(
                    onClick = {
                        scope.launch {
                            val v = visor ?: return@launch
                            message = "Taking photo..."
                            runCatching {
                                v.camera.takePhoto()
                                message = "Photo captured"
                            }.onFailure { message = "Photo failed: ${it.message}" }
                        }
                    },
                    enabled = currentVisor != null && Scope.CAMERA in heldScopes,
                    modifier = Modifier.weight(1f),
                ) { Text("Test Photo") }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}
