package com.logix727.visorwear.wear

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import com.logix727.visorwear.shared.WearPaths

/**
 * Hot/cold finder on the wrist: scans for the glasses' Bluetooth advertisements and buzzes faster
 * the closer you get. Works with or without the phone (glasses only advertise when disconnected).
 */
class WatchRadarActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { VisorWatchTheme { RadarScreen(this) } }
    }
}

@Composable
private fun RadarScreen(activity: ComponentActivity) {
    val snap by WearStateStore.state.collectAsState()
    var hit by remember { mutableStateOf<RadarHit?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var allowed by remember {
        mutableStateOf(activity.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        allowed = r.values.all { it }
        if (!allowed) error = "Bluetooth permission needed"
    }

    LaunchedEffect(Unit) {
        if (!allowed) ask.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT))
    }

    LaunchedEffect(allowed) {
        if (!allowed) return@LaunchedEffect
        runCatching {
            EventLog.add(activity, "Radar scan started")
            BleRadar.scan(activity, snap.name).collect { h ->
                val prev = hit
                if (prev == null || h.address == prev.address || h.rssi > prev.rssi || System.currentTimeMillis() - prev.atMs > 4_000) {
                    hit = h
                }
            }
        }.onFailure {
            error = it.message
            EventLog.add(activity, "Radar error: ${it.message}")
        }
    }

    // Geiger-counter buzz: the stronger the signal, the shorter the gap.
    LaunchedEffect(allowed) {
        if (!allowed) return@LaunchedEffect
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            activity.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            activity.getSystemService(Vibrator::class.java)
        }
        while (true) {
            val h = hit
            if (h != null && System.currentTimeMillis() - h.atMs < 5_000) {
                runCatching { vibrator?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)) }
                delay(((-h.rssi - 40) * 40L).coerceIn(150L, 2_500L))
            } else {
                delay(500)
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val h = hit
        val fresh = h != null && System.currentTimeMillis() - h.atMs < 5_000
        val linkedToPhone = snap.link == "connected" && System.currentTimeMillis() - snap.updatedAtMs < 120_000
        if (!fresh && linkedToPhone) {
            Text(
                text = "Connected to your phone",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Connected glasses don't show on radar. Ring them instead.",
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            androidx.wear.compose.material3.Button(
                onClick = {
                    activity.lifecycleScope.launch { WearCommandSender.send(activity, WearPaths.CMD_RING_GLASSES) }
                },
                modifier = Modifier.padding(top = 8.dp),
            ) { Text("Ring") }
            return@Column
        }
        Text(
            text = when {
                error != null -> error!!
                !fresh -> "Searching…"
                else -> h!!.heat.substringBefore(" —")
            },
            style = MaterialTheme.typography.displaySmall,
            textAlign = TextAlign.Center,
            color = if (fresh) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = if (fresh) "${h!!.rssi} dBm" else "Walk around slowly. Glasses must be awake and not connected.",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
