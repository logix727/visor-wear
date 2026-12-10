package com.logix727.visorwear.phone

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.android.gms.wearable.Wearable
import com.macedonga.visor.kit.RequestScopes
import com.macedonga.visor.kit.Visor
import com.macedonga.visor.kit.protocol.GlassesStatus
import com.macedonga.visor.kit.protocol.Scope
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

@Composable
private fun PhoneBridgeScreen(activity: ComponentActivity) {
    val scope = rememberCoroutineScope()
    val installed = remember { Visor.isInstalled(activity) }
    var visor by remember { mutableStateOf<Visor?>(null) }
    var heldScopes by remember { mutableStateOf<Set<Scope>>(emptySet()) }
    var status by remember { mutableStateOf<GlassesStatus?>(null) }
    var watchNodes by remember { mutableStateOf<List<String>>(emptyList()) }
    var message by remember { mutableStateOf(if (installed) "Connecting to Visor..." else "Visor is not installed") }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    val askScopes = rememberLauncherForActivityResult(RequestScopes()) { granted ->
        heldScopes = granted
        refreshTrigger++
    }

    LaunchedEffect(installed, refreshTrigger) {
        watchNodes = runCatching {
            Wearable.getNodeClient(activity).connectedNodes.await().map { it.displayName }
        }.getOrDefault(emptyList())

        if (!installed) return@LaunchedEffect
        runCatching {
            val conn = visor ?: withTimeout(10_000L) { Visor.connect(activity) }.also { visor = it }
            heldScopes = conn.scopes()
            message = if (REQUIRED_SCOPES.all { it in heldScopes }) {
                "Connected to Visor"
            } else {
                "Grant State & Camera access to sync with watch"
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
                runCatching {
                    VisorStatePublisher.publish(
                        activity,
                        VisorStatePublisher.toSnapshot(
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
                Text("Scopes granted: ${if (REQUIRED_SCOPES.all { it in heldScopes }) "State & Camera" else heldScopes.joinToString { it.id }.ifEmpty { "None" }}")
                Text("Link: ${s?.link?.id ?: "unknown"} | Name: ${s?.name ?: "-"}")
                Text("Glasses battery: ${s?.battery?.let { "$it%" } ?: "-"} | Case: ${s?.caseBattery?.let { "$it%" } ?: "-"}")
                Text("Recording: ${if (s?.recording == true) "Yes" else "No"} | Worn: ${if (s?.worn == true) "Yes" else "No"}")
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Connected Watch", style = MaterialTheme.typography.titleMedium)
                Text(if (watchNodes.isEmpty()) "No Wear OS watch connected" else watchNodes.joinToString(", "))
            }
        }

        if (installed && !REQUIRED_SCOPES.all { it in heldScopes }) {
            Button(
                onClick = { askScopes.launch(REQUIRED_SCOPES) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Grant Visor Access (State & Camera)")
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
