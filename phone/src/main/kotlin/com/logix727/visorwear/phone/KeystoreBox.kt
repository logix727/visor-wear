package com.logix727.visorwear.phone

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Small AES-GCM box backed by an Android Keystore key; used for API keys so they never sit in plaintext prefs. */
internal object KeystoreBox {
    private const val ALIAS = "visor_wear_secrets"
    private const val PREFS = "visor_wear_secure"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    fun put(context: Context, name: String, value: String?) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (value == null) {
            prefs.edit().remove(name).apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val ct = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val packed = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
        prefs.edit().putString(name, packed).apply()
    }

    fun get(context: Context, name: String): String? {
        val packed = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(name, null) ?: return null
        return runCatching {
            val (ivB64, ctB64) = packed.split(":", limit = 2)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)))
            String(cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrNull()
    }
}

/** AI provider settings on the phone (API key encrypted with [KeystoreBox]). */
internal object AssistantPrefs {
    private const val KEY_CONFIG = "ai_config"
    private const val KEY_PROFILE = "standalone_profile"

    fun load(context: Context): com.logix727.visorwear.shared.AiConfig =
        com.logix727.visorwear.shared.AiConfig.fromJson(KeystoreBox.get(context, KEY_CONFIG))

    fun save(context: Context, config: com.logix727.visorwear.shared.AiConfig) =
        KeystoreBox.put(context, KEY_CONFIG, config.toJson())

    fun loadProfile(context: Context): com.logix727.visorwear.shared.StandaloneProfile? =
        com.logix727.visorwear.shared.StandaloneProfile.fromJson(KeystoreBox.get(context, KEY_PROFILE))

    fun saveProfile(context: Context, profile: com.logix727.visorwear.shared.StandaloneProfile) =
        KeystoreBox.put(context, KEY_PROFILE, profile.toJson())
}
