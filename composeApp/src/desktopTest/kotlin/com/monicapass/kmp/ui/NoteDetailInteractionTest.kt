package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.PhotoImportProcessorTest
import com.monicapass.kmp.platform.SensitiveClipboard
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import com.monicapass.kmp.ui.secondary.NoteDetailContent
import com.monicapass.kmp.ui.secondary.NoteVaultScreen
import com.monicapass.kmp.ui.secondary.MarkdownBlock
import com.monicapass.kmp.ui.secondary.parseMarkdown
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

/** Synthetic encrypted parent assets and actual shared/standalone UI; no system clipboard or export. */
@OptIn(ExperimentalTestApi::class)
class NoteDetailInteractionTest {
    @Test fun readonlyDetailShowsMarkdownTagsAndProtectedFieldsWithoutWritingTheSyntheticId() = withDetail { f ->
        onNodeWithTag("note_detail_title").assertTextEquals("Embedded complete note")
        onNodeWithTag("note_create_send").assertDoesNotExist()
        onNodeWithText("Heading").assertExists()
        onNodeWithText("Task").assertExists()
        onNode(isToggleable()).assertIsNotEnabled()
        onNode(isToggleable()).assertIsOff().assertHasNoClickAction().performTouchInput { click() }
        onNode(isToggleable()).assertIsOff()
        onNode(isToggleable() and isEnabled()).assertDoesNotExist()
        onNodeWithContentDescription("Edit").assertDoesNotExist()
        onAllNodes(hasSetTextAction()).assertCountEquals(0)
        onNodeWithText("#alpha  #beta").performScrollTo().assertIsDisplayed()
        onNodeWithText("private field value").assertDoesNotExist()
        onNodeWithContentDescription("Show content").performScrollTo().performClick()
        onNodeWithText("private field value").assertExists()
        onNodeWithContentDescription("Copy").performScrollTo().performClick()
        waitUntil { f.clipboard.last == "private field value" }
        assertEquals(30_000L, f.clipboard.expiry)
        onNodeWithText("Expand").performScrollTo().performClick()
        onNodeWithText(CODE).assertExists()
        onNodeWithText("Copy").performClick()
        waitUntil { f.clipboard.last == CODE }
        f.assertUnchanged()
    }

    @Test fun inlineImageCloseReturnsToDetailAndOrdinaryImageRemainsAFile() = withDetail { f ->
        awaitImage()
        waitUntil { f.reads.contains(PARENT to FILE_IMAGE) }
        assertEquals(setOf(PARENT to INLINE, PARENT to FILE_IMAGE), f.reads.toSet())
        onNodeWithContentDescription("diagram").performScrollTo()
        val pixels = onNodeWithContentDescription("diagram").captureToImage().let { bitmap ->
            IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
        }
        assertTrue(pixels.count { (it and 0xff0000) > 0x800000 && (it and 0x00ff00) < 0x003000 } > pixels.size / 10)
        onNodeWithContentDescription("Photos").assertDoesNotExist()
        onNodeWithContentDescription("diagram").performClick()
        onNodeWithContentDescription("View image").assertExists()
        onNodeWithContentDescription("Cancel").performClick()
        onNodeWithContentDescription("View image").assertDoesNotExist()
        onNodeWithTag("note_detail").assertExists()
        assertEquals(0, f.backCalls)
        onNodeWithText("reference.png").performScrollTo().assertIsDisplayed()
        onNodeWithContentDescription("Back").performClick()
        waitUntil { !f.open }
        assertEquals(1, f.backCalls)
        f.assertUnchanged()
    }

    @Test fun largeFontFileExportsUseTheInjectedParentOwnerAndExactBytes() = withDetail(fontScale = 1.5f) { f ->
        openFile(FILE)
        onNodeWithTag("attachment_preview_save").performClick()
        waitUntil { f.exports.size == 1 }
        assertEquals(FILE, f.exports[0].first)
        assertContentEquals(f.fileBytes, f.exports[0].second)
        onNodeWithTag("attachment_preview_close").performClick()
        openFile(FILE_IMAGE)
        onNodeWithTag("attachment_preview_save").performClick()
        waitUntil { f.exports.size == 2 }
        assertEquals(FILE_IMAGE, f.exports[1].first)
        assertContentEquals(f.imageBytes, f.exports[1].second)
        onNodeWithTag("attachment_preview_close").performClick()
        assertTrue(f.reads.all { it.first == PARENT })
        onNodeWithContentDescription("Edit").assertDoesNotExist()
        f.assertUnchanged()
    }

    @Test fun embeddedAndStandaloneFileTilesPreviewTheirExactSavedTextWithoutWriting() {
        listOf(false, true).forEach { standalone -> withDetail(standalone = standalone) { f ->
            openFile(FILE)
            awaitTag("attachment_preview_text")
            onNodeWithTag("attachment_preview_text").assertTextEquals(f.fileBytes.decodeToString())
            onNodeWithTag("attachment_preview_close").performClick()
            onNodeWithTag("attachment_preview").assertDoesNotExist()
            onNodeWithTag("note_detail").assertExists()
            f.assertUnchanged()
        } }
    }

    @Test fun unreadableInlineImageKeepsBodyAndFilesAvailableWithoutAWrite() = withDetail(corrupt = true) { f ->
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithText("Unable to preview this photo").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Heading").assertExists()
        onNodeWithContentDescription("diagram").assertDoesNotExist()
        openFile(FILE)
        onNodeWithTag("attachment_preview_save").performClick()
        waitUntil { f.exports.size == 1 }
        assertContentEquals(f.fileBytes, f.exports.single().second)
        onNodeWithTag("attachment_preview_close").performClick()
        f.assertUnchanged()
    }

    @Test fun lockRejectsLateImageAndClearsReturnedPlaintext() = withDetail(delayedImage = true) { f ->
        waitUntil(timeoutMillis = 15_000) { f.readStarted.isCompleted }
        runOnIdle { f.unlocked = false }
        runBlocking { f.vault.lock() }
        onNodeWithTag("note_detail").assertDoesNotExist()
        f.releaseRead.complete(Unit)
        waitUntil(timeoutMillis = 15_000) { f.returnedBytes?.all { it == 0.toByte() } == true }
        onNodeWithContentDescription("View image").assertDoesNotExist()
        onNodeWithContentDescription("Export").assertDoesNotExist()
        assertTrue(f.exports.isEmpty())
        f.assertUnchanged()
    }

    // Recreate the encrypted fixture and deferred Scaffold content to cover image publication timing.
    @Test fun changingParentWithTheSameSyntheticIdDropsImageLayerAndProtectedReveal() = repeat(20) { withDetail { f ->
        awaitImage()
        onNodeWithContentDescription("Show content").performScrollTo().performClick()
        onNodeWithText("private field value").assertExists()
        onNodeWithContentDescription("diagram").performScrollTo().performClick()
        onNodeWithContentDescription("View image").assertExists()
        runOnIdle { f.owner = "other-parent" }
        waitUntil(timeoutMillis = 15_000) { f.reads.contains("other-parent" to INLINE) }
        onNodeWithContentDescription("View image").assertDoesNotExist()
        onNodeWithText("private field value").assertDoesNotExist()
        onNodeWithContentDescription("diagram").assertDoesNotExist()
        onNodeWithContentDescription("Show content").performScrollTo().assertIsDisplayed()
        f.assertUnchanged()
    } }

    @Test fun standaloneTaskTogglesColdPersistAndEditStillOpensTheOriginalNote() = withDetail(standalone = true) { f ->
        val state = assertNotNull(f.state)
        val original = state.secureItems.single()
        val task = onNode(isToggleable() and hasAnyAncestor(hasTestTag("note_preview_canvas")))
        task.performScrollTo().performClick()
        waitUntil(timeoutMillis = 15_000) { state.secureItems.single().note!!.content.contains("[x] Task") && !state.editorSaveBusy }
        f.cold { vault ->
            val saved = vault.getSecureItems().single()
            assertEquals(original.id, saved.id)
            assertEquals(original.note!!.content.replace("[ ] Task", "[x] Task"), saved.note!!.content)
            assertEquals(original.note!!.tags, saved.note!!.tags)
            assertEquals(original.note!!.customFields, saved.note!!.customFields)
            assertEquals(original.attachments, saved.attachments)
            assertEquals(original.isFavorite, saved.isFavorite)
            assertTrue(vault.getNoteDrafts().single().item.id == "independent-draft")
        }
        task.performClick()
        waitUntil(timeoutMillis = 15_000) { state.secureItems.single().note!!.content == original.note!!.content && !state.editorSaveBusy }
        f.cold { assertEquals(original.note, it.getSecureItems().single().note) }
        onNodeWithTag("note_start_editing").performClick()
        waitUntil { state.isSecondaryEditorOpen }
        onNode(hasSetTextAction() and hasText(original.title)).assertExists()
        onNodeWithContentDescription("Back to notes").performClick()
        waitUntil { !state.isSecondaryEditorOpen }
        runOnIdle { state.openSecondaryDetail(original.id) }
        awaitTag("note_detail")
        onNodeWithContentDescription("Back to notes").performClick()
        waitUntil { state.secondaryDetailItemId == null }
        f.cold { vault ->
            assertEquals(original.note, vault.getSecureItems().single().note)
            assertEquals(f.parent, vault.getAll().single())
            assertEquals("independent-draft", vault.getNoteDrafts().single().item.id)
        }
    }

    private fun ComposeUiTest.awaitTag(tag: String) = waitUntil(timeoutMillis = 15_000) {
        onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }
    private fun ComposeUiTest.openFile(id: String) {
        if (onAllNodesWithTag("desktop_note_workspace").fetchSemanticsNodes().isNotEmpty()) {
            onNodeWithTag("note_tool_ATTACHMENTS").performClick()
            onNodeWithTag("note_file_$id").performScrollTo().performClick()
        } else {
            onNodeWithTag("attachment_carousel_track").performScrollTo()
            onNodeWithTag("attachment_tile_$id").performClick()
        }
        awaitTag("attachment_preview")
    }
    private fun ComposeUiTest.awaitImage() = waitUntil(timeoutMillis = 15_000) {
        onAllNodesWithContentDescription("diagram").fetchSemanticsNodes().isNotEmpty()
    }

    private fun withDetail(standalone: Boolean = false, fontScale: Float = 1f, corrupt: Boolean = false,
        delayedImage: Boolean = false, block: ComposeUiTest.(Fixture) -> Unit) {
        Fixture(corrupt, delayedImage).use { f ->
            runBlocking { f.seed(standalone) }
            runDesktopComposeUiTest(width = 480, height = 960) {
                setContent {
                    val scope = rememberCoroutineScope()
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        CompositionLocalProvider(LocalSensitiveClipboard provides f.clipboard,
                            LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                            Surface(Modifier.fillMaxSize()) {
                                if (standalone) {
                                    val state = remember { VaultAppState(f.vault, scope, System::currentTimeMillis) }
                                    f.state = state
                                    LaunchedEffect(state) { state.initialize(); state.unlock(MASTER) }
                                    if (state.isUnlocked) NoteVaultScreen(state)
                                } else if (f.open) {
                                    val owner = f.owner
                                    NoteDetailContent(f.projected, f.unlocked, readAttachment = { f.read(owner, it) },
                                        onExportAttachment = { id -> scope.launch {
                                            f.read(owner, id)?.let { bytes ->
                                                try { f.exports += id to bytes.copyOf() } finally { bytes.fill(0) }
                                            }
                                        } },
                                        onBack = { f.backCalls++; f.open = false }, attachmentOwnerId = owner,
                                        inlineImageAttachmentIds = setOf(INLINE),
                                        fileAttachments = f.projected.attachments.filter { it.id != INLINE },
                                        attachmentOwnerKey = owner to f.parent,
                                        attachmentIsCurrent = { f.unlocked && f.owner == owner })
                                }
                            }
                        }
                    } }
                }
                if (standalone) {
                    waitUntil(timeoutMillis = 15_000) { f.state?.isInitialized == true && f.state?.isUnlocked == true }
                    runOnIdle { f.state!!.selectDestination(VaultDestination.NOTES); f.state!!.openSecondaryDetail(SYNTHETIC_ID) }
                }
                awaitTag("note_detail")
                try { block(f) }
                catch (failure: Throwable) {
                    runCatching { println(onRoot(useUnmergedTree = true).printToString()) }
                    throw failure
                }
            }
        }
    }

    private class Fixture(val corrupt: Boolean, val delayedImage: Boolean) : AutoCloseable {
        val directory = Files.createTempDirectory("monica-note-detail-ui-").toFile()
        val vaultFile = File(directory, "vault.mkv")
        val blobs = JvmFileAttachmentBlobStorage(File(directory, "attachments"))
        val vault = newService()
        val previousLocale = Locale.getDefault()
        val clipboard = RecordingClipboard()
        val imageBytes = PhotoImportProcessorTest.fixture()
        val fileBytes = "synthetic complete attachment".encodeToByteArray()
        val reads = CopyOnWriteArrayList<Pair<String, String>>()
        val exports = CopyOnWriteArrayList<Pair<String, ByteArray>>()
        val readStarted = CompletableDeferred<Unit>()
        val releaseRead = CompletableDeferred<Unit>()
        var returnedBytes: ByteArray? = null
        var owner by mutableStateOf(PARENT)
        var unlocked by mutableStateOf(true)
        var open by mutableStateOf(true)
        var backCalls = 0
        var state: VaultAppState? = null
        lateinit var parent: VaultEntry
        lateinit var projected: VaultSecureItem
        lateinit var originalVault: ByteArray
        lateinit var originalSecure: List<VaultSecureItem>
        lateinit var originalDrafts: List<VaultNoteDraft>
        init { Locale.setDefault(Locale.US) }
        fun newService() = SecureVaultService(JvmFileVaultStorage(vaultFile), JvmVaultCrypto(10_000), blobs,
            workerContext = Dispatchers.IO.limitedParallelism(1))
        suspend fun seed(standalone: Boolean) {
            assertIs<VaultCreateResult.Success>(vault.create(MASTER))
            suspend fun store(id: String, name: String, mime: String, bytes: ByteArray): VaultAttachment {
                val blob = vault.putAttachmentContent(id, bytes)
                return VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, name, mime, blob.plaintextSize,
                    sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                    downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED,
                    createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
            }
            val attachments = listOf(
                store(INLINE, "inline.png", "image/png", if (corrupt) "broken image".encodeToByteArray() else imageBytes),
                store(FILE_IMAGE, "reference.png", "image/png", imageBytes),
                store(FILE, "manual.txt", "text/plain", fileBytes))
            projected = VaultSecureItem(SYNTHETIC_ID, VaultSecureItemType.NOTE, "Embedded complete note", isFavorite = true,
                note = VaultNoteData("# Heading\n[ ] Task\n![diagram](monica-image://$INLINE)\n```text\n$CODE\n```",
                    listOf("alpha", "beta"), true, listOf(VaultSecureField("Private field", "private field value", VaultSecureFieldType.HIDDEN))),
                attachments = attachments, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
            assertEquals(listOf(MarkdownBlock.Image(INLINE, "diagram")),
                parseMarkdown(projected.note!!.content).filterIsInstance<MarkdownBlock.Image>())
            parent = VaultEntry(PARENT, "Synthetic parent", "synthetic-user", "synthetic-password", attachments = attachments)
            vault.upsert(parent)
            vault.saveSecureItem(if (standalone) projected.copy(title = "Standalone complete note") else
                VaultSecureItem(SYNTHETIC_ID, VaultSecureItemType.NOTE, "Unrelated same-ID note", note = VaultNoteData("Must remain untouched")), 1)
            vault.saveNoteDraft(VaultNoteDraft(VaultNoteDraft.NEW_NOTE_KEY,
                VaultSecureItem("independent-draft", VaultSecureItemType.NOTE, "Independent draft", note = VaultNoteData("Original draft body"))))
            originalSecure = vault.getSecureItems(); originalDrafts = vault.getNoteDrafts()
            originalVault = vaultFile.readBytes()
        }
        suspend fun read(owner: String, id: String): ByteArray? {
            reads += owner to id
            if (owner != PARENT || !unlocked || parent.attachments.none { it.id == id }) return null
            check(vault.getAll().single() == parent)
            val bytes = vault.readAttachmentContent(id)
            if (delayedImage && id == INLINE) {
                returnedBytes = bytes
                readStarted.complete(Unit)
                withContext(NonCancellable) { releaseRead.await() }
            }
            return bytes
        }
        fun cold(body: suspend (SecureVaultService) -> Unit) = runBlocking<Unit> {
            val service = newService()
            try { assertIs<VaultOpenResult.Success>(service.unlock(MASTER)); body(service) } finally { service.close() }
        }
        fun assertUnchanged() {
            assertContentEquals(originalVault, vaultFile.readBytes())
            cold { service ->
                assertEquals(parent, service.getAll().single())
                assertEquals(originalSecure, service.getSecureItems())
                assertEquals(originalDrafts, service.getNoteDrafts())
            }
        }
        override fun close() {
            releaseRead.complete(Unit)
            vault.close(); clipboard.close(); Locale.setDefault(previousLocale)
            exports.forEach { it.second.fill(0) }; imageBytes.fill(0); fileBytes.fill(0)
            check(directory.name.startsWith("monica-note-detail-ui-")); directory.deleteRecursively()
        }
    }

    private class RecordingClipboard : SensitiveClipboard {
        var last: String? = null
        var expiry: Long? = null
        override suspend fun copySensitive(text: String, expiresAfterMillis: Long) { last = text; expiry = expiresAfterMillis }
        override fun clearOwned() { last = null }
        override fun close() = clearOwned()
    }

    private companion object {
        const val MASTER = "Note-Detail-Synthetic-Master-2026!"
        const val PARENT = "password-parent"
        const val SYNTHETIC_ID = "synthetic-note"
        const val INLINE = "wallet-inline"
        const val FILE_IMAGE = "wallet-file-image"
        const val FILE = "wallet-file"
        const val CODE = "first\nsecond\nthird\nfourth\nfifth\nsixth\nseventh"
    }
}
