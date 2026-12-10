package com.logix727.visorwear.shared

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class SharedTest {

    private val plainBackup = """
        {"visor":1,"serial":"1WMA","assistant":{"provider":"GEMINI","model":"gemini-2.5-flash","baseUrl":"",
         "apiKey":"k-123","instructions":"Be brief"},
         "credentials":{"currentSerial":"1WMA","identities":[
           {"serial":"1WMA","glasses_address":"AA:BB:CC:DD:EE:FF","private_key_pem":"cGVt","provenance":"setup","state":"active"},
           {"serial":"2XYZ","glasses_address":"11:22:33:44:55:66","private_key_pem":"cGVt2"}]}}
    """.trimIndent()

    /** Mirrors Visor's BackupCrypto.encrypt (app/.../settings/BackupCrypto.kt) with a low iteration count. */
    private fun encrypt(payload: String, pass: String, iterations: Int = 10_000): String {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val saltB64 = Base64.getEncoder().encodeToString(salt)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pass.toCharArray(), salt, iterations, 256)).encoded
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD("visor-backup:1:PBKDF2WithHmacSHA256:$iterations:$saltB64".toByteArray())
        val ct = Base64.getEncoder().encodeToString(c.doFinal(payload.toByteArray()))
        val ivB64 = Base64.getEncoder().encodeToString(iv)
        return """{"visor":1,"encrypted":true,"saved":"","kdf":"PBKDF2WithHmacSHA256","iterations":$iterations,""" +
            """"salt":"$saltB64","cipher":"AES/GCM/NoPadding","iv":"$ivB64","ciphertext":"$ct"}"""
    }

    @Test fun snapshotRoundTrip() {
        val s = GlassesSnapshot(link = "connected", battery = 80, liveAiActive = true, pairs = listOf(PairInfo("A", active = true)))
        assertEquals(s, GlassesSnapshot.fromJson(s.toJson()))
        assertEquals(GlassesSnapshot(), GlassesSnapshot.fromJson("garbage"))
    }

    @Test fun snapshotToleratesUnknownFields() {
        val s = GlassesSnapshot.fromJson("""{"link":"connected","futureField":42}""")
        assertEquals("connected", s.link)
    }

    @Test fun decryptsVisorEnvelopeAndExtractsProfile() {
        val env = encrypt(plainBackup, "correct horse")
        assertTrue(VisorBackup.isEncrypted(env))
        val profile = VisorBackup.toProfile(VisorBackup.open(env, "correct horse".toCharArray()), nowMs = 5)
        assertEquals("k-123", profile.ai.apiKey)
        assertEquals("Be brief", profile.ai.instructions)
        assertEquals("1WMA", profile.currentIdentity?.serial)
        assertEquals("AA:BB:CC:DD:EE:FF", profile.currentIdentity?.glassesAddress)
        assertEquals(2, profile.identities.size)
        assertEquals(profile, StandaloneProfile.fromJson(profile.toJson()))
    }

    @Test fun wrongPassphraseIsReported() {
        val env = encrypt(plainBackup, "correct horse")
        assertFailsWith<WrongPassphraseException> { VisorBackup.open(env, "wrong pass".toCharArray()) }
        assertFailsWith<WrongPassphraseException> { VisorBackup.open(env, null) }
    }

    @Test fun plainBackupOpensWithoutPassphrase() {
        val p = VisorBackup.toProfile(VisorBackup.open(plainBackup, null))
        assertEquals("GEMINI", p.ai.provider)
        assertFailsWith<InvalidBackupException> { VisorBackup.open("""{"nope":1}""", null) }
    }

    @Test fun providerDefaults() {
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai", AiConfig(provider = "GEMINI").resolvedBaseUrl())
        assertEquals("https://x.test/v1", AiConfig(provider = "GEMINI", baseUrl = "https://x.test/v1/").resolvedBaseUrl())
        assertEquals("", AiConfig(provider = "OPENAI_COMPATIBLE").resolvedBaseUrl())
        // API keys must never go over plaintext HTTP.
        assertEquals(false, AiConfig(provider = "OPENAI_COMPATIBLE", baseUrl = "http://evil.test/v1", apiKey = "k").isUsable)
        assertEquals(true, AiConfig(provider = "OPENAI_COMPATIBLE", baseUrl = "https://ok.test/v1", apiKey = "k").isUsable)
    }

    @Test fun openAiBodyCarriesImageAndHistory() {
        val c = AiClient(AiConfig(apiKey = "k"))
        val body = c.openAiBody("what is this", byteArrayOf(1, 2, 3), listOf(AiTurn("hi", "hello")), "sys")
        val msgs = body["messages"]!!.jsonArray
        assertEquals(4, msgs.size)
        val last = msgs.last().jsonObject["content"]!!.jsonArray
        assertEquals("image_url", last[1].jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test fun setupHintsInPlainWords() {
        val now = 10_000_000L
        val ready = GlassesSnapshot(
            visorInstalled = true, visorScopesGranted = true, monitorOn = true, aiReady = true,
            link = "connected", updatedAtMs = now,
        )
        assertEquals(null, SetupHint.of(ready, now))
        assertEquals(null, SetupHint.aiBlocker(ready))
        assertEquals("Open Visor Wear on your phone", SetupHint.of(GlassesSnapshot(), now))
        assertEquals("Finish setup on your phone", SetupHint.of(ready.copy(visorScopesGranted = false), now))
        assertEquals("Glasses are in the case", SetupHint.of(ready.copy(link = "disconnected", charging = true), now))
        assertEquals("Add an AI key on your phone", SetupHint.aiBlocker(ready.copy(aiReady = false)))
        assertEquals(
            "Open Visor Wear on your phone",
            SetupHint.of(ready.copy(monitorOn = false, updatedAtMs = now - SetupHint.STALE_MS - 1), now),
        )
    }

    @Test fun presetsCoverProvidersWithDefaults() {
        AiPresets.all.forEach { p ->
            assertTrue(AiConfig(provider = p.provider, model = p.model, apiKey = "k").isUsable, p.provider)
            assertTrue(p.keyUrl.startsWith("https://"))
        }
    }

    @Test fun parsesAnswers() {
        assertEquals("Hi", AiClient.parseAnswer("""{"choices":[{"message":{"content":" Hi "}}]}""", anthropic = false))
        assertEquals("A B", AiClient.parseAnswer("""{"content":[{"type":"text","text":"A"},{"type":"text","text":"B"}]}""", anthropic = true))
        assertFailsWith<IllegalStateException> { AiClient.parseAnswer("""{"choices":[]}""", anthropic = false) }
    }

    @Test
    fun identityTransferRoundTrip() {
        val id = GlassesIdentity(serial = "1WMH1234", glassesAddress = "AA:BB:CC:DD:EE:FF", privateKeyPemB64 = "UEVN", provenance = "change-owner")
        assertEquals(id, IdentityTransfer.decode(IdentityTransfer.encode(id)))
    }

    @Test
    fun snapshotRouteDefaultsToPhone() {
        assertEquals("phone", GlassesSnapshot.fromJson("{}").route)
        assertEquals("direct", GlassesSnapshot.fromJson(GlassesSnapshot(route = "direct").toJson()).route)
    }

    @Test
    fun staleOtherProviderUrlIsIgnored() {
        val c = AiConfig(provider = "GEMINI", model = "gemini-2.5-flash", baseUrl = "https://api.openai.com/v1", apiKey = "k")
        assertTrue(c.isGeminiNative)
        val custom = AiConfig(provider = "OPENAI", baseUrl = "https://my.proxy.example/v1", apiKey = "k")
        assertEquals("https://my.proxy.example/v1", custom.resolvedBaseUrl())
    }
}
