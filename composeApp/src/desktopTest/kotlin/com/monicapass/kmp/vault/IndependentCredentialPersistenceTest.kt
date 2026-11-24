package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.password.IndependentCredentialSession
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class IndependentCredentialPersistenceTest {
    private class Storage : VaultStorage {
        var bytes: ByteArray? = null
        var writes = 0
        var fail = false
        var failAfterWrite = false
        var failRead = false
        override suspend fun exists() = bytes != null
        override suspend fun read(): ByteArray? {
            check(!failRead) { "injected observation failure" }
            return bytes?.copyOf()
        }
        override suspend fun write(data: ByteArray) {
            if (fail) error("injected storage failure")
            bytes = data.copyOf(); writes++
            if (failAfterWrite) error("injected post-replacement failure")
        }
    }

    @Test fun distinctAttachmentOwnersAndFullAccountScopeCommitOnceAndColdReopen() = runTest {
        val storage = Storage(); val blobs = MemoryAttachmentBlobStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        vault.create("master")
        vault.upsert(VaultEntry("old", "Original", "a", "first", notes = "a-note", email = "a-email",
            passwordHistory = listOf(VaultPasswordHistoryEntry("history", "older", 1)),
            customFields = listOf(VaultCustomField("future", "monica.content.future", "opaque", true))))
        val baseline = vault.getAll()
        var session = IndependentCredentialSession.start(PasswordEntryDraft.fromEntry(baseline.single()), baseline, "a-short", "owner-a")
        val b = session.accounts[1]
        val bytesA = byteArrayOf(1, 3, 5); val bytesB = byteArrayOf(2, 4, 6)
        vault.putAttachmentContent("blob-a", bytesA, "owner-a")
        vault.putAttachmentContent("blob-b", bytesB, b.attachmentOwner)
        session = session.update(session.accounts[0].id) { it.copy(draft = it.draft.copy(attachments = listOf(attachment("blob-a")))) }
            .update(b.id) { it.copy(draft = it.draft.copy(username = "b", password = "second", notes = "b-note", attachments = listOf(attachment("blob-b")))) }
        val drafts = session.saveDrafts()
        val values = drafts.map { (id, draft) -> draft.toEntry(baseline.firstOrNull { it.id == id }, 2) { "new" } }
        val writes = storage.writes
        val owners = values.zip(drafts).associate { (entry, draft) -> entry.id to draft.second.attachmentDraftOwnerId!! }
        vault.savePasswordProject(values, setOf("old"), 2, expectedEntries = baseline, attachmentDraftOwners = owners)
        assertEquals(writes + 1, storage.writes)
        owners.values.forEach { vault.discardSecureItemAttachmentDrafts(it) }
        vault.close()
        val cold = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        assertIs<VaultOpenResult.Success>(cold.unlock("master"))
        val rows = cold.getAll().associateBy { it.username }
        assertEquals(2, rows.size); assertEquals(2, rows.values.map { it.localPasswordProjectIdentity() }.distinct().size)
        assertTrue(rows.values.all { it.passwordGroupId == null })
        assertEquals("a-note", rows.getValue("a").notes); assertEquals("b-note", rows.getValue("b").notes)
        assertEquals("a-email", rows.getValue("a").email); assertTrue(rows.getValue("b").email.isEmpty())
        assertEquals(baseline.single().passwordHistory, rows.getValue("a").passwordHistory)
        assertTrue(rows.getValue("b").passwordHistory.isEmpty()); assertTrue(rows.getValue("b").customFields.isEmpty())
        assertContentEquals(bytesA, cold.readAttachmentContent(rows.getValue("a").attachments.single().id))
        assertContentEquals(bytesB, cold.readAttachmentContent(rows.getValue("b").attachments.single().id))
        cold.close()
    }

    @Test fun wrongOwnerStaleBaselineAndFailedPersistRejectTheEntireIndependentBatch() = runTest {
        val storage = Storage(); val blobs = MemoryAttachmentBlobStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        vault.create("master"); vault.upsert(VaultEntry("a", "Original", "a", "first"))
        val baseline = vault.getAll(); val bytes = storage.bytes!!.copyOf(); val writes = storage.writes
        vault.putAttachmentContent("file", byteArrayOf(9), "owner-b")
        val values = listOf(baseline.single().copy(title = "Edited"), VaultEntry("b", "New", "b", "second", attachments = listOf(attachment("file"))))
        assertFailsWith<IllegalArgumentException> { vault.savePasswordProject(values, setOf("a"), 2, expectedEntries = baseline, attachmentDraftOwners = mapOf("b" to "wrong"), acceptObservedCommit = true) }
        assertEquals(writes, storage.writes); assertContentEquals(bytes, storage.bytes)
        storage.fail = true
        assertFailsWith<IllegalStateException> { vault.savePasswordProject(values, setOf("a"), 2, expectedEntries = baseline, attachmentDraftOwners = mapOf("b" to "owner-b"), acceptObservedCommit = true) }
        assertEquals(baseline, vault.getAll()); assertContentEquals(bytes, storage.bytes)
        storage.fail = false
        vault.setFavorite("a", true, 3)
        val externallyChanged = vault.getAll(); val changedBytes = storage.bytes!!.copyOf()
        assertFailsWith<IllegalArgumentException> { vault.savePasswordProject(values, setOf("a"), 4, expectedEntries = baseline, attachmentDraftOwners = mapOf("b" to "owner-b"), acceptObservedCommit = true) }
        assertEquals(externallyChanged, vault.getAll()); assertContentEquals(changedBytes, storage.bytes)
        vault.close()
    }

    @Test fun stateReservesOneBatchBeforeLaunchingAndDoesNotCreateDuplicates() = runTest {
        val storage = Storage(); val vault = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val state = VaultAppState(vault, this, { 1L })
        state.createVault("master", "master"); advanceUntilIdle()
        val session = IndependentCredentialSession.start(PasswordEntryDraft(title = "Batch", username = "a", password = "first"), emptyList(), "", "owner-a")
        val drafts = session.saveDrafts(); val writes = storage.writes
        state.isAddDialogOpen = true
        state.saveIndependentPasswordCredentials(drafts, emptyList())
        state.saveIndependentPasswordCredentials(drafts, emptyList())
        assertTrue(state.editorSaveBusy)
        advanceUntilIdle()
        assertEquals(writes + 1, storage.writes); assertEquals(2, state.entries.size)
        assertFalse(state.editorSaveBusy); assertFalse(state.isAddDialogOpen)
        vault.close()
    }

    @Test fun stateRejectsAdditionalExistingRecordsAndSharedProjectIdentityWithoutWriting() = runTest {
        val storage = Storage(); val vault = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val state = VaultAppState(vault, this, { 1L })
        state.createVault("master", "master"); advanceUntilIdle()
        state.isAddDialogOpen = true
        val bytes = storage.bytes!!.copyOf()
        val draft = PasswordEntryDraft(title = "bad", attachmentDraftOwnerId = "owner", passwordGroupId = "shared")
        state.saveIndependentPasswordCredentials(listOf(null to draft), emptyList()); advanceUntilIdle()
        assertTrue(state.entries.isEmpty()); assertContentEquals(bytes, storage.bytes)
        state.saveIndependentPasswordCredentials(listOf("a" to draft, "b" to draft.copy(attachmentDraftOwnerId = "second")),
            listOf(VaultEntry("a", "A", "", ""), VaultEntry("b", "B", "", "")))
        advanceUntilIdle(); assertContentEquals(bytes, storage.bytes)
        vault.close()
    }

    @Test fun observedPostReplacementFailureClosesIndependentEditorAndLateRetryCannotDuplicateColdRows() = runTest {
        val storage = Storage(); val blobs = MemoryAttachmentBlobStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        val state = VaultAppState(vault, this, { 10L })
        state.createVault("master", "master"); advanceUntilIdle()
        var session = IndependentCredentialSession.start(PasswordEntryDraft(title = "Batch", username = "a", password = "first"), emptyList(), "", "owner-a")
        val b = session.accounts[1]
        vault.putAttachmentContent("owned", byteArrayOf(4, 8, 12), b.attachmentOwner)
        session = session.update(b.id) { it.copy(draft = it.draft.copy(username = "b", password = "second", attachments = listOf(attachment("owned")))) }
        val drafts = session.saveDrafts(); val writes = storage.writes
        state.isAddDialogOpen = true
        storage.failAfterWrite = true
        state.saveIndependentPasswordCredentials(drafts, emptyList())
        state.saveIndependentPasswordCredentials(drafts, emptyList())
        advanceUntilIdle()
        assertFalse(state.isAddDialogOpen, "Observed entire commit must remove the retryable editor")
        assertFalse(state.editorSaveBusy); assertNull(state.operationError)
        assertEquals(2, state.entries.size); assertEquals(writes + 1, storage.writes)
        val ids = state.entries.map { it.id }.toSet(); val committedBytes = storage.bytes!!.copyOf()
        // A queued callback from the disposed editor cannot start a second null-ID batch.
        state.saveIndependentPasswordCredentials(drafts, emptyList()); advanceUntilIdle()
        assertEquals(writes + 1, storage.writes); assertContentEquals(committedBytes, storage.bytes)
        drafts.forEach { vault.discardSecureItemAttachmentDrafts(it.second.attachmentDraftOwnerId!!) }
        val cold = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        assertIs<VaultOpenResult.Success>(cold.unlock("master"))
        val rows = cold.getAll()
        assertEquals(ids, rows.map { it.id }.toSet()); assertEquals(setOf("a", "b"), rows.map { it.username }.toSet())
        assertContentEquals(byteArrayOf(4, 8, 12), cold.readAttachmentContent(rows.single { it.username == "b" }.attachments.single().id))
        // Replaying already-created IDs never performs another write or creates replacements.
        assertFailsWith<IllegalArgumentException> { vault.savePasswordProject(rows, emptySet(), 10, expectedEntries = emptyList(), acceptObservedCommit = true) }
        assertEquals(writes + 1, storage.writes); assertContentEquals(committedBytes, storage.bytes)
        cold.close(); vault.close()
    }

    @Test fun preReplacementFailureKeepsIndependentDraftAndExplicitRetryCreatesOneColdBatch() = runTest {
        val storage = Storage(); val vault = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val state = VaultAppState(vault, this, { 10L })
        state.createVault("master", "master"); advanceUntilIdle()
        val drafts = IndependentCredentialSession.start(PasswordEntryDraft(title = "Retry batch", username = "a", password = "first"), emptyList(), "", "owner-a").saveDrafts()
        val original = storage.bytes!!.copyOf(); val writes = storage.writes
        state.isAddDialogOpen = true; storage.fail = true
        state.saveIndependentPasswordCredentials(drafts, emptyList()); advanceUntilIdle()
        assertTrue(state.isAddDialogOpen); assertNotNull(state.operationError)
        assertTrue(state.entries.isEmpty()); assertContentEquals(original, storage.bytes)
        storage.fail = false
        state.saveIndependentPasswordCredentials(drafts, emptyList())
        state.saveIndependentPasswordCredentials(drafts, emptyList()); advanceUntilIdle()
        assertFalse(state.isAddDialogOpen); assertNull(state.operationError); assertEquals(writes + 1, storage.writes)
        val cold = SecureVaultService(storage, JvmVaultCrypto(10_000))
        assertIs<VaultOpenResult.Success>(cold.unlock("master")); assertEquals(2, cold.getAll().size)
        assertEquals(state.entries, cold.getAll())
        cold.close(); vault.close()
    }

    @Test fun unreadablePostReplacementStateLocksInsteadOfLeavingANewBatchRetryable() = runTest {
        val storage = Storage(); val vault = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val state = VaultAppState(vault, this, { 10L })
        state.createVault("master", "master"); advanceUntilIdle()
        val drafts = IndependentCredentialSession.start(PasswordEntryDraft(title = "Uncertain batch", username = "a", password = "first"), emptyList(), "", "owner-a").saveDrafts()
        state.isAddDialogOpen = true
        val writes = storage.writes
        storage.failAfterWrite = true; storage.failRead = true
        state.saveIndependentPasswordCredentials(drafts, emptyList()); advanceUntilIdle()
        assertFalse(state.isUnlocked); assertFalse(vault.isUnlocked); assertFalse(state.isAddDialogOpen)
        state.saveIndependentPasswordCredentials(drafts, emptyList()); advanceUntilIdle()
        assertEquals(writes + 1, storage.writes)
        storage.failRead = false
        val cold = SecureVaultService(storage, JvmVaultCrypto(10_000))
        assertIs<VaultOpenResult.Success>(cold.unlock("master")); assertEquals(2, cold.getAll().size)
        cold.close(); vault.close()
    }

    @Test fun ordinaryProjectSaveKeepsItsOriginalPostReplacementFailureContract() = runTest {
        val storage = Storage(); val vault = SecureVaultService(storage, JvmVaultCrypto(10_000))
        vault.create("master"); storage.failAfterWrite = true
        assertFailsWith<IllegalStateException> {
            vault.savePasswordProject(listOf(VaultEntry("ordinary", "Ordinary", "a", "secret")), emptySet(), 10)
        }
        assertEquals(listOf("ordinary"), vault.getAll().map { it.id })
        vault.close()
    }

    private fun attachment(id: String) = VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, "$id.txt", sizeBytes = 3, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
}
