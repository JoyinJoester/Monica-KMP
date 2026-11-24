package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextRange
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.PhotoImportProcessorTest
import com.monicapass.kmp.platform.encodeImportedPhoto
import com.monicapass.kmp.platform.preparePhotoImport
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.secondary.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class NoteDraftEditorInteractionTest {
    @Test fun ordinaryConfirmationReturnsCompleteDraftAndNeverTouchesStandaloneAutosave() = withEditor { f ->
        onNodeWithText("Storage Location").assertDoesNotExist()
        onNodeWithText("Restore unsaved note?").assertDoesNotExist()
        field("Original embedded").performTextReplacement("Edited embedded")
        field("ABCD").performTextReplacement("Complete body  ")
        field("seed").performScrollTo().performTextReplacement("alpha, beta, alpha")
        onNodeWithContentDescription("Edit").performScrollTo().performClick()
        field("Field value").performTextReplacement("changed secret")
        onNodeWithText("Save").performClick()
        onNodeWithContentDescription("Favorite").performClick()
        mainClock.advanceTimeBy(2_500); waitForIdle()
        f.assertUncommitted()
        confirmNote(f)
        val note = assertNotNull(f.confirmed)
        assertEquals("Edited embedded", note.title)
        assertEquals("Complete body", note.note!!.content)
        assertEquals(listOf("alpha", "beta"), note.note!!.tags)
        assertEquals(VaultSecureField("PIN hint", "changed secret", VaultSecureFieldType.HIDDEN), note.note!!.customFields.single())
        assertFalse(note.note!!.isMarkdown, "An existing plain-text flag must survive the full editor")
        assertTrue(note.isFavorite)
        assertEquals("parent-category", note.categoryId)
        assertEquals("embedded-note", note.id)
        f.assertUncommitted()
    }

    @Test fun ordinaryBackAfterDebounceDiscardsChildInputAndReopeningUsesParentSnapshot() = withEditor { f ->
        field("ABCD").performTextReplacement("Unconfirmed child changes")
        mainClock.advanceTimeBy(2_500); waitForIdle()
        f.assertUncommitted()
        onNodeWithContentDescription("Back").performClick()
        waitUntil { !f.open }
        assertEquals(1, f.cancelCount); assertNull(f.confirmed)
        f.assertUncommitted()
        runOnIdle { f.reopen() }
        awaitField("ABCD")
        onNode(hasText("Unconfirmed child changes") and hasSetTextAction()).assertDoesNotExist()
        onNodeWithText("Restore unsaved note?").assertDoesNotExist()
    }

    @Test fun ordinaryFileAloneCannotConfirmButAddingATitleCan() = withEditor { f ->
        field("Original embedded").performTextReplacement("")
        field("ABCD").performTextReplacement("")
        onNodeWithText("Add attachment").performScrollTo().performClick()
        waitUntil(timeoutMillis = 15_000) { f.createdIds.size == 1 }
        onNodeWithContentDescription("Save").performClick()
        waitForIdle()
        assertTrue(f.open); assertNull(f.confirmed)
        f.assertUncommitted()
        field("Title").performScrollTo().performTextReplacement("File note")
        confirmNote(f)
        assertEquals("File note", f.confirmed!!.title)
        assertEquals("", f.confirmed!!.note!!.content)
        assertEquals("child.txt", f.confirmed!!.attachments.single().fileName)
        f.assertUncommitted()
    }

    @Test fun attachmentWaitBlocksSaveAndRepeatedImportsButAllowsFullscreenExitAndBack() = withEditor { f ->
        val gate = CompletableDeferred<Unit>(); f.fileGate = gate
        onNodeWithText("Add attachment").performScrollTo().performClick()
        waitUntil { f.fileCalls == 1 }
        runOnIdle { f.attachmentBusy = true }
        onNodeWithContentDescription("Save").performClick()
        assertNull(f.confirmed)
        onNodeWithText("Add attachment").performScrollTo().performClick()
        onNodeWithText("Add image").performScrollTo().performClick()
        onNodeWithTag("photo_source_gallery").assertDoesNotExist()
        assertEquals(1, f.fileCalls)
        onNodeWithContentDescription("Edit full screen").performClick()
        mainClock.advanceTimeBy(400)
        onNodeWithContentDescription("Save").assertIsNotEnabled()
        onNodeWithContentDescription("Exit full screen").performClick()
        mainClock.advanceTimeBy(400)
        awaitField("ABCD")
        onNodeWithContentDescription("Back").performClick()
        waitUntil { !f.open }
        assertEquals(1, f.cancelCount); assertNull(f.confirmed)
        gate.complete(Unit)
        waitForIdle()
        assertTrue(f.createdIds.isEmpty())
        f.assertUncommitted()
    }

    @Test fun fullscreenPreviewTaskAndSaveReturnToParentWithoutStandaloneSaveAndStay() = withEditor(content = "[ ] done") { f ->
        onNodeWithContentDescription("Edit full screen").performClick()
        mainClock.advanceTimeBy(400)
        onNodeWithText("Preview").performClick()
        onNode(isToggleable()).performClick()
        onNode(isToggleable()).assertIsOn()
        onNodeWithContentDescription("Save").performClick()
        waitUntil { f.confirmed != null && !f.open }
        assertEquals("[x] done", f.confirmed!!.note!!.content)
        assertEquals(listOf("seed"), f.confirmed!!.note!!.tags)
        assertEquals(f.initial.note!!.customFields, f.confirmed!!.note!!.customFields)
        assertEquals(0, f.cancelCount)
        onNodeWithContentDescription("Edit full screen").assertDoesNotExist()
        f.assertUncommitted()
    }

    @Test fun fullscreenExitPreservesCursorAndOnlyOrdinaryBackCancels() = withEditor { f ->
        field("ABCD").performTextInputSelection(TextRange(2))
        onNodeWithContentDescription("Edit full screen").performClick()
        mainClock.advanceTimeBy(400)
        assertEquals(TextRange(2), field("ABCD").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        field("ABCD").performTextInput("-child-")
        onNodeWithContentDescription("Exit full screen").performClick()
        mainClock.advanceTimeBy(400)
        awaitField("AB-child-CD")
        assertEquals(TextRange(9), field("AB-child-CD").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        assertTrue(f.open); assertEquals(0, f.cancelCount); assertNull(f.confirmed)
        onNodeWithContentDescription("Back").performClick()
        waitUntil { !f.open }
        assertEquals(1, f.cancelCount)
        f.assertUncommitted()
    }

    @Test fun galleryCancelAndCameraQualityUseCapturedCursorAndRealParentOwnedJpeg() = withEditor { f ->
        field("ABCD").performTextInputSelection(TextRange(2))
        openPhoto(camera = false)
        onNodeWithTag("photo_crop").assertDoesNotExist()
        assertTrue(f.createdIds.isEmpty())
        onNodeWithTag("photo_import_cancel").performClick()
        assertTrue(f.createdIds.isEmpty())
        openPhoto(camera = true)
        onNodeWithTag("photo_quality").performSemanticsAction(SemanticsActions.SetProgress) { it(95f) }
        onNodeWithTag("photo_quality_label").assertTextEquals("Compression quality: 95%")
        confirmPhoto()
        waitUntil(timeoutMillis = 15_000) { f.createdIds.size == 1 && f.readIds.contains(f.createdIds.single()) }
        onNode(hasSetTextAction() and hasText("monica-image://", substring = true)).assertExists()
        confirmNote(f)
        val photo = f.confirmed!!.attachments.single()
        assertEquals(listOf(false, true), f.photoCalls.toList())
        assertEquals(listOf(95), f.qualities.toList())
        assertNull(photo.walletPhotoRole)
        val body = f.confirmed!!.note!!.content
        assertTrue(body.indexOf("AB") < body.indexOf("monica-image://${photo.id}"))
        assertTrue(body.indexOf("monica-image://${photo.id}") < body.indexOf("CD"))
        runBlocking {
            val bytes = f.vault.readPasswordDraftAttachment(PARENT_OWNER, photo.id)
            try {
                val decoded = assertNotNull(ImageIO.read(bytes.inputStream()))
                try { assertEquals(128, decoded.width); assertEquals(80, decoded.height); assertTrue((decoded.getRGB(20, 20) and 0xff0000) > 0x800000) }
                finally { decoded.flush() }
            } finally { bytes.fill(0) }
            assertFailsWith<IllegalArgumentException> { f.vault.readPasswordDraftAttachment("other-owner", photo.id) }
        }
        f.assertUncommitted()
    }

    @Test fun fileRemovalAndChildCancelLeaveAcceptedParentAssetsAndIndependentDraftUntouched() = withEditor(existingFile = true) { f ->
        val original = f.initial.attachments.single()
        // Reveal the following action as well so the row's trailing Remove is above the floating Save.
        onNodeWithText("Add attachment").performScrollTo()
        onNodeWithContentDescription("Remove").assertIsDisplayed().performClick()
        assertTrue(f.open, "Removing an attachment must keep the child editor open")
        assertNull(f.confirmed, "Removing an attachment must not activate the floating Save")
        onNodeWithText("parent.txt").assertDoesNotExist()
        onNodeWithText("Add attachment").performScrollTo().performClick()
        waitUntil(timeoutMillis = 15_000) { f.createdIds.size == 1 }
        val added = f.createdIds.single()
        mainClock.advanceTimeBy(2_500); waitForIdle()
        f.assertUncommitted()
        onNodeWithContentDescription("Back").performClick()
        waitUntil { !f.open }
        assertNotNull(runBlocking { f.blobs.read(added) }, "The host owns child cleanup")
        runBlocking { f.vault.discardLocalWalletAttachmentDrafts(PARENT_OWNER, f.vault.sessionGeneration, listOf(added)) }
        assertNull(runBlocking { f.blobs.read(added) })
        assertEquals("accepted parent bytes", runBlocking { f.vault.readPasswordDraftAttachment(PARENT_OWNER, original.id).decodeToString() })
        runOnIdle { f.reopen() }
        onNodeWithText("parent.txt").performScrollTo().assertIsDisplayed()
        f.assertUncommitted()
    }

    @Test fun lockRejectsLatePickerAndDoesNotCheckpointEmbeddedInputIntoANoteDraft() = withEditor { f ->
        field("ABCD").performTextReplacement("Never checkpoint this child")
        val gate = CompletableDeferred<Unit>(); f.photoGate = gate
        onNodeWithText("Add image").performScrollTo().performClick()
        awaitTag("photo_source_gallery"); onNodeWithTag("photo_source_gallery").performClick()
        waitUntil { f.photoCalls.size == 1 }
        runOnIdle { f.state!!.lock() }
        waitUntil { f.state?.isUnlocked == false }
        gate.complete(Unit)
        runOnIdle { f.state!!.unlock(MASTER) }
        waitUntil(timeoutMillis = 15_000) { f.state?.isUnlocked == true && f.state?.isBusy == false }
        runOnIdle { f.photoGate = null; f.reopen() }
        awaitField("ABCD")
        onNodeWithTag("photo_import_dialog").assertDoesNotExist()
        assertTrue(f.createdIds.isEmpty()); assertNull(f.confirmed)
        f.assertUncommitted()
    }

    private fun ComposeUiTest.field(value: String) = onNode(hasSetTextAction() and hasText(value))
    private fun ComposeUiTest.awaitField(value: String) = waitUntil(timeoutMillis = 15_000) {
        onAllNodes(hasSetTextAction() and hasText(value)).fetchSemanticsNodes().isNotEmpty()
    }
    private fun ComposeUiTest.awaitTag(tag: String) = waitUntil(timeoutMillis = 15_000) {
        onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }
    private fun ComposeUiTest.openPhoto(camera: Boolean) {
        onNodeWithText("Add image").performScrollTo().performClick()
        awaitTag("photo_source_gallery")
        onNodeWithTag(if (camera) "photo_source_camera" else "photo_source_gallery").performClick()
        awaitTag("photo_import_dialog")
    }
    private fun ComposeUiTest.confirmPhoto() {
        waitUntil(timeoutMillis = 15_000) { runCatching { onNodeWithTag("photo_import_confirm").assertIsEnabled(); true }.getOrDefault(false) }
        onNodeWithTag("photo_import_confirm").performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("photo_import_dialog").fetchSemanticsNodes().isEmpty() }
    }
    private fun ComposeUiTest.confirmNote(f: Fixture) {
        onNodeWithContentDescription("Save").performClick()
        waitUntil { f.confirmed != null && !f.open }
        waitForIdle()
    }

    private fun withEditor(content: String = "ABCD", existingFile: Boolean = false, block: ComposeUiTest.(Fixture) -> Unit) {
        val directory = Files.createTempDirectory("monica-note-draft-ui-").toFile()
        val storage = JvmFileVaultStorage(File(directory, "vault.mkv"))
        val blobs = JvmFileAttachmentBlobStorage(File(directory, "attachments"))
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs, workerContext = Dispatchers.IO.limitedParallelism(1))
        val previousLocale = Locale.getDefault()
        var fixture: Fixture? = null
        try {
            Locale.setDefault(Locale.US)
            runBlocking {
                vault.create(MASTER)
                vault.saveNoteDraft(VaultNoteDraft(VaultNoteDraft.NEW_NOTE_KEY,
                    VaultSecureItem("independent-note", VaultSecureItemType.NOTE, "Independent draft", note = VaultNoteData("keep original standalone draft"))))
            }
            val f = Fixture(directory, vault, storage, blobs, runBlocking { storage.read()!! }, content)
            fixture = f
            runDesktopComposeUiTest(width = 480, height = 960) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { VaultAppState(vault, scope, System::currentTimeMillis) }; f.state = state
                    LaunchedEffect(state) { state.initialize(); state.unlock(MASTER) }
                    LaunchedEffect(state.isUnlocked) {
                        if (state.isUnlocked && !f.ready) {
                            if (existingFile) {
                                f.initial = f.initial.copy(attachments = listOf(f.store("accepted parent bytes".encodeToByteArray(), "parent.txt", "text/plain")))
                                f.createdIds.clear()
                            }
                            f.ready = true
                        }
                    }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        Surface(Modifier.fillMaxSize()) {
                            if (state.isInitialized && state.isUnlocked && f.ready && f.open) key(f.session) {
                                NoteDraftEditor(f.initial, PARENT_OWNER, state, f.access(),
                                    onConfirm = { f.confirmed = it; f.open = false },
                                    onCancel = { f.cancelCount++; f.open = false }, attachmentBusy = f.attachmentBusy)
                            }
                        }
                    } }
                }
                awaitField(content)
                block(f)
            }
        } finally {
            fixture?.photoGate?.complete(Unit)
            fixture?.fileGate?.complete(Unit)
            vault.close(); Locale.setDefault(previousLocale)
            check(directory.name.startsWith("monica-note-draft-ui-")); directory.deleteRecursively()
        }
    }

    private class Fixture(val directory: File, val vault: SecureVaultService, val storage: JvmFileVaultStorage,
        val blobs: JvmFileAttachmentBlobStorage, val originalVault: ByteArray, content: String) {
        var initial = VaultSecureItem("embedded-note", VaultSecureItemType.NOTE, "Original embedded",
            note = VaultNoteData(content, listOf("seed"), isMarkdown = false,
                customFields = listOf(VaultSecureField("PIN hint", "original secret", VaultSecureFieldType.HIDDEN))), categoryId = "parent-category")
        var confirmed by mutableStateOf<VaultSecureItem?>(null)
        var ready by mutableStateOf(false)
        var open by mutableStateOf(true)
        var session by mutableIntStateOf(0)
        var cancelCount = 0
        var state: VaultAppState? = null
        var attachmentBusy by mutableStateOf(false)
        var fileGate: CompletableDeferred<Unit>? = null
        var fileCalls = 0
        var photoGate: CompletableDeferred<Unit>? = null
        val createdIds = CopyOnWriteArrayList<String>()
        val readIds = CopyOnWriteArrayList<String>()
        val photoCalls = CopyOnWriteArrayList<Boolean>()
        val qualities = CopyOnWriteArrayList<Int>()
        private var sequence = 0
        fun reopen() { session++; confirmed = null; open = true }
        fun access() = WalletEditorAttachmentAccess(PARENT_OWNER, true,
            read = { id -> readIds += id; vault.readPasswordDraftAttachment(PARENT_OWNER, id) },
            pick = { imageOnly ->
                check(!imageOnly); fileCalls++
                fileGate?.await()
                store("child file".encodeToByteArray(), "child.txt", "text/plain")
            },
            preparePhoto = { camera ->
                photoCalls += camera
                val selection = PhotoImportSelection(PARENT_OWNER, "photo.jpg", assertNotNull(preparePhotoImport(PhotoImportProcessorTest.fixture())), 0, vault.sessionGeneration)
                photoGate?.let { withContext(NonCancellable) { it.await() } }
                selection
            },
            confirmPhoto = { selection, quality, crop, role ->
                assertEquals(PARENT_OWNER, selection.ownerId); assertNull(crop); assertNull(role)
                qualities += quality
                val bytes = encodeImportedPhoto(selection.photo, quality)
                try { store(bytes, "photo.jpg", "image/jpeg") } finally { bytes.fill(0) }
            })
        suspend fun store(bytes: ByteArray, fileName: String, mimeType: String): VaultAttachment {
            val id = "wallet-note-test-${++sequence}"
            val blob = vault.putAttachmentContent(id, bytes, PARENT_OWNER)
            createdIds += id
            return VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, fileName, mimeType, blob.plaintextSize,
                sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        }
        fun assertUncommitted() = runBlocking {
            assertContentEquals(originalVault, storage.read(), "Embedded edits must not write the vault, including standalone draft metadata")
            val cold = SecureVaultService(JvmFileVaultStorage(File(directory, "vault.mkv")), JvmVaultCrypto(10_000), blobs)
            try {
                assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
                assertTrue(cold.getSecureItems().isEmpty()); assertTrue(cold.getAll().isEmpty())
                val draft = cold.getNoteDrafts().single()
                assertEquals(VaultNoteDraft.NEW_NOTE_KEY, draft.key)
                assertEquals("independent-note", draft.item.id)
                assertEquals("keep original standalone draft", draft.item.note!!.content)
            } finally { cold.close() }
        }
    }
    private companion object {
        const val PARENT_OWNER = "password-note-parent-owner"
        const val MASTER = "Note-Draft-UI-Synthetic-Master!"
    }
}
