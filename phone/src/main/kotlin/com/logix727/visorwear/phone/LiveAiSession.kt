package com.logix727.visorwear.phone

import android.content.Context
import com.logix727.visorwear.shared.AiClient
import com.logix727.visorwear.shared.AiConfig
import com.logix727.visorwear.shared.AiTurn
import com.macedonga.visor.kit.Visor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Track B Live AI (works on VDK 0.1.3): every finished wearer utterance (`voice.transcripts`,
 * Scope.MICROPHONE) plus a fresh glasses camera frame (`camera.takeLivePhoto`, Scope.CAMERA) goes
 * to the configured AI provider, and the answer is spoken through the glasses (`voice.speak`).
 * Ends on "stop", from the watch/phone, or after [IDLE_TIMEOUT_MS] without speech.
 */
internal class LiveAiSession(
    private val context: Context,
    private val visor: Visor,
    private val config: AiConfig,
    private val useCamera: Boolean,
    private val scope: CoroutineScope,
    private val onTurn: suspend (String, String) -> Unit,
    private val onEnded: suspend (String) -> Unit,
) {
    private var job: Job? = null
    private val history = ArrayDeque<AiTurn>()

    /** Ignore transcripts until this time so the glasses don't answer their own speech. */
    @Volatile private var mutedUntil = 0L

    @Volatile private var cameraFailed = false

    @Volatile private var lastSpeechAt = System.currentTimeMillis()

    fun start() {
        job = scope.launch {
            val outcome = try {
                coroutineScope {
                    launch { speak("Live AI on.") }
                    var result = "Live AI ended"
                    val listener = launch {
                        visor.voice.transcripts()
                            .filter { !it.partial && System.currentTimeMillis() >= mutedUntil }
                            .collect { t ->
                                val text = t.text.trim()
                                lastSpeechAt = System.currentTimeMillis()
                                if (isStop(text)) {
                                    result = "Live AI stopped by voice"
                                    this@launch.cancel()
                                } else if (text.split(WHITESPACE).size >= 2) {
                                    answer(text)
                                    lastSpeechAt = System.currentTimeMillis()
                                }
                            }
                    }
                    while (listener.isActive) {
                        delay(5_000)
                        if (System.currentTimeMillis() - lastSpeechAt > IDLE_TIMEOUT_MS) {
                            result = "Live AI ended (idle)"
                            listener.cancel()
                        }
                    }
                    result
                }
            } catch (e: CancellationException) {
                throw e // stopped from the watch/phone: the caller announces and updates state
            } catch (e: Exception) {
                "Live AI error: ${e.message}"
            }
            speak("Live AI off.")
            onEnded(outcome)
        }
    }

    private suspend fun answer(question: String) {
        // The camera grab needs Visor's Live; if it failed once, stop waiting up to 8 s on every answer.
        val jpeg = if (useCamera && !cameraFailed) {
            FrameGrabber.grab(context, visor, maxSide = 768).also { if (it == null) cameraFailed = true }
        } else {
            null
        }
        val reply = runCatching {
            withContext(Dispatchers.IO) {
                withTimeout(40_000L) { AiClient(config).ask(question, jpeg, history.toList()) }
            }
        }.getOrElse {
            val why = AiErrors.describe(it)
            EventLog.add(context, "Live AI error: $why")
            "Sorry, the AI isn't working: $why"
        }
        history.addLast(AiTurn(question, reply))
        while (history.size > 4) history.removeFirst()
        speak(reply)
        onTurn(question, reply)
    }

    private suspend fun speak(text: String) {
        // ~0.35 s per word of TTS plus a short tail before we listen again.
        mutedUntil = System.currentTimeMillis() + text.split(' ').size * 350L + 1_500L
        runCatching { visor.voice.speak(text) }
    }

    private fun isStop(text: String): Boolean {
        val t = text.lowercase().trim().trimEnd('.', '!')
        return t == "stop" || t.startsWith("stop live") || t == "end live ai" || t == "goodbye"
    }

    /** Ends the session and says so on the glasses. */
    suspend fun stop(announce: Boolean) {
        val j = job ?: return
        job = null
        j.cancel()
        j.join()
        if (announce) speak("Live AI off.")
    }

    fun stopNow() {
        job?.cancel()
        job = null
    }

    companion object {
        const val IDLE_TIMEOUT_MS = 10 * 60_000L
        private val WHITESPACE = Regex("""\s+""")
    }
}
