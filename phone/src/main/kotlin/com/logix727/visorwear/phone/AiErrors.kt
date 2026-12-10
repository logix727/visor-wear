package com.logix727.visorwear.phone

import java.net.UnknownHostException

/** Plain-words reason an AI call failed. Never includes the key. */
internal object AiErrors {
    fun describe(e: Throwable): String {
        val msg = e.message.orEmpty()
        val code = Regex("""AI request failed \((\d{3})\)""").find(msg)?.groupValues?.get(1)?.toIntOrNull()
        // The provider's own one-line reason ("message": "..."); providers don't echo the key back.
        val server = Regex(""""message"\s*:\s*"([^"]{1,140})""").find(msg)?.groupValues?.get(1)
        val base = when {
            e is UnknownHostException -> "no internet on the phone"
            e is kotlinx.coroutines.TimeoutCancellationException -> "the AI took too long"
            code == 400 && msg.contains("API key", ignoreCase = true) -> "the API key is invalid"
            code == 400 -> "the AI rejected the request (400)"
            code == 401 || code == 403 -> "the API key was refused ($code)"
            code == 404 -> "that model doesn't exist any more (404) — pick another in AI settings"
            code == 429 -> "out of free quota or rate-limited (429) — wait a minute"
            code != null && code >= 500 -> "the AI service is down ($code)"
            else -> msg.take(120).ifBlank { e.javaClass.simpleName }
        }
        // Mask anything key-shaped a provider might echo back.
        val reason = server?.replace(Regex("""[A-Za-z0-9_*\-]*\.[A-Za-z0-9_*.\-]{8,}|AIza[A-Za-z0-9_\-]{8,}|sk-[A-Za-z0-9_\-]{8,}"""), "[key]")
        return if (reason != null && code != null) "$base: $reason" else base
    }
}
