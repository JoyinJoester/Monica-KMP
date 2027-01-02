package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.providers.backup.BackupPayloadStore
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class VaultMaintenanceTest {
    @Test fun fiveThousandEquivalentProjectsUseOneSurvivorAndAntichainAnalysisIsBounded() {
        val entries = (0 until 5000).map { VaultEntry(it.toString().padStart(5, '0'), "Large synthetic project", "u", "p") }
        val start = System.nanoTime()
        val records = maintenanceRecords(entries, emptyList(), emptyList(), emptyList(), emptySet())
        val plan = dedupReview(entries, records, 1, 1)
        assertEquals(4999, plan.rows.size); assertTrue(plan.rows.all { it.keeperKey == "password:00000" })
        println("KMP_DEDUP_5000 analysisMs=${(System.nanoTime() - start) / 1_000_000}")
        val variants = entries.take(257).map { it.copy(customFields = listOf(VaultCustomField("field", "Unique", it.id))) }
        val bounded = dedupReview(variants, maintenanceRecords(variants, emptyList(), emptyList(), emptyList(), emptySet()), 1, 1)
        assertTrue(bounded.rows.isEmpty()); assertEquals(257, bounded.retained)
    }

    @Test fun fileAttachmentExclusiveCreateNeverOverwritesAConcurrentBlob() = runBlocking {
        val directory = java.nio.file.Files.createTempDirectory("monica-maintenance-blob-").toFile()
        try {
            val store = JvmFileAttachmentBlobStorage(directory)
            store.create("fixture", byteArrayOf(1, 2, 3))
            assertFails { store.create("fixture", byteArrayOf(4, 5, 6)) }
            assertContentEquals(byteArrayOf(1, 2, 3), store.read("fixture"))
        } finally { directory.deleteRecursively() }
    }
    private val password = "Synthetic-maintenance-password"
    private fun vault(storage: MemoryVaultStorage = MemoryVaultStorage(), blobs: AttachmentBlobStorage = MemoryAttachmentBlobStorage()) =
        SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000), blobs)
    private class Payloads : BackupPayloadStore {
        override val available = true
        val values = linkedMapOf<String, ByteArray>()
        var corrupt = false
        override suspend fun create(id: String, encryptedBundle: ByteArray) { check(id !in values); values[id] = encryptedBundle.copyOf() }
        override suspend fun read(id: String) = values.getValue(id).copyOf().also { if (corrupt) it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        override suspend fun remove(id: String) { values.remove(id)?.fill(0) }
    }
    @Test fun clonedVaultSyncShowsConflictsKeepsOmissionsAndRecoversSelectivelyAfterColdUnlock() = runBlocking {
        val storage = MemoryVaultStorage(); var local = vault(storage); val remote = vault(); val payloads = Payloads()
        try {
            local.create(password)
            local.upsert(VaultEntry("shared", "Account", "user", "base"))
            local.upsert(VaultEntry("omitted", "Local only", "user", "keep"))
            val seed = local.exportEncryptedBackup()
            assertIs<VaultRestoreResult.Success>(remote.restoreEncryptedBackup(seed, password)); seed.fill(0)
            remote.upsert(remote.getAll().first { it.id == "shared" }.copy(password = "remote-change"))
            remote.permanentlyDelete("omitted")
            remote.upsert(VaultEntry("added", "New remote", "remote", "added-secret"))
            local.upsert(local.getAll().first { it.id == "shared" }.copy(password = "local-change"))
            val bytes = remote.exportSyncVersion(); val before = storage.bytes!!.copyOf()
            val review = local.previewSyncVersion(bytes)
            assertContentEquals(before, storage.bytes)
            assertEquals(setOf("password:shared", "password:added"), review.rows.map { it.key }.toSet())
            assertEquals(VaultReviewChange.CONFLICT, review.rows.first { it.key == "password:shared" }.change)
            val recovery = local.applySyncVersion(bytes, review, review.rows.mapTo(hashSetOf()) { it.key }, payloads, 10)
            val point = VaultBackupBundleCodec.decode(payloads.read(recovery.id))!!
            assertNotNull(VaultFileCodec.decode(point.vaultBytes).sealedPortableWrap)
            assertEquals("remote-change", local.getAll().first { it.id == "shared" }.password)
            assertTrue(local.getAll().any { it.id == "omitted" })
            local.upsert(local.getAll().first { it.id == "added" }.copy(notes = "later edit"))
            local.close(); local = vault(storage); assertEquals(VaultOpenResult.Success, local.unlock(password))
            val restore = local.previewMaintenanceRecovery(recovery.id, payloads)
            assertFalse(restore.rows.first { it.key == "password:added" }.available)
            assertTrue(restore.rows.first { it.key == "password:shared" }.available)
            assertFails { local.applyMaintenanceRecovery(restore, setOf("password:added"), payloads) }
            local.applyMaintenanceRecovery(restore, setOf("password:shared"), payloads)
            assertEquals("local-change", local.getAll().first { it.id == "shared" }.password)
            assertEquals("later edit", local.getAll().first { it.id == "added" }.notes)
            bytes.fill(0)
        } finally { local.close(); remote.close() }
    }
    @Test fun tombstonesAreExplicitAndWrongVaultOrStalePreviewCannotWrite() = runBlocking {
        val local = vault(); val remote = vault(); val unrelated = vault(); val payloads = Payloads()
        try {
            local.create(password); unrelated.create(password)
            local.upsert(VaultEntry("id", "Account", "u", "p"))
            val seed = local.exportEncryptedBackup(); remote.restoreEncryptedBackup(seed, password); seed.fill(0)
            remote.softDelete("id", 5)
            val bytes = remote.exportSyncVersion(); val review = local.previewSyncVersion(bytes)
            assertEquals(VaultReviewChange.DELETE, review.rows.single().change)
            assertFalse(local.getAll().single().isDeleted)
            assertFails { unrelated.previewSyncVersion(bytes) }
            assertFails { local.applySyncVersion(bytes, review, emptySet(), payloads, 6) }
            local.setFavorite("id", true, 7)
            assertFails { local.applySyncVersion(bytes, review, setOf("password:id"), payloads, 8) }
            val fresh = local.previewSyncVersion(bytes)
            local.applySyncVersion(bytes, fresh, setOf("password:id"), payloads, 8)
            assertTrue(local.getAll().single().isDeleted)
            bytes.fill(0)
        } finally { local.close(); remote.close(); unrelated.close() }
    }
    @Test fun encryptedAttachmentsRoundTripAndCollisionsPreserveBothOriginals() = runBlocking {
        val localBlobs = MemoryAttachmentBlobStorage(); val remoteBlobs = MemoryAttachmentBlobStorage()
        val local = vault(blobs = localBlobs); val remote = vault(blobs = remoteBlobs)
        try {
            local.create(password)
            val seed = local.exportEncryptedBackup(); remote.restoreEncryptedBackup(seed, password); seed.fill(0)
            val data = "Synthetic attachment".encodeToByteArray()
            val blob = remote.putAttachmentContent("blob", data)
            remote.upsert(VaultEntry("id", "Attachment", "u", "p", attachments = listOf(VaultAttachment("blob", VaultAttachment.SOURCE_LOCAL, "file.txt",
                sizeBytes = blob.plaintextSize, sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath, createdAtEpochMillis = 1, updatedAtEpochMillis = 1))))
            val bytes = remote.exportSyncVersion(); val plan = local.previewSyncVersion(bytes)
            localBlobs.write("blob", byteArrayOf(1, 2, 3))
            assertFails { local.applySyncVersion(bytes, plan, setOf("password:id"), Payloads(), 10) }
            assertContentEquals(byteArrayOf(1, 2, 3), localBlobs.read("blob")); assertTrue(local.getAll().isEmpty())
            localBlobs.delete("blob")
            local.applySyncVersion(bytes, plan, setOf("password:id"), Payloads(), 10)
            assertContentEquals(data, local.readAttachmentContent("blob"))
            assertTrue(local.previewSyncVersion(bytes).rows.isEmpty(), "Device-local path hints must not cause a repeat conflict")
            bytes.fill(0)
        } finally { local.close(); remote.close() }
    }
    @Test fun dedupRequiresOneCompleteSurvivorAndPreservesMultiplicityUnknownsAndReferences() = runBlocking {
        val local = vault(); val payloads = Payloads()
        try {
            local.create(password)
            val field = VaultCustomField("f", "Region", "A")
            val base = VaultEntry("a", "Account", "user", "secret")
            listOf(base.copy(customFields = listOf(field)), base.copy(id = "b"),
                base.copy(id = "c", customFields = listOf(field, field)),
                base.copy(id = "d", notes = "Only D has this note"),
                base.copy(id = "unknown", androidBackupMetadata = buildJsonObject { put("future", true) }),
                base.copy(id = "passkey", passkeyBindings = "opaque"),
                base.copy(id = "ref"), base.copy(id = "referrer", ssoRefEntryId = "ref"),
                base.copy(id = "block", customFields = listOf(field.copy(title = "monica.content.block.unknown"))))
                .forEach { local.upsert(it) }
            val review = local.previewDeduplication()
            assertEquals(setOf("password:a", "password:b"), review.rows.map { it.key }.toSet())
            assertTrue(review.rows.all { it.keeperKey == "password:c" })
            val recovery = local.applyDeduplication(review, setOf("password:a"), payloads, 20)
            assertTrue(local.getAll().first { it.id == "a" }.isDeleted)
            assertFalse(local.getAll().first { it.id == "b" }.isDeleted)
            assertEquals(2, local.getAll().first { it.id == "c" }.customFields.size)
            val restore = local.previewMaintenanceRecovery(recovery.id, payloads)
            local.applyMaintenanceRecovery(restore, setOf("password:a"), payloads)
            assertFalse(local.getAll().first { it.id == "a" }.isDeleted)
        } finally { local.close() }
    }
    @Test fun recoveryPointFailureAndLockDuringReadPreventDedupMutation() = runBlocking {
        val storage = MemoryVaultStorage(); val local = vault(storage); val payloads = Payloads()
        try {
            local.create(password); local.upsert(VaultEntry("a", "Account", "u", "p")); local.upsert(VaultEntry("b", "Account", "u", "p"))
            val plan = local.previewDeduplication(); val before = storage.bytes!!.copyOf()
            payloads.corrupt = true
            assertFails { local.applyDeduplication(plan, setOf("password:b"), payloads, 1) }
            assertContentEquals(before, storage.bytes)
            payloads.corrupt = false
            val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
            val blocked = object : BackupPayloadStore by payloads {
                override suspend fun read(id: String): ByteArray { entered.complete(Unit); withContext(NonCancellable) { release.await() }; return payloads.read(id) }
            }
            val work = async { runCatching { local.applyDeduplication(plan, setOf("password:b"), blocked, 2) } }
            entered.await(); local.invalidateSessionAccess(); release.complete(Unit)
            assertTrue(work.await().isFailure); assertContentEquals(before, storage.bytes)
        } finally { local.close() }
    }
    @Test fun syncExcludesExternalAndPasskeyBoundProjects() = runBlocking {
        val local = vault(); val other = vault()
        try {
            local.create(password)
            val seed = local.exportEncryptedBackup(); other.restoreEncryptedBackup(seed, password); seed.fill(0)
            local.upsert(VaultEntry("bound", "Passkey project", "u", "p", passkeyBindings = "opaque"))
            local.upsert(VaultEntry("external", "Provider", "u", "p", bitwardenVaultId = 1, bitwardenCipherId = "remote"))
            local.upsert(VaultEntry("safe", "Local", "u", "p"))
            val bytes = local.exportSyncVersion()
            assertEquals(listOf("password:safe"), other.previewSyncVersion(bytes).rows.map { it.key })
            bytes.fill(0)
        } finally { local.close(); other.close() }
    }

    @Test fun allSixLocalItemTypesAndCategoriesMergeWithoutCopyingProviderAccounts() = runBlocking {
        val local = vault(); val remote = vault()
        try {
            local.create(password)
            val seed = local.exportEncryptedBackup(); remote.restoreEncryptedBackup(seed, password); seed.fill(0)
            remote.upsertCategory(VaultCategory("category", "Synthetic category"))
            val items = listOf(
                VaultSecureItem("otp", VaultSecureItemType.AUTHENTICATOR, "OTP", authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP")),
                VaultSecureItem("note", VaultSecureItemType.NOTE, "Note", note = VaultNoteData("Synthetic note")),
                VaultSecureItem("card", VaultSecureItemType.BANK_CARD, "Card", bankCard = VaultBankCardData("4111111111111111", "Fixture", "01", "2030")),
                VaultSecureItem("doc", VaultSecureItemType.DOCUMENT, "Document", document = VaultDocumentData(VaultDocumentType.OTHER, "SYNTHETIC", "Fixture")),
                VaultSecureItem("address", VaultSecureItemType.BILLING_ADDRESS, "Address", billingAddress = VaultBillingAddressData(city = "Fixture")),
                VaultSecureItem("payment", VaultSecureItemType.PAYMENT_ACCOUNT, "Payment", paymentAccount = VaultPaymentAccountData(accountName = "Fixture")),
            ).map { it.copy(categoryId = "category") }
            items.forEach { remote.saveSecureItem(it, 10) }
            remote.saveProviderConnections(com.monicapass.kmp.providers.ProviderConnections(webDav = listOf(
                com.monicapass.kmp.providers.SavedWebDavConnection("remote-connection", "Private connection", com.monicapass.kmp.providers.webdav.WebDavAccount("https://example.invalid", "fixture", "private")))), remote.sessionGeneration, expected = remote.getProviderConnections())
            val bytes = remote.exportSyncVersion(); val review = local.previewSyncVersion(bytes)
            assertEquals(7, review.rows.size)
            assertFails { local.applySyncVersion(bytes, review, setOf("item:note"), Payloads(), 20) }
            local.applySyncVersion(bytes, review, review.rows.mapTo(hashSetOf()) { it.key }, Payloads(), 20)
            assertEquals(remote.getSecureItems(), local.getSecureItems())
            assertEquals(remote.getCategories(), local.getCategories())
            assertTrue(local.getProviderConnections().webDav.isEmpty())
            bytes.fill(0)
        } finally { local.close(); remote.close() }
    }
}
