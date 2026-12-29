package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.platform.PhotoImportProcessorTest
import com.monicapass.kmp.platform.PhotoCaptureGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.desktop.DesktopCommandHost
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.secondary.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class PhotoImportInteractionTest {
    @Test fun backOnlyGalleryImportRequiresConfirmationAndColdSaveRetainsItsRoleAndLegacyImage() = withPage { f ->
        openPhotos(f.state)
        onNodeWithTag("photo_gallery_back").performScrollTo().performClick()
        awaitTag("photo_crop")
        assertEquals(1, f.blobs.writes.get())
        onNodeWithTag("photo_crop_skip").performClick()
        awaitTag("photo_import_dialog")
        onNodeWithTag("photo_quality_label").assertTextEquals("Compression quality: 80%")
        onNodeWithTag("photo_quality").performSemanticsAction(SemanticsActions.SetProgress) { it(95f) }
        onNodeWithTag("photo_quality_label").assertTextEquals("Compression quality: 95%")
        assertEquals(1, f.blobs.writes.get())
        confirmPhoto()
        awaitTag("photo_remove_back")
        onNodeWithTag("photo_remove_front").assertDoesNotExist()
        childBack()
        onNodeWithContentDescription("Save").performClick()
        waitUntil(timeoutMillis = 15_000) { !f.state.isSecondaryEditorOpen && !f.state.editorSaveBusy }
        val stored = f.cold().first.single()
        assertEquals(2, stored.attachments.size)
        assertEquals("legacy", stored.attachments.first().id)
        assertNull(stored.attachments.first().walletPhotoRole)
        assertNotNull(stored.attachments.walletPhoto(VaultAttachment.PHOTO_BACK))
        assertNull(stored.attachments.walletPhoto(VaultAttachment.PHOTO_FRONT))
    }

    @Test fun cropQualityBackAndCancellationDoNotCreateAnAttachment() = withPage { f ->
        openPhotos(f.state)
        onNodeWithTag("photo_gallery_front").performScrollTo().performClick()
        awaitTag("photo_crop")
        onNodeWithTag("photo_crop_apply").performClick()
        awaitTag("photo_import_dialog")
        onNodeWithTag("photo_import_cancel").performClick()
        awaitTag("photo_crop")
        onNodeWithTag("photo_import_dialog").assertDoesNotExist()
        onNode(hasContentDescription("Cancel") and hasAnyAncestor(isDialog())).performClick()
        waitUntil { onAllNodesWithTag("photo_crop").fetchSemanticsNodes().isEmpty() }
        assertEquals(1, f.blobs.writes.get())
        onNodeWithTag("photo_remove_front").assertDoesNotExist()
        assertEquals(listOf("legacy"), f.cold().first.single().attachments.map { it.id })
    }

    @Test fun parentCancelKeepsOriginalPhotoAndFailedSaveRetriesWithoutLosingBlob() = withPage(front = true) { f ->
        val original = f.cold().first.single().attachments.single()
        openPhotos(f.state)
        importTo("front")
        childBack()
        onNodeWithContentDescription("Back").performClick()
        waitUntil { !f.state.isSecondaryEditorOpen }
        assertEquals(original, f.cold().first.single().attachments.single())
        assertNotNull(runBlocking { f.blobs.read(original.id) })
        openPhotos(f.state)
        importTo("back")
        childBack()
        runOnIdle { f.storage.fail = true }
        onNodeWithContentDescription("Save").performClick()
        waitUntil(timeoutMillis = 15_000) { !f.state.editorSaveBusy && f.state.operationError != null }
        assertTrue(f.state.isSecondaryEditorOpen)
        assertEquals(listOf(original), f.cold().first.single().attachments)
        runOnIdle { f.storage.fail = false }
        onNodeWithContentDescription("Save").performClick()
        waitUntil(timeoutMillis = 15_000) { !f.state.isSecondaryEditorOpen }
        assertEquals(2, f.cold().first.single().attachments.size)
    }

    @Test fun malformedGallerySelectionShowsFailureAndRetainsExistingPhotos() = withPage { f ->
        f.gallery.bytes = "synthetic invalid image".encodeToByteArray()
        openPhotos(f.state)
        onNodeWithTag("photo_gallery_front").performScrollTo().performClick()
        awaitTag("photo_open_error")
        onNodeWithTag("photo_import_dialog").assertDoesNotExist()
        onNodeWithTag("photo_crop").assertDoesNotExist()
        assertEquals(1, f.blobs.writes.get())
        assertEquals(listOf("legacy"), f.cold().first.single().attachments.map { it.id })
    }

    @Test fun noteConfirmationPreservesInsertionCursorAndBackKeepsIndependentDraft() = withPage(note = true) { f ->
        runOnIdle { f.state.openSecondaryEditor("item") }
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasText("ABCD") and hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasText("ABCD") and hasSetTextAction()).performTextInputSelection(TextRange(2))
        openNotePhotoImport()
        awaitTag("photo_source_gallery")
        onNodeWithTag("photo_source_camera").assertDoesNotExist()
        onNodeWithTag("photo_source_gallery").performClick()
        awaitTag("photo_import_dialog")
        onNodeWithTag("photo_crop").assertDoesNotExist()
        assertEquals(0, f.blobs.writes.get())
        onNodeWithTag("photo_import_cancel").performClick()
        assertEquals(0, f.blobs.writes.get())
        openNotePhotoImport()
        awaitTag("photo_source_gallery"); onNodeWithTag("photo_source_gallery").performClick()
        confirmPhoto()
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasSetTextAction() and hasText("monica-image://", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        // In the compact desktop layout the attachment tool is still modal after the photo dialog closes.
        // Close that tool explicitly before using the note workspace's Back action.
        onNodeWithTag("note_tools_panel").assertIsDisplayed()
        onNodeWithTag("desktop-modal-close").assertIsEnabled().performClick()
        onNodeWithTag("note_tools_panel").assertDoesNotExist()
        onNodeWithContentDescription("Back to notes").assertIsDisplayed().assertIsEnabled().performMouseInput { click() }
        waitUntil(conditionDescription = "leave the note after saving its photo draft", timeoutMillis = 15_000) {
            onAllNodesWithTag("desktop_note_workspace").fetchSemanticsNodes().isEmpty() || f.state.operationError != null
        }
        assertFalse(f.state.isSecondaryEditorOpen, "Back must finish persisting the note draft: ${f.state.operationError}")
        val cold = f.cold()
        assertEquals("ABCD", cold.first.single().note?.content)
        assertTrue(cold.first.single().attachments.isEmpty())
        val draft = cold.second.single().item
        val photo = draft.attachments.single()
        val text = draft.note!!.content
        assertTrue(text.indexOf("AB") < text.indexOf("monica-image://${photo.id}"))
        assertTrue(text.indexOf("monica-image://${photo.id}") < text.indexOf("CD"))
        assertNull(photo.walletPhotoRole)
    }

    @Test fun largeFontConfirmationScrollsAndLockRemovesUnconfirmedSelection() = withPage(fontScale = 1.5f) { f ->
        openPhotos(f.state)
        onNodeWithTag("photo_gallery_back").performScrollTo().assertIsDisplayed().performClick()
        awaitTag("photo_crop")
        onNodeWithTag("photo_crop_skip").performClick()
        awaitTag("photo_import_dialog")
        onNodeWithTag("photo_quality").performScrollTo().assertIsDisplayed()
        onNodeWithTag("photo_import_confirm").assertIsDisplayed()
        onNodeWithTag("photo_import_dialog").capturePageDesign("photo-import-large-text")
        runOnIdle { f.state.lock() }
        waitUntil { !f.state.isUnlocked }
        waitForIdle()
        onNodeWithTag("photo_import_dialog").assertDoesNotExist()
        assertEquals(1, f.blobs.writes.get())
    }

    @Test fun cameraCancellationLeavesBothSlotsAndSuccessStillRequiresConfirmation() = withPage(cameraAvailable = true) { f ->
        openPhotos(f.state)
        f.camera.cancel = true
        onNodeWithTag("photo_camera_back").performScrollTo().performClick()
        waitUntil { f.camera.calls == 1 }
        waitForIdle()
        onNodeWithTag("photo_crop").assertDoesNotExist()
        assertEquals(1, f.blobs.writes.get())
        f.camera.cancel = false
        onNodeWithTag("photo_camera_back").performScrollTo().performClick()
        awaitTag("photo_crop"); onNodeWithTag("photo_crop_skip").performClick(); awaitTag("photo_import_dialog")
        assertEquals(1, f.blobs.writes.get())
        confirmPhoto(); awaitTag("photo_remove_back")
        assertEquals(2, f.blobs.writes.get()); assertEquals(2, f.camera.calls)
    }

    @Test fun noteCameraUsesSourceDialogAndQualityWithoutWalletCrop() = withPage(note = true, cameraAvailable = true) { f ->
        runOnIdle { f.state.openSecondaryEditor("item") }
        awaitTag("note_editor_source")
        openNotePhotoImport()
        awaitTag("photo_source_camera"); onNodeWithTag("photo_source_camera").performClick()
        awaitTag("photo_import_dialog"); onNodeWithTag("photo_crop").assertDoesNotExist()
        assertEquals(1, f.camera.calls); assertEquals(0, f.blobs.writes.get())
        confirmPhoto(); assertEquals(1, f.blobs.writes.get())
    }

    @Test fun existingBrokenPhotoShowsFailureAndRemovalRemainsOnlyADraft() = withPage(front = true, corrupt = true) { f ->
        openPhotos(f.state)
        awaitTag("photo_failed_front")
        onNodeWithTag("photo_remove_front").performClick()
        onNodeWithTag("photo_remove_front").assertDoesNotExist()
        childBack(); onNodeWithContentDescription("Back").performClick()
        waitUntil { !f.state.isSecondaryEditorOpen }
        assertEquals("legacy", f.cold().first.single().attachments.single().id)
        assertNotNull(runBlocking { f.blobs.read("legacy") })
    }

    private fun ComposeUiTest.openNotePhotoImport() {
        // Notes now use the full desktop workbench and its attachment tool panel.
        if (onAllNodesWithTag("note_add_image").fetchSemanticsNodes().isEmpty()) {
            onNodeWithTag("note_tool_ATTACHMENTS").performClick()
        }
        awaitTag("note_add_image")
        onNodeWithTag("note_add_image").performClick()
    }

    private fun ComposeUiTest.openPhotos(state: VaultAppState) {
        runOnIdle { state.openSecondaryEditor("item") }
        awaitTag("wallet_editor_list")
        onNodeWithTag("wallet_editor_list").performScrollToNode(hasTestTag("wallet_editor_content_photos"))
        onNodeWithTag("wallet_editor_content_photos").assertIsDisplayed().performClick()
        awaitTag("photo_gallery_front")
    }
    private fun ComposeUiTest.importTo(role: String) {
        onNodeWithTag("photo_gallery_$role").performScrollTo().performClick()
        awaitTag("photo_crop"); onNodeWithTag("photo_crop_skip").performClick(); confirmPhoto(); awaitTag("photo_remove_$role")
    }
    private fun ComposeUiTest.confirmPhoto() {
        awaitTag("photo_import_dialog")
        waitUntil(timeoutMillis = 15_000) { onNodeWithTag("photo_import_confirm").isEnabled() }
        onNodeWithTag("photo_import_confirm").performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("photo_import_dialog").fetchSemanticsNodes().isEmpty() }
    }
    private fun SemanticsNodeInteraction.isEnabled(): Boolean = runCatching { assertIsEnabled(); true }.getOrDefault(false)
    private fun ComposeUiTest.awaitTag(tag: String) = waitUntil(conditionDescription = tag, timeoutMillis = 15_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.childBack() { onNode(hasContentDescription("Back") and hasAnyAncestor(isDialog())).performClick(); waitForIdle() }

    private fun withPage(note: Boolean = false, front: Boolean = false, fontScale: Float = 1f, cameraAvailable: Boolean = false, corrupt: Boolean = false,
        block: ComposeUiTest.(Fixture) -> Unit) {
        val directory = Files.createTempDirectory("monica-photo-ui-").toFile()
        val locale = Locale.getDefault(); val storage = GateStorage(JvmFileVaultStorage(File(directory, "vault.mkv")))
        val blobs = RecordingBlobs(JvmFileAttachmentBlobStorage(File(directory, "attachments")))
        val gallery = Gallery(); val camera = Camera(cameraAvailable)
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs, workerContext = Dispatchers.IO.limitedParallelism(1))
        try {
            Locale.setDefault(Locale.US)
            runBlocking {
                service.create(MASTER)
                val attachments = if (note) emptyList() else {
                    val bytes = if (corrupt) "synthetic broken photo".encodeToByteArray() else PhotoImportProcessorTest.fixture()
                    val blob = service.putAttachmentContent("legacy", bytes)
                    listOf(VaultAttachment("legacy", "LOCAL", "original.png", "image/png", blob.plaintextSize,
                        sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                        createdAtEpochMillis = 1, updatedAtEpochMillis = 1, walletPhotoRole = if (front) VaultAttachment.PHOTO_FRONT else null))
                }
                service.saveSecureItem(if (note) VaultSecureItem("item", VaultSecureItemType.NOTE, "Note", note = VaultNoteData("ABCD"))
                    else VaultSecureItem("item", VaultSecureItemType.BANK_CARD, "Card", bankCard = VaultBankCardData("4111", "Holder", "12", "2030"), attachments = attachments), 1)
                service.lock()
            }
            runDesktopComposeUiTest(width = 480, height = 960) {
                var state: VaultAppState? = null
                setContent {
                    val scope = rememberCoroutineScope()
                    val app = remember { VaultAppState(service, scope, System::currentTimeMillis, fileGateway = gallery, photoCaptureGateway = camera) }; state = app
                    LaunchedEffect(app) {
                        app.desktopWorkspace.enabled = note
                        app.initialize()
                        app.unlock(MASTER)
                    }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                            if (note) {
                                CompositionLocalProvider(LocalDesktopWorkspace provides app.desktopWorkspace) {
                                    DesktopCommandHost(enabled = app.isUnlocked) {
                                        Surface(Modifier.fillMaxSize()) { if (app.isUnlocked) NoteVaultScreen(app) }
                                    }
                                }
                            } else Surface(Modifier.fillMaxSize()) { if (app.isUnlocked) WalletVaultScreen(app) }
                        }
                    } }
                }
                waitUntil(timeoutMillis = 15_000) { state?.isInitialized == true && state?.isUnlocked == true }
                val app = checkNotNull(state)
                runOnIdle { app.selectDestination(if (note) VaultDestination.NOTES else VaultDestination.WALLET) }
                block(Fixture(app, directory, storage, blobs, gallery, camera))
            }
        } finally { service.close(); Locale.setDefault(locale); check(directory.name.startsWith("monica-photo-ui-")); directory.deleteRecursively() }
    }
    private data class Fixture(val state: VaultAppState, val directory: File, val storage: GateStorage, val blobs: RecordingBlobs, val gallery: Gallery, val camera: Camera) {
        fun cold() = runBlocking {
            val vault = SecureVaultService(JvmFileVaultStorage(File(directory, "vault.mkv")), JvmVaultCrypto(10_000), JvmFileAttachmentBlobStorage(File(directory, "attachments")))
            try { assertIs<VaultOpenResult.Success>(vault.unlock(MASTER)); vault.getSecureItems() to vault.getNoteDrafts() } finally { vault.close() }
        }
    }
    private class Gallery : ExchangeFileGateway {
        var bytes = PhotoImportProcessorTest.fixture()
        override suspend fun open(types: List<ExchangeFileType>) = ExchangeFile("synthetic.png", bytes.copyOf())
        override suspend fun save(request: ExchangeSaveRequest): String? = null
    }
    private class Camera(override val isAvailable: Boolean) : PhotoCaptureGateway {
        var calls = 0; var cancel = false
        override suspend fun capture(): ExchangeFile? { calls++; return if (cancel) null else ExchangeFile("capture.jpg", PhotoImportProcessorTest.fixture()) }
    }
    private class GateStorage(delegate: VaultStorage) : InterceptingVaultStorage(delegate) {
        @Volatile var fail = false
        override suspend fun intercept(commit: suspend () -> Unit) {
            if (fail) error("Synthetic photo save failure")
            commit()
        }
    }
    private class RecordingBlobs(private val delegate: AttachmentBlobStorage) : AttachmentBlobStorage by delegate {
        val writes = AtomicInteger()
        override suspend fun write(attachmentId: String, data: ByteArray): String { writes.incrementAndGet(); return delegate.write(attachmentId, data) }
    }
    private companion object { const val MASTER = "Photo-UI-Synthetic-Master!" }
}
