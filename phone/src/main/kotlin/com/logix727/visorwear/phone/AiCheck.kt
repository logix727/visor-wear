package com.logix727.visorwear.phone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.logix727.visorwear.shared.AiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** One tiny request to the saved AI provider, so a broken key or model shows up in plain words. */
internal object AiCheck {
    suspend fun run(context: Context): String {
        val config = AssistantPrefs.load(context)
        if (!config.isUsable) return "No AI key saved"
        val result = runCatching {
            withContext(Dispatchers.IO) { withTimeout(30_000L) { AiClient(config).ask("Reply with just the word OK.", null) } }
        }
        val text = result.fold(
            onSuccess = { "AI works (${config.provider} ${config.model}): ${it.take(40)}" },
            onFailure = { "AI failed (${config.provider} ${config.model} @ ${runCatching { java.net.URL(config.resolvedBaseUrl()).host }.getOrNull() ?: "native"}${if (config.isGeminiNative) " native" else ""}): ${AiErrors.describe(it)}" },
        )
        EventLog.add(context, text)
        return text
    }
}

class AiCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try { AiCheck.run(context.applicationContext) } finally { pending.finish() }
        }
    }
}
