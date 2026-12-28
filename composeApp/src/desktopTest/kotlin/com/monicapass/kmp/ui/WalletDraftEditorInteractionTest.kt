package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.PhotoImportProcessorTest
import com.monicapass.kmp.platform.encodeImportedPhoto
import com.monicapass.kmp.platform.preparePhotoImport
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.secondary.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class WalletDraftEditorInteractionTest {
    @Test fun childConfirmationReturnsEditedFieldsWithoutCreatingAStandaloneWallet() = withEditor { f ->
        onNodeWithText("Storage Location").assertDoesNotExist()
        onNode(hasText("Card Name") and hasSetTextAction()).performTextReplacement("Embedded card")
        section("Custom fields")
        onNode(hasContentDescription("Edit") and hasAnyAncestor(isDialog())).performClick()
        onNode(hasText("Field value") and hasSetTextAction()).performTextReplacement("changed secret")
        onNodeWithText("Save").performClick()
        childBack()
        confirmDraft(f)
        val draft = assertNotNull(f.confirmed)
        assertEquals("embedded-wallet", draft.id)
        assertEquals("Embedded card", draft.title)
        assertEquals(VaultSecureField("PIN hint", "changed secret", VaultSecureFieldType.HIDDEN), draft.bankCard!!.customFields.single())
        assertEquals(f.initial.bankCard!!.cardNumber, draft.bankCard!!.cardNumber)
        assertEquals(f.initial.categoryId, draft.categoryId)
        assertEquals(f.initial.isFavorite, draft.isFavorite)
        f.assertUncommitted()
    }

    @Test fun frontAndBackPhotosUseParentAccessAndReturnRealJpegsOnlyAfterConfirmation() = withEditor { f ->
        addSection("Photos")
        importPhoto("front", quality = 95)
        importPhoto("back", quality = 80)
        waitUntil(timeoutMillis = 15_000) { f.readIds.containsAll(f.createdIds) }
        childBack()
        confirmDraft(f)
        val photos = assertNotNull(f.confirmed).attachments
        assertEquals(2, photos.size)
        assertNotNull(photos.walletPhoto(VaultAttachment.PHOTO_FRONT))
        assertNotNull(photos.walletPhoto(VaultAttachment.PHOTO_BACK))
        assertEquals(listOf(95, 80), f.qualities.toList())
        photos.forEach { photo ->
            assertTrue(photo.id.startsWith("wallet-"))
            val bytes = runBlocking { f.vault.readPasswordDraftAttachment(PARENT_OWNER, photo.id) }
            val decoded = assertNotNull(ImageIO.read(bytes.inputStream()))
            try { assertEquals(128, decoded.width); assertEquals(80, decoded.height); assertTrue((decoded.getRGB(20, 20) and 0xff0000) > 0x800000) }
            finally { decoded.flush(); bytes.fill(0) }
            runBlocking { assertFailsWith<IllegalArgumentException> { f.vault.readPasswordDraftAttachment("wrong-owner", photo.id) } }
        }
        assertTrue(f.readIds.containsAll(photos.map { it.id }))
        f.assertUncommitted()
    }

    @Test fun cardFaceCropAndFileAttachmentUseInjectedAccessUnderParentOwner() = withEditor { f ->
        section("Customize card face")
        onNode(isDialog()).capturePageDesign("wallet-card-face")
        onNodeWithText("Choose image").performScrollTo().performClick()
        awaitTag("photo_crop")
        onNodeWithTag("photo_crop_apply").performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("photo_crop").fetchSemanticsNodes().isEmpty() }
        val match = onNodeWithText("Match card design automatically")
        match.performScrollTo().assertIsOff().performClick().assertIsOn()
        match.performClick().assertIsOff()
        onNodeWithTag("wallet_face_tab_info").performClick()
        onNodeWithText("Ticket").performScrollTo().performClick()
        onNodeWithTag("wallet_face_tab_effects").performClick()
        onNodeWithContentDescription("Gaussian blur").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(25f) }
        onNodeWithTag("wallet_face_preview").assertIsDisplayed()
        onNode(isDialog()).capturePageDesign("wallet-photo-narrow")
        onNode(hasContentDescription("Confirm") and hasAnyAncestor(isDialog())).performClick()
        section("Attachments")
        onNodeWithText("Add attachment").performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithText("synthetic.txt").fetchSemanticsNodes().isNotEmpty() }
        childBack()
        confirmDraft(f)
        val draft = assertNotNull(f.confirmed)
        val face = assertNotNull(draft.bankCard!!.cardFace)
        assertNotNull(face.crop)
        assertFalse(face.autoMatch)
        assertEquals(VaultCardFaceLayout.TICKET, face.layout)
        assertEquals(25, face.blur)
        assertEquals(2, draft.attachments.size)
        assertTrue(f.readIds.contains(face.imageAttachmentName))
        assertEquals(listOf(true, false), f.picks.toList())
        val file = draft.attachments.single { it.mimeType == "text/plain" }
        assertEquals("synthetic attachment", runBlocking { f.vault.readPasswordDraftAttachment(PARENT_OWNER, file.id).decodeToString() })
        f.assertUncommitted()
    }

    @Test fun childCancelLeavesCleanupToItsCallerAndExactCleanupPreservesParentSibling() = withEditor { f ->
        val sibling = runBlocking { f.store("parent sibling".encodeToByteArray(), "sibling.txt", "text/plain") }
        f.createdIds.clear()
        section("Attachments")
        onNodeWithText("Add attachment").performClick()
        waitUntil(timeoutMillis = 15_000) { f.createdIds.size == 1 }
        val imported = f.createdIds.single()
        childBack()
        onNodeWithContentDescription("Back").performClick()
        waitUntil { f.cancelled }
        waitForIdle()
        assertNull(f.confirmed)
        assertNotNull(runBlocking { f.blobs.read(imported) })
        runBlocking { f.vault.discardLocalWalletAttachmentDrafts(PARENT_OWNER, f.vault.sessionGeneration, listOf(imported)) }
        assertNull(runBlocking { f.blobs.read(imported) })
        assertEquals("parent sibling", runBlocking { f.vault.readPasswordDraftAttachment(PARENT_OWNER, sibling.id).decodeToString() })
        f.assertUncommitted()
    }

    @Test fun cancellingUnconfirmedPhotoDoesNotCallAttachmentConfirmation() = withEditor { f ->
        addSection("Photos")
        onNodeWithTag("photo_gallery_back").performScrollTo().performClick()
        awaitTag("photo_crop")
        onNodeWithTag("photo_crop_skip").performClick()
        awaitTag("photo_import_dialog")
        onNodeWithTag("photo_import_cancel").performClick()
        awaitTag("photo_crop")
        onNode(hasContentDescription("Cancel") and hasAnyAncestor(isDialog())).performClick()
        waitUntil { onAllNodesWithTag("photo_crop").fetchSemanticsNodes().isEmpty() }
        assertTrue(f.createdIds.isEmpty()); assertTrue(f.qualities.isEmpty())
        childBack()
        confirmDraft(f)
        assertTrue(assertNotNull(f.confirmed).attachments.isEmpty())
        f.assertUncommitted()
    }

    private fun ComposeUiTest.section(label: String) {
        val section = hasText(label) and hasClickAction()
        onNodeWithTag("wallet_editor_list").performScrollToNode(section)
        onNode(section).performScrollTo().performClick()
        waitForIdle()
    }
    private fun ComposeUiTest.addSection(label: String) {
        onNodeWithTag("wallet_editor_list").performScrollToNode(hasText("Add content"))
        onNodeWithText("Add content").performScrollTo().performClick()
        onNodeWithText(label).performScrollTo().performClick()
        waitForIdle()
    }
    private fun ComposeUiTest.childBack() {
        onNode(hasContentDescription("Back") and hasAnyAncestor(isDialog())).performClick()
        waitForIdle()
    }
    private fun ComposeUiTest.confirmDraft(f: Fixture) {
        onNodeWithContentDescription("Confirm").performClick()
        waitUntil { f.confirmed != null }
        waitForIdle()
    }
    private fun ComposeUiTest.importPhoto(role: String, quality: Int) {
        onNodeWithTag("photo_gallery_$role").performScrollTo().performClick()
        awaitTag("photo_crop")
        onNodeWithTag("photo_crop_skip").performClick()
        awaitTag("photo_import_dialog")
        onNodeWithTag("photo_quality").performSemanticsAction(SemanticsActions.SetProgress) { it(quality.toFloat()) }
        onNodeWithTag("photo_quality_label").assertTextEquals("Compression quality: $quality%")
        waitUntil(timeoutMillis = 15_000) { runCatching { onNodeWithTag("photo_import_confirm").assertIsEnabled(); true }.getOrDefault(false) }
        onNodeWithTag("photo_import_confirm").performClick()
        awaitTag("photo_remove_$role")
    }
    private fun ComposeUiTest.awaitTag(tag: String) = waitUntil(timeoutMillis = 15_000) {
        onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }

    private fun withEditor(block: ComposeUiTest.(Fixture) -> Unit) {
        val directory = Files.createTempDirectory("monica-wallet-draft-ui-").toFile()
        val storage = JvmFileVaultStorage(File(directory, "vault.mkv"))
        val blobs = JvmFileAttachmentBlobStorage(File(directory, "attachments"))
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs, workerContext = Dispatchers.IO.limitedParallelism(1))
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            runBlocking { vault.create(MASTER) }
            val f = Fixture(directory, vault, storage, blobs, runBlocking { storage.read()!! })
            runDesktopComposeUiTest(width = 480, height = 960) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { VaultAppState(vault, scope, System::currentTimeMillis) }
                    LaunchedEffect(state) { state.initialize(); state.unlock(MASTER) }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        Surface(Modifier.fillMaxSize()) {
                            if (state.isInitialized && state.isUnlocked && f.confirmed == null && !f.cancelled) {
                                MigratedWalletDraftEditor(f.initial, PARENT_OWNER, state, f.access(),
                                    onConfirm = { f.confirmed = it }, onCancel = { f.cancelled = true })
                            }
                        }
                    } }
                }
                waitUntil(timeoutMillis = 15_000) { onAllNodesWithContentDescription("Confirm").fetchSemanticsNodes().isNotEmpty() }
                block(f)
            }
        } finally {
            vault.close(); Locale.setDefault(previousLocale)
            check(directory.name.startsWith("monica-wallet-draft-ui-")); directory.deleteRecursively()
        }
    }

    private class Fixture(val directory: File, val vault: SecureVaultService, val storage: JvmFileVaultStorage,
        val blobs: JvmFileAttachmentBlobStorage, val originalVault: ByteArray) {
        val initial = VaultSecureItem("embedded-wallet", VaultSecureItemType.BANK_CARD, "Original card",
            bankCard = VaultBankCardData("4111111111111111", "Synthetic Holder", "12", "2030",
                customFields = listOf(VaultSecureField("PIN hint", "original secret", VaultSecureFieldType.HIDDEN))),
            categoryId = "parent-category", isFavorite = true)
        var confirmed by mutableStateOf<VaultSecureItem?>(null)
        var cancelled by mutableStateOf(false)
        val createdIds = CopyOnWriteArrayList<String>()
        val readIds = CopyOnWriteArrayList<String>()
        val picks = CopyOnWriteArrayList<Boolean>()
        val qualities = CopyOnWriteArrayList<Int>()
        private var sequence = 0

        fun access() = WalletEditorAttachmentAccess(PARENT_OWNER, false,
            read = { id -> readIds += id; vault.readPasswordDraftAttachment(PARENT_OWNER, id) },
            pick = { imageOnly ->
                picks += imageOnly
                if (imageOnly) store(PhotoImportProcessorTest.fixture(), "face.png", "image/png")
                else store("synthetic attachment".encodeToByteArray(), "synthetic.txt", "text/plain")
            },
            preparePhoto = { camera ->
                check(!camera)
                PhotoImportSelection(PARENT_OWNER, "photo.jpg", assertNotNull(preparePhotoImport(PhotoImportProcessorTest.fixture())), 0, vault.sessionGeneration)
            },
            confirmPhoto = { selection, quality, crop, role ->
                assertEquals(PARENT_OWNER, selection.ownerId)
                qualities += quality
                val bytes = encodeImportedPhoto(selection.photo, quality, crop)
                try { store(bytes, "photo.jpg", "image/jpeg").copy(walletPhotoRole = role) }
                finally { bytes.fill(0) }
            })

        suspend fun store(bytes: ByteArray, fileName: String, mimeType: String): VaultAttachment {
            val id = "wallet-draft-test-${++sequence}"
            val blob = vault.putAttachmentContent(id, bytes, PARENT_OWNER)
            createdIds += id
            return VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, fileName, mimeType, blob.plaintextSize,
                sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        }

        fun assertUncommitted() = runBlocking {
            assertContentEquals(originalVault, storage.read())
            val cold = SecureVaultService(JvmFileVaultStorage(File(directory, "vault.mkv")), JvmVaultCrypto(10_000), blobs)
            try { assertIs<VaultOpenResult.Success>(cold.unlock(MASTER)); assertTrue(cold.getSecureItems().isEmpty()); assertTrue(cold.getAll().isEmpty()) }
            finally { cold.close() }
        }
    }

    private companion object {
        const val PARENT_OWNER = "password-editor-parent-owner"
        const val MASTER = "Wallet-Draft-UI-Synthetic-Master!"
    }
}
