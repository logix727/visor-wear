package com.logix727.visorwear.wear

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.logix727.visorwear.shared.AiClient
import com.logix727.visorwear.shared.AiTurn
import java.net.HttpURLConnection
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Standalone (LTE) mode, v0.4.0 groundwork: asks the AI provider imported from the Visor backup
 * directly over the watch's own cellular link and speaks the answer on the watch, so it works with
 * the phone left at home. (Direct BLE link to the glasses is the remaining v0.4.0 milestone.)
 */
class StandaloneActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { VisorWatchTheme { StandaloneScreen(this) } }
    }
}

/** Requests a cellular network (Wear OS drops the Bluetooth proxy when the phone is away). */
internal object LteNetwork {
    suspend fun <T> withPreferredNetwork(context: Context, block: suspend (Network?) -> T): T {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        var callback: ConnectivityManager.NetworkCallback? = null
        val network = suspendCancellableCoroutine { cont ->
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (cont.isActive) cont.resume(network)
                }

                override fun onUnavailable() {
                    if (cont.isActive) cont.resume(null)
                }
            }
            callback = cb
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .build()
            runCatching { cm.requestNetwork(request, cb, 10_000) }.onFailure { if (cont.isActive) cont.resume(null) }
        }
        return try {
            block(network)
        } finally {
            callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        }
    }
}

@Composable
private fun StandaloneScreen(activity: ComponentActivity) {
    val listState = rememberScalingLazyListState()
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf(StandaloneStore.load(activity)) }
    var status by remember { mutableStateOf<String?>(null) }
    var lastQ by remember { mutableStateOf<String?>(null) }
    var lastA by remember { mutableStateOf<String?>(null) }
    var phoneNearby by remember { mutableStateOf<Boolean?>(null) }
    val history = remember { ArrayDeque<AiTurn>() }

    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(activity) { ok -> if (ok == TextToSpeech.SUCCESS) tts = engine }
        onDispose { engine.shutdown() }
    }

    LaunchedEffect(Unit) { phoneNearby = WearCommandSender.phoneNearby(activity) }

    fun ask(question: String) {
        val p = profile ?: return
        lastQ = question
        lastA = null
        status = "Connecting over LTE…"
        scope.launch {
            val answer = runCatching {
                LteNetwork.withPreferredNetwork(activity) { network ->
                    status = if (network != null) "Asking ${p.ai.provider} (cellular)…" else "Asking ${p.ai.provider}…"
                    withContext(Dispatchers.IO) {
                        AiClient(p.ai) { url ->
                            (network?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
                        }.ask(question, history = history.toList())
                    }
                }
            }
            answer.onSuccess {
                lastA = it
                status = null
                history.addLast(AiTurn(question, it))
                while (history.size > 4) history.removeFirst()
                tts?.speak(it, TextToSpeech.QUEUE_FLUSH, null, "answer")
            }.onFailure { status = "Failed: ${it.message}" }
        }
    }

    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!text.isNullOrBlank()) ask(text)
    }

    AppScaffold {
        ScreenScaffold(scrollState = listState) { padding ->
            ScalingLazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 16.dp,
                    start = 12.dp,
                    end = 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    Text("Standalone (LTE)", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                }
                val p = profile
                if (p == null) {
                    item {
                        Text(
                            "No profile yet. On the phone: Visor Wear → Visor Backup → Import Backup → Send to Watch.",
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                        )
                    }
                    item {
                        FilledTonalButton(onClick = { profile = StandaloneStore.load(activity) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Reload")
                        }
                    }
                } else {
                    item {
                        Button(
                            onClick = {
                                speech.launch(
                                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                        .putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask anything"),
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Ask (voice)", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
                    }
                    if (lastQ != null || lastA != null || status != null) {
                        item {
                            Card(onClick = {}, modifier = Modifier.fillMaxWidth()) {
                                lastQ?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                                lastA?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                status?.let {
                                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    item {
                        Text(
                            buildString {
                                append("AI: ${p.ai.provider} / ${p.ai.model}")
                                p.currentIdentity?.let { append("\nGlasses: ${it.serial}") }
                                append(
                                    when (phoneNearby) {
                                        true -> "\nPhone nearby — phone mode is better"
                                        false -> "\nPhone away — using watch LTE"
                                        null -> ""
                                    },
                                )
                                append("\nDirect glasses link: coming in v0.4")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                        )
                    }
                    item {
                        FilledTonalButton(
                            onClick = {
                                StandaloneStore.clear(activity)
                                profile = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Forget Profile", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
                    }
                }
            }
        }
    }
}
