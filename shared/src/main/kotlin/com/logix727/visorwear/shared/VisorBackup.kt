package com.logix727.visorwear.shared

import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class WrongPassphraseException(cause: Throwable? = null) : Exception("Wrong passphrase or damaged backup", cause)
class InvalidBackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** A glasses owner identity from a Visor backup (`credentials.identities[]`). */
@Serializable
data class GlassesIdentity(
    val serial: String,
    val glassesAddress: String = "",
    val privateKeyPemB64: String = "",
    val devicePublicKeyB64: String? = null,
    val provenance: String = "",
    val state: String = "",
)

/**
 * Everything the watch needs to run without the phone: AI provider settings and (for the future
 * direct-BLE link) the owner identity of the current glasses. Never logged; stored encrypted on the watch.
 */
@Serializable
data class StandaloneProfile(
    val ai: AiConfig = AiConfig(),
    val currentSerial: String? = null,
    val identities: List<GlassesIdentity> = emptyList(),
    val importedAtMs: Long = 0L,
) {
    val currentIdentity: GlassesIdentity?
        get() = identities.firstOrNull { it.serial == currentSerial } ?: identities.firstOrNull()

    fun toJson(): String = aiJson.encodeToString(serializer(), this)

    companion object {
        fun fromJson(raw: String?): StandaloneProfile? =
            raw?.let { runCatching { aiJson.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

/**
 * Reader for Visor backups (`app/.../settings/Backup.kt` + `BackupCrypto.kt`, envelope v1):
 * PBKDF2-HMAC-SHA256 -> AES-256-GCM with AAD `visor-backup:1:<kdf>:<iterations>:<saltB64>`.
 */
object VisorBackup {
    private const val KDF = "PBKDF2WithHmacSHA256"
    private const val CIPHER = "AES/GCM/NoPadding"

    fun isEncrypted(raw: String): Boolean =
        runCatching { aiJson.parseToJsonElement(raw).jsonObject.bool("encrypted") == true }.getOrDefault(false)

    /** Returns the plaintext backup JSON, decrypting it when it is an encrypted envelope. */
    fun open(raw: String, passphrase: CharArray?): JsonObject {
        val root = runCatching { aiJson.parseToJsonElement(raw).jsonObject }
            .getOrElse { throw InvalidBackupException("Not a JSON file", it) }
        if (root.bool("encrypted") != true) {
            if (!root.containsKey("visor")) throw InvalidBackupException("Not a Visor backup")
            return root
        }
        if (passphrase == null || passphrase.isEmpty()) throw WrongPassphraseException()
        if (root.int("visor") != 1) throw InvalidBackupException("Unsupported backup version: ${root.int("visor")}")
        if (root.str("kdf") != KDF) throw InvalidBackupException("Unsupported KDF: ${root.str("kdf")}")
        if (root.str("cipher") != CIPHER) throw InvalidBackupException("Unsupported cipher: ${root.str("cipher")}")
        val iterations = root.int("iterations") ?: -1
        if (iterations !in 10_000..5_000_000) throw InvalidBackupException("Invalid KDF iterations: $iterations")
        val saltB64 = root.str("salt").orEmpty()
        val salt = b64(saltB64, "salt")
        val iv = b64(root.str("iv").orEmpty(), "iv")
        val ct = b64(root.str("ciphertext").orEmpty(), "ciphertext")
        if (salt.size != 16 || iv.size != 12 || ct.size <= 16) throw InvalidBackupException("Malformed envelope")

        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        val key = try {
            SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        var plain: ByteArray? = null
        try {
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD("visor-backup:1:$KDF:$iterations:$saltB64".toByteArray(Charsets.UTF_8))
            plain = cipher.doFinal(ct)
            val parsed = runCatching { aiJson.parseToJsonElement(String(plain, Charsets.UTF_8)).jsonObject }
                .getOrElse { throw InvalidBackupException("Decrypted payload is not JSON", it) }
            if (!parsed.containsKey("visor")) throw InvalidBackupException("Decrypted payload is not a Visor backup")
            return parsed
        } catch (e: AEADBadTagException) {
            throw WrongPassphraseException(e)
        } catch (e: java.security.GeneralSecurityException) {
            throw WrongPassphraseException(e)
        } finally {
            key.fill(0)
            plain?.fill(0)
        }
    }

    /** Extracts AI settings + glasses identities from an opened backup. */
    fun toProfile(backup: JsonObject, nowMs: Long = System.currentTimeMillis()): StandaloneProfile {
        val a = backup["assistant"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val ai = AiConfig(
            provider = a?.str("provider")?.ifBlank { null } ?: "GEMINI",
            model = a?.str("model")?.ifBlank { null } ?: AiConfig().model,
            baseUrl = a?.str("baseUrl").orEmpty(),
            apiKey = a?.str("apiKey").orEmpty(),
            instructions = a?.str("instructions").orEmpty(),
        )
        val creds = backup["credentials"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val identities = creds?.get("identities")?.let { runCatching { it.jsonArray }.getOrNull() }
            ?.mapNotNull { el ->
                val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                val serial = o.str("serial")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                GlassesIdentity(
                    serial = serial,
                    glassesAddress = o.str("glasses_address").orEmpty(),
                    privateKeyPemB64 = o.str("private_key_pem").orEmpty(),
                    devicePublicKeyB64 = o.str("device_public_key"),
                    provenance = o.str("provenance").orEmpty(),
                    state = o.str("state").orEmpty(),
                )
            }.orEmpty()
        return StandaloneProfile(
            ai = ai,
            currentSerial = creds?.str("currentSerial") ?: backup.str("serial")?.ifBlank { null },
            identities = identities,
            importedAtMs = nowMs,
        )
    }

    private fun b64(text: String, field: String): ByteArray {
        if (text.isEmpty()) throw InvalidBackupException("Missing $field")
        return runCatching { Base64.getDecoder().decode(text) }
            .getOrElse { throw InvalidBackupException("Invalid base64 in $field", it) }
    }

    private fun JsonObject.str(k: String): String? = runCatching { this[k]?.jsonPrimitive?.contentOrNull }.getOrNull()
    private fun JsonObject.int(k: String): Int? = runCatching { this[k]?.jsonPrimitive?.intOrNull }.getOrNull()
    private fun JsonObject.bool(k: String): Boolean? = runCatching { this[k]?.jsonPrimitive?.booleanOrNull }.getOrNull()
}

/** Wire format for handing one owner identity from the phone to the watch (direct link opt-in). */
object IdentityTransfer {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    fun encode(id: GlassesIdentity): ByteArray = json.encodeToString(GlassesIdentity.serializer(), id).toByteArray(Charsets.UTF_8)

    fun decode(raw: ByteArray): GlassesIdentity = json.decodeFromString(GlassesIdentity.serializer(), String(raw, Charsets.UTF_8))
}
