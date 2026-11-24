package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class ArchitectureMigrationPersistenceTest {
    private class RecordingStorage : VaultStorage {
        var bytes: ByteArray? = null
        var writes = 0
        var fail = false
        var failAfterWrite = false
        override suspend fun exists() = bytes != null
        override suspend fun read() = bytes?.copyOf()
        override suspend fun write(data: ByteArray) {
            if (fail) error("injected disk failure")
            writes++
            bytes = data.copyOf()
            if (failAfterWrite) error("injected post-replacement failure")
        }
    }

    @Test fun projectSaveIsOneCommitPreservesEmptyFieldsAndSoftDeletesRemovedMembers() = runTest {
        val storage = RecordingStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000))
        vault.create("test-password")
        val rows = listOf(VaultEntry("a", "Project", "a", "secret", passwordGroupId = "p",
            customFields = listOf(VaultCustomField("empty", "Optional field", "", true))),
            VaultEntry("b", "Project", "b", "secret-b", passwordGroupId = "p"))
        rows.forEach { vault.upsert(it) }
        val before = vault.getAll()
        val writes = storage.writes
        vault.savePasswordProject(listOf(before[0].copy(username = "edited")), setOf("a"), 42, setOf("b"), before)
        assertEquals(writes + 1, storage.writes)
        vault.lock()
        vault.unlock("test-password")
        val result = vault.getAll().associateBy { it.id }
        assertEquals("edited", result.getValue("a").username)
        assertEquals(rows[0].customFields, result.getValue("a").customFields)
        assertTrue(result.getValue("b").isDeleted)
        assertEquals("secret-b", result.getValue("b").password)
    }

    @Test fun staleProjectAndFailedCommitCannotPublishPartialChanges() = runTest {
        val storage = RecordingStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000))
        vault.create("test-password")
        vault.upsert(VaultEntry("a", "Original", "a", "secret", passwordGroupId = "p"))
        val baseline = vault.getAll()
        vault.setFavorite("a", true, 0)
        val changed = vault.getAll()
        assertFailsWith<IllegalArgumentException> {
            vault.savePasswordProject(listOf(baseline.single().copy(title = "stale")), setOf("a"), 1, expectedEntries = baseline)
        }
        assertEquals(changed, vault.getAll())
        storage.fail = true
        assertFailsWith<IllegalStateException> {
            vault.savePasswordProject(listOf(changed.single().copy(title = "failed"), VaultEntry("b", "New", "b", "secret")), setOf("a"), 2, expectedEntries = changed)
        }
        assertEquals(changed, vault.getAll())
        storage.fail = false
        vault.lock(); vault.unlock("test-password")
        assertEquals(changed, vault.getAll())
    }

    @Test fun cancelledDraftRemovesOnlyItsOwnBlobAndCommittedDraftSurvivesCancellationAndLock() = runTest {
        val storage = RecordingStorage()
        val blobs = MemoryAttachmentBlobStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        vault.create("test-password")
        vault.putAttachmentContent("draft-discard", byteArrayOf(1, 2), "note")
        assertTrue(vault.getSecureItems().isEmpty())
        assertNotNull(blobs.read("draft-discard"))
        vault.discardSecureItemAttachmentDrafts("note")
        assertNull(blobs.read("draft-discard"))
        val blob = vault.putAttachmentContent("draft-save", byteArrayOf(3, 4), "note")
        val item = VaultSecureItem("note", VaultSecureItemType.NOTE, "Note", note = VaultNoteData(content = "body"),
            attachments = listOf(VaultAttachment("draft-save", VaultAttachment.SOURCE_LOCAL, "a.txt", sizeBytes = blob.plaintextSize, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)))
        vault.saveSecureItem(item, 1)
        vault.discardSecureItemAttachmentDrafts("note")
        vault.lock(); vault.unlock("test-password")
        assertContentEquals(byteArrayOf(3, 4), vault.readAttachmentContent("draft-save"))
        assertEquals(1, vault.getSecureItems().size)
    }

    @Test fun failedSaveAndStaleDeletionRetainDataAndAttachmentContent() = runTest {
        val storage = RecordingStorage()
        val blobs = MemoryAttachmentBlobStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        vault.create("test-password")
        val generation = vault.sessionGeneration
        vault.putAttachmentContent("draft", byteArrayOf(5), "note")
        val item = VaultSecureItem("note", VaultSecureItemType.NOTE, "Note", note = VaultNoteData(content = "body"),
            attachments = listOf(VaultAttachment("draft", VaultAttachment.SOURCE_LOCAL, "a.txt", sizeBytes = 1, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)))
        storage.fail = true
        assertFailsWith<IllegalStateException> { vault.saveSecureItem(item, 1) }
        vault.discardSecureItemAttachmentDrafts("note")
        assertNotNull(blobs.read("draft"))
        storage.fail = false
        vault.saveSecureItem(item, 2)
        vault.lock(); vault.unlock("test-password")
        assertFailsWith<VaultLockedException> { vault.softDeleteSecureItemsVerified(setOf("note"), generation, 3) }
        assertFalse(vault.getSecureItems().single().isDeleted)
        assertContentEquals(byteArrayOf(5), vault.readAttachmentContent("draft"))
    }

    @Test fun commonPasswordTemplatesRemainEncryptedAndSurviveReopen() = runTest {
        val storage = RecordingStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000))
        vault.create("test-password")
        val template = VaultCommonAccountTemplate("p", "PASSWORD", "sensitive-template-value")
        vault.saveCommonAccountTemplate(template)
        assertFalse(storage.bytes!!.decodeToString().contains(template.content))
        vault.lock(); vault.unlock("test-password")
        assertEquals(listOf(template), vault.getCommonAccountTemplates())
    }
    @Test fun masterPasswordChangeRewrapsSameKeyAndKeepsEntriesAndBlobs() = runTest {
        val storage = RecordingStorage()
        val blobs = MemoryAttachmentBlobStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        assertIs<VaultCreateResult.Success>(vault.create("old"))
        vault.upsert(VaultEntry("a", "Account", "name", "secret"))
        vault.putAttachmentContent("file", byteArrayOf(1, 3, 5))
        val before = storage.bytes!!.copyOf()
        val blobBefore = blobs.read("file")!!
        assertFailsWith<IllegalArgumentException> { vault.changeMasterPassword("wrong", "new") }
        assertContentEquals(before, storage.bytes)
        vault.changeMasterPassword("old", "new")
        assertContentEquals(blobBefore, blobs.read("file"))
        vault.lock()
        assertIs<VaultOpenResult.InvalidCredentials>(vault.unlock("old"))
        assertIs<VaultOpenResult.Success>(vault.unlock("new"))
        assertEquals("secret", vault.getAll().single().password)
        assertContentEquals(byteArrayOf(1, 3, 5), vault.readAttachmentContent("file"))
    }

    @Test fun postCommitPasswordChangeCannotBeOverwrittenWithOldWrapperByNextSave() = runTest {
        val storage = RecordingStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000))
        vault.create("old")
        storage.failAfterWrite = true
        assertFailsWith<IllegalStateException> { vault.changeMasterPassword("old", "new") }
        storage.failAfterWrite = false
        vault.upsert(VaultEntry("a", "Account", "user", "secret"))
        vault.lock()
        assertIs<VaultOpenResult.InvalidCredentials>(vault.unlock("old"))
        assertIs<VaultOpenResult.Success>(vault.unlock("new"))
        assertEquals("a", vault.getAll().single().id)
    }

    @Test fun legacyReplicaProjectRemovalAndAttachmentDraftOwnershipAreAtomic() = runTest {
        val storage = RecordingStorage()
        val blobs = MemoryAttachmentBlobStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        vault.create("test-password")
        val group = "70000000-0000-0000-0000-000000000001"
        vault.upsert(VaultEntry("a", "Project", "a", "secret", replicaGroupId = group))
        vault.upsert(VaultEntry("b", "Project", "b", "secret-b", replicaGroupId = group))
        val before = vault.getAll()
        vault.putAttachmentContent("file", byteArrayOf(7), "editor-owner")
        val attachment = VaultAttachment("file", VaultAttachment.SOURCE_LOCAL, "file.txt", sizeBytes = 1, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        val edited = before.first { it.id == "a" }.copy(passwordGroupId = group, attachments = listOf(attachment))
        assertFailsWith<IllegalArgumentException> {
            vault.savePasswordProject(listOf(edited), setOf("a"), 1, setOf("b"), before, mapOf("a" to "other-owner"))
        }
        assertEquals(before, vault.getAll())
        vault.savePasswordProject(listOf(edited), setOf("a"), 1, setOf("b"), before, mapOf("a" to "editor-owner"))
        vault.discardSecureItemAttachmentDrafts("editor-owner")
        vault.lock(); vault.unlock("test-password")
        assertContentEquals(byteArrayOf(7), vault.readAttachmentContent("file"))
        assertTrue(vault.getAll().first { it.id == "b" }.isDeleted)
    }

    @Test fun filteredReorderKeepsHiddenItemsBetweenSameSlotsWhenOriginalOrdersCollide() = runTest {
        val vault = SecureVaultService(RecordingStorage(), JvmVaultCrypto(10_000))
        vault.create("test-password")
        listOf("a", "hidden", "b").forEachIndexed { index, id ->
            vault.saveSecureItem(VaultSecureItem(id, VaultSecureItemType.NOTE, id,
                note = VaultNoteData(content = id), sortOrder = 0, createdAtEpochMillis = index.toLong()), 0)
        }
        vault.updateSecureItemSortOrders(listOf("b", "a"), 1)
        assertEquals(listOf("b", "hidden", "a"), vault.getSecureItems().sortedBy { it.sortOrder }.map { it.id })
        assertEquals(3, vault.getSecureItems().map { it.sortOrder }.distinct().size)
    }

    @Test fun draftCheckpointOnLockPreservesLastEditWithoutPublishingANote() = runTest {
        val storage = RecordingStorage()
        val blobs = MemoryAttachmentBlobStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        vault.create("old")
        val previous = vault.sessionGeneration
        vault.putAttachmentContent("draft-image", byteArrayOf(8), "note")
        val item = VaultSecureItem("note", VaultSecureItemType.NOTE, "", note = VaultNoteData(content = "last keystroke"),
            attachments = listOf(VaultAttachment("draft-image", VaultAttachment.SOURCE_LOCAL, "a.png", sizeBytes = 1, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)))
        val draft = VaultNoteDraft("new-note", item)
        vault.invalidateSessionAccess()
        assertFalse(vault.isUnlocked)
        vault.clearRevokedSession(listOf(draft), previous)
        assertIs<VaultOpenResult.Success>(vault.unlock("old"))
        assertTrue(vault.getSecureItems().isEmpty())
        assertEquals(draft, vault.getNoteDrafts().single())
        assertContentEquals(byteArrayOf(8), vault.readSecureItemDraftAttachment("note", "draft-image"))
        vault.saveSecureItem(item.copy(title = "Published", attachments = emptyList()), 2)
        assertTrue(vault.getNoteDrafts().isEmpty())
        assertNull(blobs.read("draft-image"))
    }

    @Test fun emptyDraftIsNotRestoredAndOldCheckpointCannotOverwriteNewSession() = runTest {
        val vault = SecureVaultService(RecordingStorage(), JvmVaultCrypto(10_000))
        vault.create("old")
        val empty = VaultNoteDraft("new-note", VaultSecureItem("a", VaultSecureItemType.NOTE, "", note = VaultNoteData("")))
        vault.saveNoteDraft(empty)
        assertTrue(vault.getNoteDrafts().isEmpty())
        val generation = vault.sessionGeneration
        vault.lock(); vault.unlock("old")
        vault.clearRevokedSession(listOf(empty.copy(item = empty.item.copy(title = "late"))), generation)
        assertTrue(vault.isUnlocked)
        assertTrue(vault.getNoteDrafts().isEmpty())
    }

    @Test fun passwordDeletionRejectsVerificationFromAnEarlierUnlock() = runTest {
        val vault = SecureVaultService(RecordingStorage(), JvmVaultCrypto(10_000))
        vault.create("old")
        vault.upsert(VaultEntry("a", "Account", "user", "secret"))
        val generation = vault.sessionGeneration
        vault.lock(); vault.unlock("old")
        assertFailsWith<VaultLockedException> { vault.softDeletePasswordEntriesVerified(setOf("a"), generation, 1) }
        assertFalse(vault.getAll().single().isDeleted)
    }

}
