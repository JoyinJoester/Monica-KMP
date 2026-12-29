package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class LocalSteamImportReliabilityTest {
    @Test fun changedSourcePreservesLocalMetadataAttachmentAndUnknownJsonAcrossColdRead() {
        runBlocking { Fixture().use { f ->
            f.create()
            val first = f.importSource(raw(extra = """, "vendor":{"old":"keep"}, "Session":{"vendor_session":{"old":1}}"""))
            val plaintext = "Synthetic attached bytes".encodeToByteArray()
            val blob = f.service.putAttachmentContent("steam-attachment", plaintext, first.id)
            val attachment = VaultAttachment(id = "steam-attachment", source = VaultAttachment.SOURCE_LOCAL,
                fileName = "synthetic.txt", sizeBytes = blob.plaintextSize, sha256Hex = blob.sha256Hex,
                wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath, downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED,
                createdAtEpochMillis = 10, updatedAtEpochMillis = 10)
            val edited = first.copy(title = "Local remark", notes = "Local note", isFavorite = true, sortOrder = 4,
                categoryId = "local-category", attachments = listOf(attachment), imageReferences = listOf("local-image"),
                authenticator = first.authenticator!!.copy(customIconType = "emoji", customIconValue = "S", boundPasswordId = "bound",
                    link = "https://local.example.test", associatedApp = "local.app"))
            f.service.saveSecureItem(edited, 20)
            val stored = f.service.getSecureItems().single()
            val storedData = requireNotNull(stored.authenticator)
            // encryptedPath is a storage-relative filename; read the actual encrypted blob
            // through its production ID-based storage, not relative to the test process cwd.
            val attachmentBytes = assertNotNull(f.blobs.read("steam-attachment"))
            val next = f.importSource(raw(device = "android:new", extra = """, "vendor":{"new":"keep"}, "Session":{"vendor_session":{"new":2}}"""))
            assertEquals(stored, next.copy(authenticator = stored.authenticator, updatedAtEpochMillis = stored.updatedAtEpochMillis))
            assertEquals(storedData, next.authenticator!!.copy(steamDeviceId = storedData.steamDeviceId,
                steamRawJson = storedData.steamRawJson, steamImportSourceJson = storedData.steamImportSourceJson))
            val exported = Json.parseToJsonElement(LocalSteamFileCodec.encode(next).decodeToString()).jsonObject
            assertEquals(setOf("old", "new"), exported.getValue("vendor").jsonObject.keys)
            assertEquals(setOf("old", "new"), exported.getValue("Session").jsonObject.getValue("vendor_session").jsonObject.keys)
            assertContentEquals(attachmentBytes, assertNotNull(f.blobs.read("steam-attachment")))
            f.cold { cold -> assertEquals(listOf(next), cold.getSecureItems()); assertContentEquals(plaintext, cold.readAttachmentContent("steam-attachment")) }
        } }
    }

    @Test fun sameCanonicalSourceAfterCredentialAndLocalEditsIsAnExactNoOpEvenAfterColdReopen() {
        runBlocking { Fixture().use { f ->
            f.create(); val source = raw()
            val first = f.importSource(source)
            f.service.saveSecureItem(first.copy(title = "Later local name", notes = "Later note",
                authenticator = first.authenticator!!.copy(steamDeviceId = "android:edited", steamRevocationCode = "local-edit")), 20)
            val edited = f.service.getSecureItems().single(); val bytes = f.file.readBytes()
            val pretty = Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), Json.parseToJsonElement(source))
            assertEquals(edited, f.importSource(pretty))
            assertContentEquals(bytes, f.file.readBytes())
            f.cold { cold ->
                val result = cold.upsertLocalSteamImport(parse(pretty), cold.getSecureItems(), cold.sessionGeneration, 40)
                assertEquals(edited, result); assertContentEquals(bytes, f.file.readBytes())
            }
        } }
    }

    @Test fun differentSourceCannotOverwriteLaterCredentialEdit() {
        runBlocking { Fixture().use { f ->
            f.create(); val first = f.importSource(raw())
            f.service.saveSecureItem(first.copy(authenticator = first.authenticator!!.copy(steamDeviceId = "android:local")), 20)
            f.rejectUnchanged { f.importSource(raw(device = "android:incoming")) }
        } }
    }

    @Test fun unknownPrimitiveOrArrayConflictAndMalformedExistingMetadataPreserveBytes() {
        runBlocking { Fixture().use { f ->
            f.create(); val first = f.importSource(raw(extra = """, "vendor":{"key":"old","array":[1,2]}"""))
            val data = requireNotNull(first.authenticator)
            f.rejectUnchanged { f.importSource(raw(extra = """, "vendor":{"key":"new","array":[1,2]}""")) }
            f.rejectUnchanged { f.importSource(raw(extra = """, "vendor":{"key":"old","array":[2,1]}""")) }
            f.service.saveSecureItem(first.copy(authenticator = data.copy(
                steamRawJson = data.steamRawJson.replace("android:original", "android:raw-edit"))), 20)
            f.rejectUnchanged { f.importSource(raw(device = "android:new")) }
            f.service.saveSecureItem(first.copy(authenticator = data.copy(
                steamRawJson = data.steamRawJson.replace("76561198000000000", "76561198000000001"))), 20)
            f.rejectUnchanged { f.importSource(raw(device = "android:new")) }
            f.service.saveSecureItem(first.copy(authenticator = first.authenticator!!.copy(steamRawJson = "broken-json")), 20)
            f.rejectUnchanged { f.importSource(raw(device = "android:new")) }
        } }
    }

    @Test fun legacyUniqueFullIdentityReusesIdButAmbiguousAndDeletedRecordsStayUntouched() {
        runBlocking { Fixture().use { f ->
            f.create(); val first = f.importSource(raw())
            val data = requireNotNull(first.authenticator)
            val legacyRaw = JsonObject(Json.parseToJsonElement(data.steamRawJson).jsonObject.filterKeys { it != "steamid" }).toString()
            val legacy = first.copy(id = "legacy", authenticator = data.copy(steamId = "", steamImportSourceJson = "",
                steamRawJson = legacyRaw))
            f.service.permanentlyDeleteSecureItem(first.id)
            f.service.saveSecureItem(legacy, 20)
            val reused = f.importSource(raw())
            assertEquals("legacy", reused.id)
            f.service.saveSecureItem(reused.copy(id = "ambiguous"), 30)
            f.rejectUnchanged { f.importSource(raw()) }
            f.service.permanentlyDeleteSecureItem("ambiguous")
            f.service.saveSecureItem(reused.copy(isDeleted = true, deletedAtEpochMillis = 40), 40)
            f.rejectUnchanged { f.importSource(raw()) }
        } }
    }

    @Test fun legacyChangedCredentialsAreRejectedAndProviderRecordIsNeverReplaced() {
        runBlocking { Fixture().use { f ->
            f.create(); val first = f.importSource(raw())
            f.service.saveSecureItem(first.copy(authenticator = first.authenticator!!.copy(steamImportSourceJson = "")), 20)
            f.rejectUnchanged { f.importSource(raw(device = "android:new")) }
            f.service.saveSecureItem(first.copy(bitwardenVaultId = 7, bitwardenCipherId = "provider"), 30)
            val provider = f.service.getSecureItems().single()
            val imported = f.importSource(raw())
            assertNotEquals(provider.id, imported.id)
            assertEquals(provider, f.service.getSecureItems().single { it.id == provider.id })
        } }
    }

    @Test fun newIdentitiesAppendWithoutChangingExistingOrUnrelatedItems() {
        runBlocking { Fixture().use { f ->
            f.create(); val first = f.importSource(raw())
            val note = VaultSecureItem("note", VaultSecureItemType.NOTE, "Note", note = VaultNoteData("Local note"), sortOrder = 42)
            f.service.saveSecureItem(note, 20)
            val before = f.service.getSecureItems()
            val second = f.importSource(raw(id = "76561198000000001"))
            assertEquals(first.sortOrder + 1, second.sortOrder)
            before.forEach { original -> assertEquals(original, f.service.getSecureItems().single { it.id == original.id }) }
        } }
    }

    @Test fun staleSourceAndOldLockGenerationCannotWrite() {
        runBlocking { Fixture().use { f ->
            f.create(); val first = f.importSource(raw())
            val baseline = f.service.getSecureItems(); val generation = f.service.sessionGeneration
            f.service.saveSecureItem(first.copy(notes = "Concurrent edit"), 20)
            f.rejectUnchanged { f.service.upsertLocalSteamImport(parse(raw(device = "android:new")), baseline, generation, 30) }
            val current = f.service.getSecureItems(); val bytes = f.file.readBytes()
            f.service.lock(); assertIs<VaultOpenResult.Success>(f.service.unlock(PASSWORD))
            assertFailsWith<VaultLockedException> { f.service.upsertLocalSteamImport(parse(raw()), current, generation, 40) }
            assertContentEquals(bytes, f.file.readBytes())
        } }
    }

    @Test fun beforeWriteFailurePreservesBytesAndRetryWritesOnce() {
        runBlocking { Fixture().use { f ->
            f.create(); val bytes = f.file.readBytes(); val writes = f.storage.writes
            f.storage.failure = Failure.BEFORE
            assertFailsWith<IllegalStateException> { f.importSource(raw()) }
            assertContentEquals(bytes, f.file.readBytes()); assertTrue(f.service.getSecureItems().isEmpty())
            f.storage.failure = Failure.NONE
            val result = f.importSource(raw()); val committed = f.file.readBytes()
            f.importSource(raw())
            assertEquals(writes + 2, f.storage.writes) // one rejected attempt and one committed write
            assertContentEquals(committed, f.file.readBytes())
            f.cold { assertEquals(listOf(result), it.getSecureItems()) }
        } }
    }

    @Test fun unobservablePostReplacementRevokesSessionAndColdRetryRecognizesActualCommit() {
        runBlocking { Fixture().use { f ->
            f.create(); f.storage.failure = Failure.UNREADABLE_AFTER
            assertFailsWith<IllegalStateException> { f.importSource(raw()) }
            assertFalse(f.service.isUnlocked)
            val bytes = f.file.readBytes()
            f.storage.failure = Failure.NONE
            f.cold { cold ->
                val committed = cold.getSecureItems().single()
                assertEquals(committed, cold.upsertLocalSteamImport(parse(raw()), cold.getSecureItems(), cold.sessionGeneration, 40))
                assertContentEquals(bytes, f.file.readBytes())
            }
        } }
    }

    @Test fun explicitCodeOnlyGenerationMatchesIndependentOriginalVectorAndMissingConsentDoesNotWrite() {
        runBlocking { Fixture().use { f ->
            f.create()
            f.rejectUnchanged { f.importSource("""{"account_name":"synthetic","shared_secret":"$SECRET"}""") }
            val item = f.importSource("""{"monica_missing_steamid":true,"account_name":"synthetic","shared_secret":"$SECRET"}""")
            assertEquals("monica-missing-steamid-edbd8d16a7cb0f85e79a2f18", item.authenticator!!.steamId)
            assertEquals(item, f.importSource(LocalSteamFileCodec.encode(item).decodeToString()))
        } }
    }

    @Test fun aliasConflictsInvalidIdentityAndNoncanonicalSecretsNeverWrite() {
        runBlocking { Fixture().use { f ->
            f.create()
            for (source in listOf(raw(extra = ", \"SteamID\":\"76561198000000001\""),
                raw(extra = """, "Session":{"SteamID":"76561198000000001"}"""),
                raw(extra = """, "Session":{"vendor":1}, "session":{"vendor":2}"""),
                raw(id = "not-an-id"), raw().replace(SECRET, "c2VjcmV0"), raw().replace(SECRET, "MTIzNDU2Nzg5MDEyMzQ1Njc4OTB="))) {
                f.rejectUnchanged { f.importSource(source) }
            }
        } }
    }

    private class Fixture : AutoCloseable {
        val directory = Files.createTempDirectory("monica-kmp-steam-reliability-").toFile()
        val file = File(directory, "vault.mkv")
        val blobs = JvmFileAttachmentBlobStorage(File(directory, "blobs"))
        val storage = FaultStorage(JvmFileVaultStorage(file))
        val service = newService(storage)
        suspend fun create() { assertIs<VaultCreateResult.Success>(service.create(PASSWORD)) }
        suspend fun importSource(source: String): VaultSecureItem = service.upsertLocalSteamImport(parse(source), service.getSecureItems(), service.sessionGeneration, 100)
        suspend fun rejectUnchanged(action: suspend () -> Unit) {
            val bytes = file.readBytes(); val items = service.getSecureItems(); val writes = storage.writes
            assertFailsWith<IllegalArgumentException> { action() }
            assertContentEquals(bytes, file.readBytes()); assertEquals(items, service.getSecureItems()); assertEquals(writes, storage.writes)
        }
        suspend fun cold(block: suspend (SecureVaultService) -> Unit) {
            val cold = newService(JvmFileVaultStorage(file))
            try { assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD)); block(cold) } finally { cold.close() }
        }
        private fun newService(storage: VaultStorage) = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        override fun close() { service.close(); check(directory.name.startsWith("monica-kmp-steam-reliability-")); directory.deleteRecursively() }
    }
    private enum class Failure { NONE, BEFORE, UNREADABLE_AFTER }
    private class FaultStorage(private val delegate: VaultStorage) : InterceptingVaultStorage(delegate) {
        var failure = Failure.NONE; var writes = 0; private var observationFails = false
        override suspend fun read(): ByteArray? { check(!observationFails) { "Synthetic observation failure" }; return delegate.read() }
        override suspend fun intercept(commit: suspend () -> Unit) {
            writes++
            check(failure != Failure.BEFORE) { "Synthetic pre-write failure" }
            commit()
            if (failure == Failure.UNREADABLE_AFTER) { observationFails = true; error("Synthetic unobservable replacement") }
        }
    }
    private companion object {
        const val PASSWORD = "Steam-Reliability-Synthetic!"
        const val SECRET = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA="
        fun raw(id: String = "76561198000000000", device: String = "android:original", extra: String = "") =
            """{"steamid":"$id","account_name":"synthetic","shared_secret":"$SECRET","device_id":"$device"$extra}"""
        fun parse(raw: String): SteamMaFilePayload = SteamMaFileParser.parse(raw.encodeToByteArray(), "synthetic.maFile")
    }
}
