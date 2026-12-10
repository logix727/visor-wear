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
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.google.android.gms.location.LocationServices
import com.google.android.gms.wearable.Wearable
import com.macedonga.visor.kit.RequestScopes
import com.macedonga.visor.kit.Visor
import com.macedonga.visor.kit.protocol.GlassesStatus
import com.macedonga.visor.kit.protocol.Scope
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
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
private val REQUESTED_SCOPES = setOf(Scope.STATE, Scope.CAMERA, Scope.VOICE, Scope.CONVERSATIONS)

@Composable
private fun PhoneBridgeScreen(activity: ComponentActivity) {
    val scope = rememberCoroutineScope()
    val installed = remember { Visor.isInstalled(activity) }
    val monitorRunning by VisorMonitorService.running.collectAsState()

    var visor by remember { mutableStateOf<Visor?>(null) }
    var heldScopes by remember { mutableStateOf<Set<Scope>>(emptySet()) }
    var status by remember { mutableStateOf<GlassesStatus?>(null) }
    var watchNodes by remember { mutableStateOf<List<String>>(emptyList()) }
    var message by remember { mutableStateOf(if (installed) "Connecting to Visor..." else "Visor is not installed") }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    var alertsEnabled by remember { mutableStateOf(LeftBehindPrefs.isAlertsEnabled(activity)) }
    var safeZone by remember { mutableStateOf(LeftBehindPrefs.getSafeZone(activity)) }
    var extras by remember { mutableStateOf(LeftBehindPrefs.loadExtras(activity)) }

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
                "Connected (grant Voice & Conversations for Ring + Q&A)"
            } else {
                "Grant Visor access to sync with watch"
            }
        }.onFailure { err ->
            message = "Visor connection error: ${err.message}"
        }
    }

    val currentVisor = visor
    LaunchedEffect(currentVisor, heldScopes) {
        if (currentVisor != null && Scope.STATE in heldScopes) {
            currentVisor.glasses.status.collect { s ->
                status = s
                extras = LeftBehindPrefs.loadExtras(activity)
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

    DisposableEffect(Unit) {
        onDispose {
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

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Glasses", style = MaterialTheme.typography.titleMedium)
                val s = status
                Text("Visor installed: ${if (installed) "Yes" else "No"}")
                Text(
                    "Scopes: ${
                        heldScopes.joinToString { it.id }.ifEmpty { "None" }
                    }",
                )
                Text("Link: ${s?.link?.id ?: "unknown"} | Name: ${s?.name ?: "-"}")
                Text("Glasses battery: ${s?.battery?.let { "$it%" } ?: "-"} | Case: ${s?.caseBattery?.let { "$it%" } ?: "-"}")
                Text("Recording: ${if (s?.recording == true) "Yes" else "No"} | Worn: ${if (s?.worn == true) "Yes" else "No"}")
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Left-Behind Alerts & Find My Glasses", style = MaterialTheme.typography.titleMedium)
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

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            if (monitorRunning) {
                                VisorMonitorService.stop(activity)
                                message = "Background monitor stopped"
                            } else {
                                val perms = buildList {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        add(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                                    add(Manifest.permission.ACCESS_COARSE_LOCATION)
                                }.toTypedArray()
                                askMonitorPermissions.launch(perms)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (monitorRunning) "Stop Monitor" else "Start Monitor")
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
                                    askMonitorPermissions.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION,
                                        ),
                                    )
                                } else {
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
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (safeZone != null) "Clear Safe Zone" else "Set Safe Zone")
                    }
                }

                val lat = extras.lastSeenLat
                val lon = extras.lastSeenLon
                val at = extras.lastSeenAtMs
                if (at != null) {
                    val timeText = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))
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
                    ) {
                        Text("Ring Glasses")
                    }

                    if (lat != null && lon != null) {
                        FilledTonalButton(
                            onClick = {
                                val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(Visor+Glasses)")
                                activity.startActivity(Intent(Intent.ACTION_VIEW, uri))
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Last Seen Map")
                        }
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Connected Watch", style = MaterialTheme.typography.titleMedium)
                Text(if (watchNodes.isEmpty()) "No Wear OS watch connected" else watchNodes.joinToString(", "))
            }
        }

        if (installed && !REQUESTED_SCOPES.all { it in heldScopes }) {
            Button(
                onClick = { askScopes.launch(REQUESTED_SCOPES) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Grant Visor Access (State, Camera, Voice, Q&A)")
            }
        }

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
            ) {
                Text("Sync to Watch")
            }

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
            ) {
                Text("Test Photo")
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}
