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
import androidx.compose.foundation.layout.height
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
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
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
import com.logix727.visorwear.shared.SetupHint
import com.logix727.visorwear.shared.WearPaths
import com.logix727.visorwear.wear.direct.DirectLink
import com.logix727.visorwear.wear.direct.LinkMode
import com.logix727.visorwear.wear.direct.LinkSwitcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class WearMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WearStateStore.load(this)
        // The tile's Ask button opens straight into voice input.
        val askNow = intent?.getBooleanExtra(EXTRA_ASK, false) == true && savedInstanceState == null
        setContent { VisorWatchTheme { VisorWearScreen(this, askNow) } }
    }

    companion object {
        const val EXTRA_ASK = "ask_now"
    }
}

@Composable
private fun VisorWearScreen(activity: ComponentActivity, askNow: Boolean = false) {
    val snap by WearStateStore.state.collectAsState()
    val listState = rememberScalingLazyListState()
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var showMore by remember { mutableStateOf(false) }

    val askNotifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    var linkMode by remember { mutableStateOf(LinkMode.get(activity)) }
    val directActive by DirectLink.active.collectAsState()
    LaunchedEffect(Unit) { LinkSwitcher.evaluate(activity, "app opened") }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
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
                        if (!raw.isNullOrBlank()) WearStateStore.save(activity, GlassesSnapshot.fromJson(raw))
                    }
                }
            } finally {
                items.release()
            }
        }
        // Also tells the phone the watch app exists (ticks "Watch app" in phone setup).
        WearCommandSender.send(activity, WearPaths.CMD_SYNC)
            .onFailure { busyMessage = "Phone not connected" }
    }

    fun trigger(path: String, pendingText: String, payload: ByteArray = ByteArray(0)) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        busyMessage = pendingText
        // Flip Live AI on the watch at once; the phone's state update confirms (or reverts) it.
        if (path == WearPaths.CMD_LIVE_AI_START || path == WearPaths.CMD_LIVE_AI_STOP) {
            WearStateStore.save(activity, WearStateStore.state.value.copy(liveAiActive = path == WearPaths.CMD_LIVE_AI_START))
        }
        scope.launch {
            WearCommandSender.send(activity, path, payload)
                .onSuccess { busyMessage = null }
                .onFailure { busyMessage = "Phone not connected" }
        }
    }

    /** Runs an AI action, or says in plain words what is missing. */
    fun aiAction(action: () -> Unit) {
        // A watch with its own AI copy can always answer (over LTE), even if the phone looks offline.
        val blocker = SetupHint.aiBlocker(snap)?.takeUnless { WatchAi.available(activity) }
        if (blocker != null) busyMessage = blocker else action()
    }

    var askWithVision by remember { mutableStateOf(false) }
    var directAnswer by remember { mutableStateOf<String?>(null) }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!text.isNullOrBlank()) {
            scope.launch {
                // Smart route: phone in reach → glasses answer through the phone.
                // Phone away (LTE watch) → ask the AI directly from the watch and read it aloud here.
                val viaPhone = WearCommandSender.phoneNearby(activity)
                if (viaPhone || !WatchAi.available(activity)) {
                    trigger(
                        if (askWithVision) WearPaths.CMD_ASK_VISION else WearPaths.CMD_ASK,
                        "“$text”",
                        text.toByteArray(Charsets.UTF_8),
                    )
                } else {
                    busyMessage = "No phone — asking over LTE…"
                    WatchAi.ask(activity, text)
                        .onSuccess { answer ->
                            busyMessage = null
                            directAnswer = answer
                            WatchAi.speak(activity, answer)
                        }
                        .onFailure { busyMessage = "No connection — try again with signal" }
                }
            }
        }
    }

    fun dictate(vision: Boolean) = aiAction {
        askWithVision = vision
        runCatching {
            speech.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, if (vision) "Ask about what you see" else "Ask anything"),
            )
        }.onFailure { busyMessage = "No speech input on this watch" }
    }

    LaunchedEffect(askNow) { if (askNow) dictate(vision = false) }

    val hint = SetupHint.of(snap)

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
                // Status: name, batteries, and the one thing in the way (if any).
                item {
                    Card(onClick = { trigger(WearPaths.CMD_SYNC, "Refreshing…") }, modifier = Modifier.fillMaxWidth()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            Text(snap.name ?: "Glasses", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 2.dp)) {
                                Text("👓 ${snap.battery?.let { "$it%" } ?: "--"}", style = MaterialTheme.typography.labelMedium)
                                Text("Case ${snap.caseBattery?.let { "$it%" } ?: "--"}", style = MaterialTheme.typography.labelMedium)
                            }
                            Text(
                                text = busyMessage ?: hint ?: when {
                                    snap.liveAiActive -> "Live AI listening — just talk"
                                    snap.recording -> "Recording"
                                    directActive -> "Ready · direct from watch"
                                    else -> "Ready"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hint != null && busyMessage == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // The four things you actually use.
                item {
                    Button(
                        onClick = {
                            if (snap.liveAiActive) trigger(WearPaths.CMD_LIVE_AI_STOP, "Stopping Live AI…")
                            else aiAction { trigger(WearPaths.CMD_LIVE_AI_START, "Starting Live AI…") }
                        },
                        colors = if (snap.liveAiActive) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                        else ButtonDefaults.buttonColors(),
                        modifier = Modifier.fillMaxWidth(),
                        secondaryLabel = { Text(if (snap.liveAiActive) "Listening" else "Talk hands-free", style = MaterialTheme.typography.labelSmall) },
                        label = { Text(if (snap.liveAiActive) "Stop Live AI" else "Live AI") },
                    )
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = { trigger(WearPaths.CMD_PHOTO, "Photo…") },
                            modifier = Modifier.weight(1f),
                        ) { CenteredLabel("Photo") }
                        FilledTonalButton(
                            onClick = { trigger(WearPaths.CMD_VIDEO_TOGGLE, if (snap.recording) "Stopping…" else "Recording…") },
                            colors = if (snap.recording) ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.error)
                            else ButtonDefaults.filledTonalButtonColors(),
                            modifier = Modifier.weight(1f),
                        ) { CenteredLabel(if (snap.recording) "Stop" else "Video") }
                    }
                }
                item {
                    FilledTonalButton(
                        onClick = { dictate(vision = false) },
                        modifier = Modifier.fillMaxWidth(),
                        secondaryLabel = { Text("Say one question", style = MaterialTheme.typography.labelSmall) },
                        label = { Text("Quick question") },
                    )
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = { trigger(WearPaths.CMD_GLASSES_LIGHT, if (snap.glassesLightOn) "Glasses light off…" else "Glasses light on…") },
                            colors = if (snap.glassesLightOn) ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primary)
                            else ButtonDefaults.filledTonalButtonColors(),
                            modifier = Modifier.weight(1f),
                        ) { CenteredLabel(if (snap.glassesLightOn) "Light ✓" else "Glasses 💡") }
                        FilledTonalButton(
                            onClick = { trigger(WearPaths.CMD_PHONE_TORCH, if (snap.phoneTorchOn) "Phone light off…" else "Phone light on…") },
                            colors = if (snap.phoneTorchOn) ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primary)
                            else ButtonDefaults.filledTonalButtonColors(),
                            modifier = Modifier.weight(1f),
                        ) { CenteredLabel(if (snap.phoneTorchOn) "Phone ✓" else "Phone 🔦") }
                    }
                }
                directAnswer?.let { answer ->
                    item {
                        Card(onClick = { directAnswer = null }, modifier = Modifier.fillMaxWidth()) {
                            Text("Answer (LTE)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(answer, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                lastReplyCard(snap) { trigger(WearPaths.CMD_SYNC, "Refreshing…") }

                item {
                    FilledTonalButton(onClick = { showMore = !showMore }, modifier = Modifier.fillMaxWidth()) {
                        CenteredLabel(if (showMore) "Less" else "More")
                    }
                }

                if (showMore) {
                    item {
                        FilledTonalButton(onClick = { dictate(vision = true) }, modifier = Modifier.fillMaxWidth()) {
                            CenteredLabel("Ask about what I see")
                        }
                    }
                    item {
                        FilledTonalButton(
                            onClick = { activity.startActivity(Intent(activity, ViewfinderActivity::class.java)) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { CenteredLabel("Viewfinder") }
                    }
                    item {
                        FilledTonalButton(
                            onClick = { trigger(WearPaths.CMD_RING_GLASSES, "Ringing glasses…") },
                            modifier = Modifier.fillMaxWidth(),
                        ) { CenteredLabel("Ring glasses") }
                    }
                    item {
                        FilledTonalButton(
                            onClick = { activity.startActivity(Intent(activity, WatchRadarActivity::class.java)) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { CenteredLabel("Find nearby (radar)") }
                    }
                    val lat = snap.lastSeenLat
                    val lon = snap.lastSeenLon
                    if (lat != null && lon != null) {
                        item {
                            FilledTonalButton(
                                onClick = {
                                    runCatching {
                                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon(Glasses)")))
                                    }.onFailure { busyMessage = "No maps app on watch" }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { CenteredLabel("Where I left them") }
                        }
                    }
                    if (snap.pairs.size > 1) {
                        snap.pairs.forEach { pair ->
                            item {
                                FilledTonalButton(
                                    onClick = {
                                        if (!pair.active) trigger(WearPaths.CMD_SELECT_PAIR, "Switching…", pair.serial.toByteArray(Charsets.UTF_8))
                                    },
                                    colors = if (pair.active) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                                    modifier = Modifier.fillMaxWidth(),
                                ) { CenteredLabel((pair.name ?: pair.serial) + if (pair.active) " ✓" else "") }
                            }
                        }
                    }
                    item {
                        FilledTonalButton(
                            onClick = { activity.startActivity(Intent(activity, StandaloneActivity::class.java)) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { CenteredLabel("Chat without phone") }
                    }
                    item {
                        FilledTonalButton(
                            onClick = {
                                val next = linkMode.next()
                                LinkMode.set(activity, next)
                                linkMode = next
                                busyMessage = when {
                                    next == LinkMode.PHONE -> "Glasses always go through your phone"
                                    !DirectLink.hasIdentity(activity) -> "${next.label}: first send the glasses key from the phone (More → Watch without phone)"
                                    next == LinkMode.WATCH -> "Watch only: turn Bluetooth off on the phone so Visor lets go"
                                    else -> "Auto: phone when it's near, watch when it's away"
                                }
                                scope.launch { LinkSwitcher.evaluate(activity, "mode changed") }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            secondaryLabel = { Text(if (directActive) "Now: direct from watch" else "Now: via phone", style = MaterialTheme.typography.labelSmall) },
                            label = { Text("Connection: ${linkMode.label}") },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CenteredLabel(text: String) {
    Text(text, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

private fun ScalingLazyListScope.lastReplyCard(snap: GlassesSnapshot, onClick: () -> Unit) {
    if (snap.lastAssistantAnswer.isNullOrBlank()) return
    item {
        Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
                if (!snap.lastAssistantQuestion.isNullOrBlank()) {
                    Text(
                        snap.lastAssistantQuestion.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(snap.lastAssistantAnswer.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 5, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
