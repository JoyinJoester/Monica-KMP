package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.passkey.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlinx.serialization.json.*
import kotlin.test.*

class AndroidPasskeyArchiveCompatibilityTest {
    private fun record(eligible: Boolean = true): VaultPasskey {
        val key = PortablePasskeyCrypto.generate()
        return VaultPasskey("key", "AQIDBA", "example.com", "Example", "AQID", "user", "User", publicKey = key.publicSpki,
            privateKeyReference = "", privateKeyPkcs8 = key.privatePkcs8, passkeyMode = VaultPasskey.MODE_SOFTWARE_ES256,
            isBackupEligible = eligible, isBackedUp = eligible, boundPasswordId = "login")
    }
    @Test fun absentAndNullFlagsRemainUnknownAndUnresolvedOwnerIsRejected() {
        val original = encodeAndroidPortablePasskey(record(), mapOf("login" to 1L))
        val legacy = JsonObject((original - "backupEligible") + mapOf("backupState" to JsonNull, "future" to JsonPrimitive(123)))
        assertFailsWith<TransferBlocked> { decodeAndroidPortablePasskey(legacy, emptyMap(), 10) }
        val key = checkNotNull(decodeAndroidPortablePasskey(legacy, mapOf(1L to "owner"), 10))
        assertFalse(key.hasBackupFlag("backupEligible"))
        assertFalse(key.hasBackupFlag("backupState"))
        val encoded = encodeAndroidPortablePasskey(key, mapOf("owner" to 2L))
        assertFalse("backupEligible" in encoded)
        assertEquals(JsonNull, encoded["backupState"])
        assertEquals(JsonPrimitive(123), encoded["future"])
        assertEquals(JsonPrimitive(2L), encoded["boundPasswordId"])
        val partial = checkNotNull(decodeAndroidPortablePasskey(JsonObject(original - "backupState"), mapOf(1L to "owner"), 10))
        assertTrue(partial.hasBackupFlag("backupEligible") && !partial.hasBackupFlag("backupState"))
    }

    @Test fun androidPkcs8SpkiAndFlagsRoundTripWithOriginalBindingAndIndependentSignature() {
        for (eligible in listOf(false, true)) {
            val original = record(eligible)
            val raw = encodeAndroidPortablePasskey(original, mapOf("login" to 9L))
            assertEquals("LEGACY", raw["passkeyMode"]!!.jsonPrimitive.content)
            assertEquals(9L, raw["boundPasswordId"]!!.jsonPrimitive.long)
            assertEquals(eligible, raw["backupEligible"]!!.jsonPrimitive.boolean)
            val factory = KeyFactory.getInstance("EC")
            val privateKey = factory.generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(raw["privateKeyAlias"]!!.jsonPrimitive.content)))
            val publicKey = factory.generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(raw["publicKey"]!!.jsonPrimitive.content)))
            val challenge = "independent-android-compatibility".encodeToByteArray()
            val signed = Signature.getInstance("SHA256withECDSA").run { initSign(privateKey); update(challenge); sign() }
            assertTrue(Signature.getInstance("SHA256withECDSA").run { initVerify(publicKey); update(challenge); verify(signed) })
            val decoded = decodeAndroidPortablePasskey(raw, mapOf(9L to "new-login"), 10)!!
            assertEquals(original.privateKeyPkcs8, decoded.privateKeyPkcs8); assertEquals("new-login", decoded.boundPasswordId)
            assertEquals(eligible, decoded.isBackupEligible); assertEquals(eligible, decoded.isBackedUp)
            assertEquals(original.userId, decoded.userId); assertEquals(original.credentialId, decoded.credentialId)
        }
    }
    @Test fun mismatchedMaterialInvalidBackupFlagsAndPlainPrivateArchiveAreRejected() {
        val record = record(); val raw = encodeAndroidPortablePasskey(record, mapOf("login" to 1L))
        val other = encodeAndroidPortablePasskey(record(), mapOf("login" to 1L))
        assertFails { decodeAndroidPortablePasskey(JsonObject(raw + ("privateKeyAlias" to other["privateKeyAlias"]!!)), mapOf(1L to "login"), 10) }
        assertFails { decodeAndroidPortablePasskey(JsonObject(raw + ("backupEligible" to JsonPrimitive(false))), mapOf(1L to "login"), 10) }
        assertFails { decodeAndroidArchiveFiles(mapOf("passkeys/passkey_0.json" to raw.toString().encodeToByteArray()), 10, false) }
        assertNull(decodeAndroidPortablePasskey(JsonObject(raw + ("privateKeyAlias" to JsonPrimitive("keystore-alias"))), emptyMap(), 10))
    }
    @Test fun completeEncryptedArchiveProjectsUsableKeysAndPreservesUnknownAssets() {
        val key = record().copy(boundPasswordId = null)
        val raw = encodeAndroidPortablePasskey(key, emptyMap())
        val files = mapOf("passkeys/passkey_0.json" to raw.toString().encodeToByteArray(), "native_api_tokens.json" to "[]".encodeToByteArray())
        val decoded = decodeAndroidArchiveFiles(files, 10, true)
        assertEquals(1, decoded.data.passkeys.size); assertFalse(decoded.data.androidBackupExtras.containsKey("passkeys/passkey_0.json"))
        val bytes = encodeAndroidArchive(decoded.data)
        assertTrue(bytes.isNotEmpty()); assertEquals(1, decoded.preview.passkeyCount)
    }
    @Test fun actualEncryptedDiskImportSurvivesColdReadAndMergeCannotReplaceDifferentKey() = runBlocking {
        val directory = java.nio.file.Files.createTempDirectory("monica-passkey-android-").toFile()
        try {
            val storage = JvmFileVaultStorage(java.io.File(directory, "synthetic.mkv"))
            val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
            vault.create("synthetic-master")
            val source = record(false).copy(boundPasswordId = null, userName = "  user  ",
                rpName = " Example ", userDisplayName = "  用户 ", createdAtEpochMillis = 2, lastUsedAtEpochMillis = 3)
            val raw = encodeAndroidPortablePasskey(source, emptyMap())
            val decoded = decodeAndroidArchiveFiles(mapOf("passkeys/passkey_0.json" to raw.toString().encodeToByteArray()), 10, true).data
            vault.importPortableData(decoded, PortableImportMode.MERGE, 10)
            assertFalse(storage.read()!!.decodeToString().contains(checkNotNull(source.privateKeyPkcs8)))
            val replacement = decoded.copy(passkeys = listOf(decoded.passkeys.single().copy(userName = "different-account")))
            assertFails { vault.importPortableData(replacement, PortableImportMode.MERGE, 11) }
            vault.lock()
            val reopened = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
            assertEquals(VaultOpenResult.Success, reopened.unlock("synthetic-master"))
            reopened.importPortableData(decoded, PortableImportMode.MERGE, 12)
            assertEquals(decoded.passkeys.single(), reopened.getPasskeys().single())
            val key = reopened.getPasskeys().single(); assertEquals(source.privateKeyPkcs8, key.privateKeyPkcs8); assertFalse(key.isBackupEligible)
            val engine = PortablePasskeyEngine(reopened)
            val operation = engine.beginAssertion("""{"rpId":"example.com","challenge":"AQIDBAUGBwgJCgsMDQ4PEA"}""", VerifiedPasskeyCaller("synthetic", "https://example.com") { true })
            engine.confirmAccount(operation.token, key.id)
            var result: String? = null; engine.executeWithPassword(operation.token, "synthetic-master") { result = it.json }
            val response = Json.parseToJsonElement(checkNotNull(result)).jsonObject["response"]!!.jsonObject
            val auth = Base64.getUrlDecoder().decode(response["authenticatorData"]!!.jsonPrimitive.content)
            assertEquals(5, auth[32].toInt()); assertContentEquals(byteArrayOf(0,0,0,0), auth.copyOfRange(33,37))
            reopened.lock()
        } finally { directory.deleteRecursively() }
    }
}
