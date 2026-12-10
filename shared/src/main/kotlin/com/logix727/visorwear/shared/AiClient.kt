package com.logix727.visorwear.shared

import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * AI provider settings. Mirrors Visor's `assistant` backup block (`provider`, `model`, `baseUrl`,
 * `apiKey`, `instructions`) so a Visor backup can configure visor-wear without retyping keys.
 */
@Serializable
data class AiConfig(
    val provider: String = "GEMINI",
    val model: String = "gemini-2.5-flash",
    val baseUrl: String = "",
    val apiKey: String = "",
    val instructions: String = "",
) {
    /** HTTPS only: the API key travels in a header, so never allow a plaintext endpoint. */
    val isUsable: Boolean
        get() = apiKey.isNotBlank() && model.isNotBlank() && resolvedBaseUrl().startsWith("https://")

    /** Visor's provider defaults (core/assistant/Providers.kt); a non-blank [baseUrl] always wins. */
    fun resolvedBaseUrl(): String = customBaseUrl.ifBlank { defaultBaseUrl() }

    /**
     * [baseUrl] unless it is another known provider's address: Visor backups can keep the old provider's URL
     * after switching (e.g. Gemini with api.openai.com), which sent the Google key to OpenAI.
     */
    private val customBaseUrl: String
        get() {
            val url = baseUrl.trim().trimEnd('/')
            if (url.isBlank()) return ""
            val host = runCatching { URL(url).host.lowercase() }.getOrNull() ?: return url
            val known = KNOWN_HOSTS.entries.firstOrNull { host == it.value || host.endsWith("." + it.value) }
            return if (known != null && !known.key.equals(provider, ignoreCase = true)) "" else url
        }

    private fun defaultBaseUrl(): String =
        when (provider.uppercase()) {
            "GEMINI" -> "https://generativelanguage.googleapis.com/v1beta/openai"
            "OPENAI", "CHATGPT" -> "https://api.openai.com/v1"
            "CLAUDE" -> "https://api.anthropic.com/v1"
            "GROK" -> "https://api.x.ai/v1"
            "OPENROUTER" -> "https://openrouter.ai/api/v1"
            "GROQ" -> "https://api.groq.com/openai/v1"
            else -> ""
        }

    val isAnthropic: Boolean get() = provider.equals("CLAUDE", ignoreCase = true)

    /**
     * Gemini on Google's own API (`generateContent`, key in `x-goog-api-key`), like Visor. Its OpenAI-compatible
     * endpoint refuses Google's newer `AQ.` keys with 401.
     */
    val isGeminiNative: Boolean get() = provider.equals("GEMINI", ignoreCase = true) && customBaseUrl.isBlank()

    fun toJson(): String = aiJson.encodeToString(serializer(), this)

    companion object {
        private val KNOWN_HOSTS = mapOf(
            "GEMINI" to "googleapis.com",
            "OPENAI" to "api.openai.com",
            "CLAUDE" to "api.anthropic.com",
            "GROK" to "api.x.ai",
            "OPENROUTER" to "openrouter.ai",
            "GROQ" to "api.groq.com",
        )

        fun fromJson(raw: String?): AiConfig =
            raw?.let { runCatching { aiJson.decodeFromString(serializer(), it) }.getOrNull() } ?: AiConfig()
    }
}

/** Pick-from-a-list provider presets so nobody has to type provider names or model ids. */
data class AiPreset(val provider: String, val label: String, val model: String, val keyUrl: String, val note: String)

object AiPresets {
    val all = listOf(
        AiPreset("GEMINI", "Gemini", "gemini-2.5-flash", "https://aistudio.google.com/apikey", "Free key, sees camera"),
        AiPreset("OPENAI", "ChatGPT", "gpt-4.1-mini", "https://platform.openai.com/api-keys", "Paid, sees camera"),
        AiPreset("CLAUDE", "Claude", "claude-haiku-5-5", "https://console.anthropic.com/settings/keys", "Paid, sees camera"),
        AiPreset("GROQ", "Groq", "meta-llama/llama-4-scout-17b-16e-instruct", "https://console.groq.com/keys", "Free tier, very fast"),
        AiPreset("OPENROUTER", "OpenRouter", "google/gemini-2.5-flash", "https://openrouter.ai/keys", "Any model, one key"),
    )

    fun forProvider(provider: String): AiPreset? = all.firstOrNull { it.provider.equals(provider, ignoreCase = true) }
}

/** One prior exchange kept as short-term memory for Live AI. */
data class AiTurn(val user: String, val assistant: String)

internal val aiJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/**
 * Minimal blocking chat client: OpenAI-compatible `/chat/completions` (Gemini, OpenAI, Grok, Groq,
 * OpenRouter, custom) plus Anthropic `/messages` for Claude. Call from a background dispatcher.
 */
class AiClient(
    private val config: AiConfig,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    fun ask(
        question: String,
        jpeg: ByteArray? = null,
        history: List<AiTurn> = emptyList(),
        systemHint: String = DEFAULT_SYSTEM,
    ): String {
        require(config.isUsable) { "AI provider not configured (set an API key on the phone)" }
        require(question.length <= MAX_QUESTION_CHARS) { "Question too long" }
        val system = listOf(systemHint, config.instructions).filter { it.isNotBlank() }.joinToString("\n\n")
        val (url, body) = if (config.isGeminiNative) {
            "$GEMINI_API/models/${config.model.removePrefix("models/")}:generateContent" to geminiBody(question, jpeg, history, system)
        } else if (config.isAnthropic) {
            "${config.resolvedBaseUrl()}/messages" to anthropicBody(question, jpeg, history, system)
        } else {
            "${config.resolvedBaseUrl()}/chat/completions" to openAiBody(question, jpeg, history, system)
        }
        val conn = openConnection(URL(url))
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 45_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            if (config.isGeminiNative) {
                conn.setRequestProperty("x-goog-api-key", config.apiKey)
            } else if (config.isAnthropic) {
                conn.setRequestProperty("x-api-key", config.apiKey)
                conn.setRequestProperty("anthropic-version", "2023-06-01")
            } else {
                conn.setRequestProperty("Authorization", "Bearer ${config.apiKey}")
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error("AI request failed ($code): ${text.take(200)}")
            return if (config.isGeminiNative) parseGemini(text) else parseAnswer(text, config.isAnthropic)
        } finally {
            conn.disconnect()
        }
    }

    fun openAiBody(question: String, jpeg: ByteArray?, history: List<AiTurn>, system: String): JsonObject =
        buildJsonObject {
            put("model", config.model)
            put("max_tokens", 400)
            putJsonArray("messages") {
                if (system.isNotBlank()) addJsonObject { put("role", "system"); put("content", system) }
                history.forEach { turn ->
                    addJsonObject { put("role", "user"); put("content", turn.user) }
                    addJsonObject { put("role", "assistant"); put("content", turn.assistant) }
                }
                addJsonObject {
                    put("role", "user")
                    if (jpeg == null) {
                        put("content", question)
                    } else {
                        putJsonArray("content") {
                            addJsonObject { put("type", "text"); put("text", question) }
                            addJsonObject {
                                put("type", "image_url")
                                putJsonObject("image_url") {
                                    put("url", "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpeg))
                                }
                            }
                        }
                    }
                }
            }
        }

    fun geminiBody(question: String, jpeg: ByteArray?, history: List<AiTurn>, system: String): JsonObject =
        buildJsonObject {
            if (system.isNotBlank()) {
                putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", system) } } }
            }
            putJsonArray("contents") {
                history.forEach { turn ->
                    addJsonObject { put("role", "user"); putJsonArray("parts") { addJsonObject { put("text", turn.user) } } }
                    addJsonObject { put("role", "model"); putJsonArray("parts") { addJsonObject { put("text", turn.assistant) } } }
                }
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        if (jpeg != null) {
                            addJsonObject {
                                putJsonObject("inlineData") {
                                    put("mimeType", "image/jpeg")
                                    put("data", Base64.getEncoder().encodeToString(jpeg))
                                }
                            }
                        }
                        addJsonObject { put("text", question) }
                    }
                }
            }
            // Room for thinking (newer models think before answering) plus a short spoken answer.
            putJsonObject("generationConfig") { put("maxOutputTokens", 2_000) }
        }

    fun anthropicBody(question: String, jpeg: ByteArray?, history: List<AiTurn>, system: String): JsonObject =
        buildJsonObject {
            put("model", config.model)
            put("max_tokens", 400)
            if (system.isNotBlank()) put("system", system)
            putJsonArray("messages") {
                history.forEach { turn ->
                    addJsonObject { put("role", "user"); put("content", turn.user) }
                    addJsonObject { put("role", "assistant"); put("content", turn.assistant) }
                }
                addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        if (jpeg != null) {
                            addJsonObject {
                                put("type", "image")
                                putJsonObject("source") {
                                    put("type", "base64")
                                    put("media_type", "image/jpeg")
                                    put("data", Base64.getEncoder().encodeToString(jpeg))
                                }
                            }
                        }
                        addJsonObject { put("type", "text"); put("text", question) }
                    }
                }
            }
        }

    companion object {
        const val MAX_QUESTION_CHARS = 2_000
        const val GEMINI_API = "https://generativelanguage.googleapis.com/v1beta"

        fun parseGemini(raw: String): String {
            val root = aiJson.parseToJsonElement(raw).jsonObject
            val text = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("content")?.jsonObject?.get("parts")?.jsonArray
                ?.mapNotNull { part ->
                    val o = part.jsonObject
                    if (o["thought"]?.jsonPrimitive?.contentOrNull == "true") null else o["text"]?.jsonPrimitive?.contentOrNull
                }?.joinToString(" ")
            return text?.trim()?.takeIf { it.isNotEmpty() } ?: error("AI returned no answer")
        }
        const val DEFAULT_SYSTEM =
            "You are a hands-free assistant speaking through smart glasses. Answer in one to three short " +
                "spoken sentences, no markdown. If an image is attached it is what the wearer is looking at."

        fun parseAnswer(raw: String, anthropic: Boolean): String {
            val root = aiJson.parseToJsonElement(raw).jsonObject
            val text = if (anthropic) {
                (root["content"] as? JsonArray)?.mapNotNull {
                    it.jsonObject["text"]?.jsonPrimitive?.contentOrNull
                }?.joinToString(" ")
            } else {
                root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
            }
            return text?.trim()?.takeIf { it.isNotEmpty() } ?: error("AI returned no answer")
        }
    }
}

