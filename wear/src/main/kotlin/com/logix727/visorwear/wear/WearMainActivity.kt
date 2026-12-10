package com.logix727.visorwear.wear

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.logix727.visorwear.shared.GlassesSnapshot
import com.logix727.visorwear.shared.WearPaths
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class WearMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WearStateStore.load(this)
        setContent {
            MaterialTheme {
                VisorWearScreen(this)
            }
        }
    }
}

@Composable
private fun VisorWearScreen(activity: ComponentActivity) {
    val snap by WearStateStore.state.collectAsState()
    val listState = rememberScalingLazyListState()
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var busyMessage by remember { mutableStateOf<String?>(null) }

    val askNotifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    LaunchedEffect(Unit) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        runCatching {
            val items = Wearable.getDataClient(activity).dataItems.await()
            try {
                for (item in items) {
                    if (item.uri.path == WearPaths.STATE_DATA_ITEM) {
                        val raw = DataMapItem.fromDataItem(item).dataMap.getString(WearPaths.STATE_JSON_KEY)
                        if (!raw.isNullOrBlank()) {
                            WearStateStore.save(activity, GlassesSnapshot.fromJson(raw))
                        }
                    }
                }
            } finally {
                items.release()
            }
        }
        WearCommandSender.send(activity, WearPaths.CMD_SYNC)
    }

    fun trigger(path: String, pendingText: String, payload: ByteArray = ByteArray(0)) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        busyMessage = pendingText
        scope.launch {
            WearCommandSender.send(activity, path, payload)
                .onSuccess { busyMessage = null }
                .onFailure { busyMessage = it.message ?: "Phone unreachable" }
        }
    }

    // Wrist prompt: dictate on the watch, answered by the phone's AI and spoken on the glasses.
    var askWithVision by remember { mutableStateOf(false) }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!text.isNullOrBlank()) {
            trigger(
                if (askWithVision) WearPaths.CMD_ASK_VISION else WearPaths.CMD_ASK,
                "Asking: $text",
                text.toByteArray(Charsets.UTF_8),
            )
        }
    }

    fun dictate(vision: Boolean) {
        askWithVision = vision
        runCatching {
            speech.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, if (vision) "Ask about what you see" else "Ask anything"),
            )
        }.onFailure { busyMessage = "No speech input on watch" }
    }

    AppScaffold(timeText = { TimeText() }) {
        ScreenScaffold(scrollState = listState) { contentPadding ->
            ScalingLazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    top = contentPadding.calculateTopPadding() + 8.dp,
                    bottom = contentPadding.calculateBottomPadding() + 16.dp,
                    start = 12.dp,
                    end = 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    Card(
                        onClick = { trigger(WearPaths.CMD_SYNC, "Syncing...") },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth().padding(4.dp),
                        ) {
                            Text(
                                text = snap.name ?: "Visor Glasses",
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                Text(
                                    text = "Glasses ${snap.battery?.let { "$it%" } ?: "--"}",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Text(
                                    text = "Case ${snap.caseBattery?.let { "$it%" } ?: "--"}",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            snap.storageFreeMb?.let { mb ->
                                val freeLabel = if (mb >= 1024L) {
                                    "${"%.1f".format(mb / 1024.0)} GB free"
                                } else {
                                    "$mb MB free"
                                }
                                Text(
                                    text = freeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = buildString {
                                    append(snap.link)
                                    if (snap.recording) append(" • REC")
                                    else if (snap.worn) append(" • Worn")
                                    else if (snap.folded) append(" • Folded")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                item {
                    Button(
                        onClick = { trigger(WearPaths.CMD_PHOTO, "Snapping photo...") },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Snap Photo", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                }

                item {
                    Button(
                        onClick = {
                            trigger(
                                WearPaths.CMD_VIDEO_TOGGLE,
                                if (snap.recording) "Stopping video..." else "Starting video...",
                            )
                        },
                        colors = if (snap.recording) {
                            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (snap.recording) "Stop Video" else "Record Video",
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                item {
                    Button(
                        onClick = {
                            trigger(
                                WearPaths.CMD_LIVE_AI_TOGGLE,
                                if (snap.liveAiActive) "Stopping Live AI..." else "Starting Live AI...",
                            )
                        },
                        colors = if (snap.liveAiActive) {
                            ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (snap.liveAiActive) "Stop Live AI" else "Start Live AI",
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                item {
                    FilledTonalButton(onClick = { dictate(vision = false) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Ask (voice)", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                }

                item {
                    FilledTonalButton(onClick = { dictate(vision = true) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Ask About View", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                }

                item {
                    FilledTonalButton(
                        onClick = { activity.startActivity(Intent(activity, ViewfinderActivity::class.java)) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Viewfinder", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                }

                if (snap.pairs.size > 1) {
                    item {
                        Text(
                            "Switch glasses",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    snap.pairs.forEach { pair ->
                        item {
                            FilledTonalButton(
                                onClick = {
                                    if (!pair.active) {
                                        trigger(WearPaths.CMD_SELECT_PAIR, "Switching...", pair.serial.toByteArray(Charsets.UTF_8))
                                    }
                                },
                                colors = if (pair.active) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = (pair.name ?: pair.serial) + (pair.battery?.let { " $it%" } ?: "") +
                                        if (pair.active) " ✓" else "",
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }

                item {
                    FilledTonalButton(
                        onClick = { trigger(WearPaths.CMD_RING_GLASSES, "Ringing glasses...") },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Ring Glasses", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                }

                val lat = snap.lastSeenLat
                val lon = snap.lastSeenLon
                if (lat != null && lon != null) {
                    item {
                        FilledTonalButton(
                            onClick = {
                                val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(Visor+Glasses)")
                                runCatching {
                                    activity.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                }.onFailure {
                                    busyMessage = "No maps app on watch"
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Last Seen Map", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }

                if (!snap.lastAssistantAnswer.isNullOrBlank()) {
                    item {
                        Card(
                            onClick = { trigger(WearPaths.CMD_SYNC, "Syncing...") },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.fillMaxWidth().padding(4.dp),
                            ) {
                                Text(
                                    text = "Last Gemini Reply",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (!snap.lastAssistantQuestion.isNullOrBlank()) {
                                    Text(
                                        text = snap.lastAssistantQuestion.orEmpty(),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = snap.lastAssistantAnswer.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                item {
                    FilledTonalButton(
                        onClick = { activity.startActivity(Intent(activity, StandaloneActivity::class.java)) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Standalone (LTE)", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                }

                item {
                    FilledTonalButton(
                        onClick = { trigger(WearPaths.CMD_SYNC, "Syncing...") },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Refresh Status", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                }

                item {
                    Text(
                        text = busyMessage ?: snap.lastStatusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    )
                }
            }
        }
    }
}
