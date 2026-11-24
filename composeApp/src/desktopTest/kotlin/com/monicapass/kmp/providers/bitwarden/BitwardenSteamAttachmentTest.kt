package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.presentation.nativeSteamRaw
import com.monicapass.kmp.send.*
import com.monicapass.kmp.steam.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

/** Real native encryption/parser/service, synthetic keys and injected HTTPS responses. */
class BitwardenSteamAttachmentTest {
    private class Fixture : AutoCloseable {
        val key = JvmBitwardenCrypto.SymmetricKey(ByteArray(32) { it.toByte() }, ByteArray(32) { (it + 32).toByte() })
        val fileKey = JvmBitwardenCrypto.SymmetricKey(ByteArray(32) { (it + 3).toByte() }, ByteArray(32) { (it + 35).toByte() })
        val account = BitwardenVaultAccount("account", "https://vault.example.test", "https://vault.example.test/identity",
            "https://vault.example.test/api", "synthetic@example.test", "device", "access", accessTokenExpiresAtEpochMillis = Long.MAX_VALUE, vaultKeyBase64 = JvmBitwardenCrypto.encodeKey(key))
        var bytes = nativeSteamRaw.encodeToByteArray()
        var encrypted = JvmBitwardenCrypto.encryptFile(bytes, fileKey)
        var size = encrypted.size.toLong()
        var tamper = false
        var metadataMismatch = false
        var changeAfterDownload = false
        var changed = false
        var expectedBound = BitwardenSteamPayload.MAX_BYTES + 65
        val requests = mutableListOf<BitwardenHttpRequest>()
        fun metadata() = buildJsonObject {
            put("id", "file"); put("fileName", JvmBitwardenCrypto.encryptString("synthetic.maFile", key))
            put("key", JvmBitwardenCrypto.encrypt(fileKey.encKey + fileKey.macKey, key))
            put("size", size.toString()); put("url", "https://storage.example.test/file?signature=synthetic")
        }
        // Native encrypted fields must remain byte-stable across repeated GETs.
        val originalMetadata = metadata()
        val cipher = buildJsonObject {
            put("id", "steam"); put("type", 2); put("name", JvmBitwardenCrypto.encryptString("Steam sample", key))
            put("notes", JvmBitwardenCrypto.encryptString("original notes", key)); put("reprompt", 0); put("favorite", false)
            put("revisionDate", "revision"); put("secureNote", buildJsonObject { put("type", 0) })
            put("fields", JsonArray(listOf(buildJsonObject {
                put("name", JvmBitwardenCrypto.encryptString("Monica.Type", key)); put("value", JvmBitwardenCrypto.encryptString("steam_mafile_v1", key)); put("type", 0)
            })))
            put("attachments", JsonArray(listOf(originalMetadata))); put("vendor", buildJsonObject { put("untouched", "original") })
        }
        fun root() = buildJsonObject {
            put("profile", buildJsonObject { put("id", account.accountId); put("email", account.email) })
            put("ciphers", JsonArray(listOf(if (changed) JsonObject(cipher + ("vendor" to JsonPrimitive("changed"))) else cipher)))
            put("folders", JsonArray(emptyList()))
        }
        fun response(root: JsonObject) = BitwardenHttpResponse(200, body = root.toString().encodeToByteArray())
        val service = JvmBitwardenVaultService(BitwardenHttpTransport { request ->
            requests += request
            assertEquals("GET", request.method)
            when {
                java.net.URI(request.url).path.endsWith("/sync") -> response(root())
                request.url.contains("/attachment/") -> response(JsonObject(originalMetadata + mapOf(
                    "size" to JsonPrimitive(size.toString()),
                    "key" to if (metadataMismatch) JsonPrimitive("2.invalid") else originalMetadata.getValue("key"))))
                else -> {
                    assertFalse("Authorization" in request.headers)
                    assertEquals(expectedBound, request.maxResponseBytes)
                    if (changeAfterDownload) changed = true
                    BitwardenHttpResponse(200, body = encrypted.copyOf().also { if (tamper) it[20] = (it[20].toInt() xor 1).toByte() })
                }
            }
        })
        suspend fun view() = service.restoreCached(account, BitwardenVaultSnapshot(account.accountId, account.vaultUrl, account.email, root().toString(), 1))
        suspend fun source(): BitwardenNativeSteamSource = BitwardenNativeSteamSource("bitwarden:synthetic", "Synthetic", service, view(), { true }, {})
        override fun close() { service.lock(); bytes.fill(0); encrypted.fill(0); key.clear(); fileKey.clear() }
    }
    @Test fun actualEncryptedNativeMaFileRoundTripHasNoWritesAndRetainsFullDocument() = runBlocking {
        Fixture().use { f ->
            val before = f.root(); val source = f.source(); val account = source.accounts().single()
            assertEquals(nativeSteamRaw, account.payload.rawJson); assertFalse(account.writable)
            source.validate(account); assertEquals(before, f.root())
            assertTrue(f.requests.all { it.method == "GET" }); assertEquals(4, f.requests.count { java.net.URI(it.url).path.endsWith("/sync") })
        }
    }
    @Test fun remoteChangeDuringAttachmentReadRejectsWholeProjection() = runBlocking {
        Fixture().use { f ->
            f.changeAfterDownload = true
            assertEquals(BitwardenVaultError.CONFLICT, assertFailsWith<BitwardenVaultException> { f.source().accounts() }.error)
        }
    }
    @Test fun metadataOversizeRejectsBeforeFileRequestAndPaddingBoundaryChecksPlaintext() = runBlocking {
        Fixture().use { f ->
            val source = f.source(); f.size = BitwardenSteamPayload.MAX_BYTES.toLong() + 81
            assertEquals(BitwardenVaultError.LIMIT_EXCEEDED, assertFailsWith<BitwardenVaultException> { source.accounts() }.error)
            assertEquals(0, f.requests.count { it.url.startsWith("https://storage") })
        }
        Fixture().use { f ->
            val view = f.view()
            f.bytes.fill(0); f.encrypted.fill(0)
            f.bytes = ByteArray(17) { 7 }; f.encrypted = JvmBitwardenCrypto.encryptFile(f.bytes, f.fileKey); f.size = f.encrypted.size.toLong()
            f.expectedBound = 81
            // 16-byte cap and 17-byte plaintext share the same possible padded ciphertext bound.
            assertEquals(BitwardenVaultError.LIMIT_EXCEEDED, assertFailsWith<BitwardenVaultException> {
                f.service.downloadAttachmentBounded(view.account, "steam", "file", 16)
            }.error)
        }
    }
    @Test fun nativeAttachmentKeyMismatchAndMacCorruptionReject() = runBlocking {
        for (mac in listOf(false, true)) Fixture().use { f ->
            val source = f.source(); if (mac) f.tamper = true else f.metadataMismatch = true
            assertFailsWith<BitwardenVaultException> { source.accounts() }
        }
    }
}
