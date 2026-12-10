package com.logix727.visorwear.wear

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.logix727.visorwear.shared.AiClient
import com.logix727.visorwear.shared.AiTurn
import java.net.HttpURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Asks the AI straight from the watch (LTE or Wi-Fi), using the AI settings the phone copied over.
 * Used automatically when the phone is out of reach, and by the "No phone" screen.
 */
internal object WatchAi {
    private val history = ArrayDeque<AiTurn>()

    fun available(context: Context): Boolean = StandaloneStore.load(context)?.ai?.isUsable == true

    suspend fun ask(context: Context, question: String): Result<String> = runCatching {
        val profile = StandaloneStore.load(context) ?: error("Copy AI to the watch from the phone first")
        EventLog.add(context, "Asking ${profile.ai.provider} from the watch")
        LteNetwork.withPreferredNetwork(context) { network ->
            withContext(Dispatchers.IO) {
                AiClient(profile.ai) { url ->
                    (network?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
                }.ask(question, history = synchronized(history) { history.toList() })
            }
        }.also { answer ->
            synchronized(history) {
                history.addLast(AiTurn(question, answer))
                while (history.size > 4) history.removeFirst()
            }
        }
    }.onFailure { EventLog.add(context, "Watch AI failed: ${it.javaClass.simpleName}") }

    /** Reads [text] aloud on the watch speaker (or paired Bluetooth audio), then frees the engine. */
    fun speak(context: Context, text: String) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context.applicationContext) { status ->
            val tts = engine ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) {
                tts.shutdown()
                return@TextToSpeech
            }
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) = tts.shutdown()

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = tts.shutdown()
            })
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "visor_answer")
        }
    }
}
