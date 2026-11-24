package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.platform.PhotoImportProcessorTest
import com.monicapass.kmp.platform.PhotoCaptureGateway
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.Json
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class PhotoImportStateTest {
    @Test fun selectionDoesNotWriteUntilConfirmationAndBackOnlySurvivesColdUnlock() = runTest {
        val fixture = fixture(this)
        try {
            val before = fixture.storage.read()!!.copyOf()
            val selection = assertNotNull(fixture.state.preparePhotoImportSelection("card"))
            assertEquals(0, fixture.blobs.writes)
            assertContentEquals(before, fixture.storage.read())
            val back = assertNotNull(fixture.state.confirmPhotoImport(selection, 80, role = VaultAttachment.PHOTO_BACK))
            assertNull(fixture.state.confirmPhotoImport(selection, 80, role = VaultAttachment.PHOTO_BACK))
            assertEquals(1, fixture.blobs.writes)
            fixture.vault.saveSecureItem(card(listOf(back)), 2)
            fixture.vault.lock(); fixture.vault.unlock(MASTER)
            val attachments = fixture.vault.getSecureItems().single().attachments
            assertNull(attachments.walletPhoto(VaultAttachment.PHOTO_FRONT))
            assertEquals(back.id, attachments.walletPhoto(VaultAttachment.PHOTO_BACK)?.id)
            assertEquals(0xff, fixture.vault.readAttachmentContent(back.id)[0].toInt() and 0xff)
        } finally { fixture.vault.close() }
    }

    @Test fun replacementCancelKeepsCommittedBlobAndFailedParentSaveCanRetry() = runTest {
        val f = fixture(this)
        try {
            val first = assertNotNull(f.state.confirmPhotoImport(assertNotNull(f.state.preparePhotoImportSelection("card")), 80, role = VaultAttachment.PHOTO_FRONT))
            f.vault.saveSecureItem(card(listOf(first)), 1)
            val replacement = assertNotNull(f.state.confirmPhotoImport(assertNotNull(f.state.preparePhotoImportSelection("card")), 90, role = VaultAttachment.PHOTO_FRONT))
            f.vault.discardSecureItemAttachmentDrafts("card")
            assertNotNull(f.blobs.read(first.id)); assertNull(f.blobs.read(replacement.id))
            assertEquals(first.id, f.vault.getSecureItems().single().attachments.single().id)
            val retry = assertNotNull(f.state.confirmPhotoImport(assertNotNull(f.state.preparePhotoImportSelection("card")), 100, role = VaultAttachment.PHOTO_BACK))
            f.storage.fail = true
            assertFailsWith<IllegalStateException> { f.vault.saveSecureItem(card(listOf(first, retry)), 2) }
            assertNotNull(f.blobs.read(first.id)); assertNotNull(f.blobs.read(retry.id))
            f.storage.fail = false
            f.vault.saveSecureItem(card(listOf(first, retry)), 3)
            f.vault.lock(); f.vault.unlock(MASTER)
            assertEquals(listOf(first, retry), f.vault.getSecureItems().single().attachments)
        } finally { f.vault.close() }
    }

    @Test fun stalePickerAndConfirmationAfterLockAndUnlockCannotWrite() = runTest {
        val f = fixture(this)
        try {
            val selection = assertNotNull(f.state.preparePhotoImportSelection("card"))
            val gate = CompletableDeferred<ExchangeFile?>(); f.gateway.gate = gate
            val pending = async { f.state.preparePhotoImportSelection("card") }
            runCurrent()
            f.state.lock(); advanceUntilIdle(); f.state.unlock(MASTER); advanceUntilIdle()
            gate.complete(ExchangeFile("late.png", PhotoImportProcessorTest.fixture()))
            assertNull(pending.await())
            assertNull(f.state.confirmPhotoImport(selection, 80))
            assertEquals(0, f.blobs.writes)
            assertTrue(f.vault.getSecureItems().isEmpty())
        } finally { f.vault.close() }
    }

    @Test fun roleSerializationIsBackwardCompatibleAndUnknownAndUnassignedImagesArePreserved() {
        val original = VaultAttachment("old", "LOCAL", "old.png", "image/png", 1, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        val legacy = Json.encodeToString(VaultAttachment.serializer(), original)
        assertFalse(legacy.contains("walletPhotoRole"))
        assertNull(Json.decodeFromString(VaultAttachment.serializer(), legacy).walletPhotoRole)
        val unknown = original.copy(id = "unknown", walletPhotoRole = "FUTURE_ROLE")
        val back = original.copy(id = "back", mimeType = "image/jpeg", walletPhotoRole = VaultAttachment.PHOTO_BACK)
        val result = listOf(original, unknown).replaceWalletPhoto(VaultAttachment.PHOTO_BACK, back)
        val serializer = kotlinx.serialization.builtins.ListSerializer(VaultAttachment.serializer())
        assertEquals(listOf(original, unknown, back), Json.decodeFromString(serializer, Json.encodeToString(serializer, result)))
        assertNull(result.walletPhoto(VaultAttachment.PHOTO_FRONT))
    }

    @Test fun draftOwnerCannotBeChangedAndUnconfirmedNotePhotoDoesNotEnterPersistentDraft() = runTest {
        val f = fixture(this)
        try {
            assertNotNull(f.state.preparePhotoImportSelection("note"))
            f.vault.saveNoteDraft(VaultNoteDraft("note", VaultSecureItem("note", VaultSecureItemType.NOTE, "Note", note = VaultNoteData("body"))))
            assertTrue(f.vault.getNoteDrafts().single().item.attachments.isEmpty()); assertEquals(0, f.blobs.writes)
            val photo = assertNotNull(f.state.confirmPhotoImport(assertNotNull(f.state.preparePhotoImportSelection("note")), 80))
            assertFailsWith<IllegalArgumentException> { f.vault.saveSecureItem(card(listOf(photo)), 2) }
            f.vault.saveNoteDraft(VaultNoteDraft("note", VaultSecureItem("note", VaultSecureItemType.NOTE, "Note", note = VaultNoteData("body"), attachments = listOf(photo))))
            f.vault.lock(); f.vault.unlock(MASTER)
            assertEquals(photo, f.vault.getNoteDrafts().single().item.attachments.single())
            assertNotNull(f.vault.readSecureItemDraftAttachment("note", photo.id))
        } finally { f.vault.close() }
    }

    @Test fun cameraCancelAndLateResultCannotWriteButFreshCaptureCanBeConfirmed() = runTest {
        val f = fixture(this)
        try {
            f.camera.result = null
            assertNull(f.state.preparePhotoImportSelection("card", camera = true))
            val gate = CompletableDeferred<ExchangeFile?>(); f.camera.gate = gate
            val pending = async { f.state.preparePhotoImportSelection("card", camera = true) }
            runCurrent(); f.state.lock(); advanceUntilIdle(); f.state.unlock(MASTER); advanceUntilIdle()
            gate.complete(ExchangeFile("late.jpg", PhotoImportProcessorTest.fixture()))
            assertNull(pending.await()); assertEquals(0, f.blobs.writes)
            f.camera.gate = null; f.camera.result = ExchangeFile("capture.jpg", PhotoImportProcessorTest.fixture())
            val selection = assertNotNull(f.state.preparePhotoImportSelection("card", camera = true))
            assertEquals(0, f.blobs.writes)
            assertNotNull(f.state.confirmPhotoImport(selection, 80, role = VaultAttachment.PHOTO_BACK))
            assertEquals(1, f.blobs.writes)
        } finally { f.vault.close() }
    }

    private suspend fun fixture(scope: TestScope): Fixture {
        val storage = RecordingStorage(); val blobs = RecordingBlobs(); val gateway = Gallery(); val camera = Camera()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        val state = VaultAppState(vault, scope, { 1 }, fileGateway = gateway, photoCaptureGateway = camera)
        state.createVault(MASTER, MASTER); scope.advanceUntilIdle()
        return Fixture(state, vault, storage, blobs, gateway, camera)
    }
    private data class Fixture(val state: VaultAppState, val vault: SecureVaultService, val storage: RecordingStorage, val blobs: RecordingBlobs, val gateway: Gallery, val camera: Camera)
    private class Gallery : ExchangeFileGateway {
        var gate: CompletableDeferred<ExchangeFile?>? = null
        override suspend fun open(types: List<ExchangeFileType>) = gate?.await() ?: ExchangeFile("synthetic.png", PhotoImportProcessorTest.fixture())
        override suspend fun save(request: ExchangeSaveRequest): String? = null
    }
    private class Camera : PhotoCaptureGateway {
        override val isAvailable = true
        var gate: CompletableDeferred<ExchangeFile?>? = null
        var result: ExchangeFile? = null
        override suspend fun capture(): ExchangeFile? = if (gate != null) gate!!.await() else result
    }
    private class RecordingStorage : VaultStorage {
        var fail = false; var bytes: ByteArray? = null
        override suspend fun exists() = bytes != null
        override suspend fun read() = bytes?.copyOf()
        override suspend fun write(data: ByteArray) { if (fail) error("Synthetic disk failure"); bytes = data.copyOf() }
    }
    private class RecordingBlobs : AttachmentBlobStorage {
        val delegate = MemoryAttachmentBlobStorage(); var writes = 0
        override suspend fun write(attachmentId: String, data: ByteArray): String { writes++; return delegate.write(attachmentId, data) }
        override suspend fun read(attachmentId: String) = delegate.read(attachmentId)
        override suspend fun delete(attachmentId: String) = delegate.delete(attachmentId)
    }
    private fun card(attachments: List<VaultAttachment>) = VaultSecureItem("card", VaultSecureItemType.BANK_CARD, "Card", bankCard = VaultBankCardData("4111", "Name", "12", "2030"), attachments = attachments)
    private companion object { const val MASTER = "Photo-Import-Synthetic!" }
}
