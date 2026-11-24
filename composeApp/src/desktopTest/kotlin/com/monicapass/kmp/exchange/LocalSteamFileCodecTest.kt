package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.*
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.*
import kotlinx.serialization.json.*

class LocalSteamFileCodecTest {
    private val secret = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA="
    private fun item(raw: String = "", id: String = "76561198000000000") = VaultSecureItem(
        id = "steam-test", itemType = VaultSecureItemType.AUTHENTICATOR, title = "Remark",
        authenticator = VaultAuthenticatorData(secret = "steam://$secret", otpType = VaultOtpType.STEAM,
            steamId = id, accountName = "account", steamSharedSecretBase64 = secret,
            steamRawJson = raw, steamRevocationCode = "R00001", steamDeviceId = "android:test"),
    )

    @Test fun exportRoundTripsKnownCredentialsAndPreservesVendorFields() {
        val encoded = LocalSteamFileCodec.encode(item("""{"vendor":{"opaque":7},"Session":{"vendor_session":true}}"""))
        val parsed = LocalSteamFileCodec.decode(encoded, "test.maFile")
        assertEquals(secret, parsed.sharedSecretBase64)
        assertEquals("R00001", parsed.revocationCode)
        assertEquals("Remark", parsed.displayName)
        assertEquals("android:test", parsed.deviceId)
        val root = Json.parseToJsonElement(encoded.decodeToString()).jsonObject
        assertEquals(7, root["vendor"]!!.jsonObject["opaque"]!!.jsonPrimitive.int)
        assertTrue(root["Session"]!!.jsonObject["vendor_session"]!!.jsonPrimitive.boolean)
    }

    @Test fun codeOnlyExportRemovesStaleSessionCredentialsAndRejectsAmbiguousRawSessions() {
        val encoded = LocalSteamFileCodec.encode(item("""{"steamid":"76561198000000000","access_token":"stale","session":{"SteamID":"76561198000000000","OAuthToken":"stale","vendor":4}}""", ""))
        val text = encoded.decodeToString()
        assertFalse(text.contains("stale"))
        val root = Json.parseToJsonElement(text).jsonObject
        assertTrue(root["monica_missing_steamid"]!!.jsonPrimitive.boolean)
        assertEquals(4, root["Session"]!!.jsonObject["vendor"]!!.jsonPrimitive.int)
        assertFails { LocalSteamFileCodec.encode(item("""{"Session":{"x":1},"session":{"x":2}}""")) }
    }

    @Test fun decryptsOriginalSdaParametersAndRejectsWrongPasswordOrAmbiguousManifest() {
        val password = "synthetic password"
        val salt = ByteArray(8) { it.toByte() }
        val iv = ByteArray(16) { (it + 16).toByte() }
        val spec = PBEKeySpec(password.toCharArray(), salt, 50_000, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        spec.clearPassword()
        val plaintext = """{"account_name":"account","shared_secret":"$secret"}""".encodeToByteArray()
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val encrypted = Base64.getEncoder().encode(cipher.doFinal(plaintext))
        key.fill(0)
        val entry = """{"filename":"account.maFile","encryption_salt":"${Base64.getEncoder().encodeToString(salt)}","encryption_iv":"${Base64.getEncoder().encodeToString(iv)}"}"""
        val manifest = """{"entries":[$entry]}""".encodeToByteArray()
        assertEquals(secret, LocalSteamFileCodec.decode(encrypted, "account.maFile", manifest, password).sharedSecretBase64)
        assertFails { LocalSteamFileCodec.decode(encrypted, "account.maFile", manifest, "wrong password") }
        assertFails { LocalSteamFileCodec.decode(encrypted, "other.maFile", manifest, password) }
        assertFails { LocalSteamFileCodec.decode(encrypted, "account.maFile", """{"entries":[$entry,$entry]}""".encodeToByteArray(), password) }
    }

    @Test fun unreadableMetadataAndOversizeInputAreNotSilentlyDiscarded() {
        assertFails { LocalSteamFileCodec.encode(item("not json")) }
        assertFails { LocalSteamFileCodec.decode(ByteArray(2 * 1024 * 1024 + 1), "large.maFile") }
    }
}
