package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.platform.PhotoImportProcessorTest
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.*

/** Actual password screen, modal child editors and cold encrypted storage; synthetic files only. */
@OptIn(ExperimentalTestApi::class)
class MigrationEmbeddedWalletEditorInteractionTest {
    @Test fun directCardEditorConfirmsCompleteDraftAndParentSaveColdReadsAllAssets() = withScreen { f ->
        val png = PhotoImportProcessorTest.fixture()
        f.files.addAll(listOf(ExchangeFile("face.png", png), ExchangeFile("front.png", png),
            ExchangeFile("back.png", png), ExchangeFile("child.txt", "private child file".encodeToByteArray())))
        val before = f.vaultFile.readBytes()
        startPassword("Full embedded card")
        addContent("PAYMENT")
        awaitTag("embedded_wallet_editor_BANK_CARD")
        onNodeWithTag("content_detail_PAYMENT").assertDoesNotExist()
        onNodeWithTag("wallet_copy_open_BANK_CARD").assertExists()
        field("Card Name").performTextReplacement("Synthetic bank card")
        onNodeWithTag("embedded_wallet_card_face").performScrollTo().performClick()
        onNodeWithText("Choose image").performScrollTo().performClick()
        awaitTag("photo_crop")
        onNodeWithTag("photo_crop_apply").performClick()
        awaitAbsent("photo_crop")
        topAction("Confirm")
        section("Photos")
        importPhoto("front")
        importPhoto("back")
        topAction("Back")
        addSection("Custom fields")
        onNodeWithText("Add custom field").performClick()
        field("Field name").performTextInput("PIN hint")
        field("Field value").performTextInput("Synthetic secret")
        onNode(hasText("Save") and hasAnyAncestor(isDialog())).performClick()
        topAction("Back")
        addFile("child.txt")
        topAction("Confirm")
        awaitAbsent("embedded_wallet_editor_BANK_CARD")
        assertContentEquals(before, f.vaultFile.readBytes())
        assertTrue(runBlocking { f.vault.getAll().isEmpty() && f.vault.getSecureItems().isEmpty() })
        reopenContent("PAYMENT")
        awaitTag("embedded_wallet_editor_BANK_CARD")
        field("Card Name").assertTextContains("Synthetic bank card")
        topAction("Confirm")
        awaitAbsent("embedded_wallet_editor_BANK_CARD")
        saveParent(f)
        f.cold { service ->
            val parent = service.getAll().single()
            assertEquals("Full embedded card", parent.title)
            assertTrue(service.getSecureItems().isEmpty())
            val envelope = wallet(parent, "bank_card")
            assertEquals("Synthetic bank card", envelope.getValue("title").jsonPrimitive.content)
            val data = envelope.getValue("data").jsonObject
            val face = data.getValue("cardFace").jsonObject
            assertTrue(face.getValue("crop") is JsonObject)
            assertEquals("Synthetic secret", data.getValue("customFields").jsonArray.single().jsonObject.getValue("value").jsonPrimitive.content)
            assertEquals(4, parent.attachments.size)
            assertEquals(parent.attachments.map { it.id }.toSet(), envelope.getValue("assets").jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content }.toSet())
            val faceFile = parent.attachments.single { it.id == face.getValue("imageAttachmentName").jsonPrimitive.content }
            assertContentEquals(png, service.readAttachmentContent(faceFile.id))
            listOf(VaultAttachment.PHOTO_FRONT, VaultAttachment.PHOTO_BACK).forEach { role ->
                val photo = parent.attachments.single { it.walletPhotoRole == role }
                val bytes = service.readAttachmentContent(photo.id)
                try {
                    assertEquals("image/jpeg", photo.mimeType)
                    val decoded = assertNotNull(ImageIO.read(bytes.inputStream()))
                    try { assertEquals(128, decoded.width); assertEquals(80, decoded.height) } finally { decoded.flush() }
                } finally { bytes.fill(0) }
            }
            assertEquals("private child file", service.readAttachmentContent(parent.attachments.single { it.fileName == "child.txt" }.id).decodeToString())
        }
    }

    @Test fun childBackKeepsCopiedAssetsAndSiblingThenParentCancelRestoresExactSourceFiles() = withScreen(source = true) { f ->
        val vaultBefore = f.vaultFile.readBytes()
        val originalFiles = f.snapshot()
        startPassword("Cancelled parent")
        addContent("PAYMENT")
        awaitTag("embedded_wallet_editor_BANK_CARD")
        onNodeWithTag("wallet_copy_open_BANK_CARD").performClick()
        awaitTag("wallet_copy_source_source-card")
        onNodeWithTag("wallet_copy_source_source-card").performClick()
        awaitField("Source card")
        topAction("Confirm")
        awaitAbsent("embedded_wallet_editor_BANK_CARD")
        f.files.add(ExchangeFile("sibling.txt", "parent sibling".encodeToByteArray()))
        addContent("DOCUMENT")
        awaitTag("embedded_wallet_editor_DOCUMENT")
        onNodeWithTag("content_detail_DOCUMENT").assertDoesNotExist()
        onNodeWithTag("wallet_copy_open_DOCUMENT").assertExists()
        addFile("sibling.txt")
        topAction("Confirm")
        awaitAbsent("embedded_wallet_editor_DOCUMENT")
        val acceptedFiles = f.snapshot()
        assertEquals(originalFiles.size + 2, acceptedFiles.size)
        f.files.add(ExchangeFile("cancelled.txt", "new child only".encodeToByteArray()))
        reopenContent("PAYMENT")
        awaitTag("embedded_wallet_editor_BANK_CARD")
        addFile("cancelled.txt")
        topAction("Back")
        awaitAbsent("embedded_wallet_editor_BANK_CARD")
        waitUntil(timeoutMillis = 15_000) { f.fileNames() == acceptedFiles.keys }
        f.assertFiles(acceptedFiles)
        assertContentEquals(vaultBefore, f.vaultFile.readBytes())
        topAction("Back")
        waitUntil(timeoutMillis = 15_000) { !f.state.isAddDialogOpen && f.fileNames() == originalFiles.keys }
        f.assertFiles(originalFiles)
        assertContentEquals(vaultBefore, f.vaultFile.readBytes())
        f.cold { service ->
            assertTrue(service.getAll().isEmpty())
            val original = service.getSecureItems().single()
            assertEquals("Source card", original.title)
            assertEquals("source bytes", service.readAttachmentContent(original.attachments.single().id).decodeToString())
        }
    }

    @Test fun emptyCardAndDocumentConfirmButEmptyAddressCannotConfirm() = withScreen { f ->
        val before = f.vaultFile.readBytes()
        startPassword("Empty wallet blocks")
        for ((section, kind) in listOf("PAYMENT" to "BANK_CARD", "DOCUMENT" to "DOCUMENT")) {
            addContent(section)
            awaitTag("embedded_wallet_editor_$kind")
            onNodeWithTag("content_detail_$section").assertDoesNotExist()
            topAction("Confirm")
            awaitAbsent("embedded_wallet_editor_$kind")
        }
        addContent("ADDRESS")
        awaitTag("embedded_wallet_editor_ADDRESS")
        onNodeWithTag("content_detail_ADDRESS").assertDoesNotExist()
        topAction("Confirm")
        onNodeWithTag("embedded_wallet_editor_ADDRESS").assertExists()
        assertContentEquals(before, f.vaultFile.readBytes())
        topAction("Back")
        awaitAbsent("embedded_wallet_editor_ADDRESS")
        saveParent(f)
        f.cold { service ->
            val parent = service.getAll().single()
            assertEquals("", wallet(parent, "bank_card").getValue("data").jsonObject.getValue("cardNumber").jsonPrimitive.content)
            assertEquals("", wallet(parent, "document").getValue("data").jsonObject.getValue("documentNumber").jsonPrimitive.content)
            assertTrue(parent.customFields.none { it.title == "monica.content.wallet.address" })
            assertTrue(parent.attachments.isEmpty())
        }
    }

    @Test fun noteAddStartsBlankAndFullscreenSaveReturnsOnlyToParentDraft() = withScreen { f ->
        val before = f.vaultFile.readBytes()
        startPassword("Cancelled note parent")
        addContent("NOTES")
        awaitTag("content_detail_NOTES")
        field("Notes").performTextInput("Keep this short parent note")
        onNodeWithTag("embedded_wallet_edit_NOTE").performScrollTo().performClick()
        awaitTag("embedded_wallet_editor_NOTE")
        val child = hasAnyAncestor(hasTestTag("embedded_wallet_editor_NOTE"))
        assertEquals("", onNode(hasText("Title") and hasSetTextAction() and child).fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        assertEquals("", onNode(hasText("Write something...") and hasSetTextAction() and child).fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        field("Title").performTextInput("Independent note title")
        field("Write something...").performTextInput("# Complete embedded note")
        onNodeWithContentDescription("Edit full screen").performClick()
        mainClock.advanceTimeBy(400)
        onNodeWithText("Preview").performClick()
        topAction("Save")
        awaitAbsent("embedded_wallet_editor_NOTE")
        awaitTag("content_detail_NOTES")
        field("Notes").assertTextContains("Keep this short parent note")
        onNodeWithTag("embedded_wallet_preview_NOTE").assertTextContains("Independent note title")
        mainClock.advanceTimeBy(2_500); waitForIdle()
        assertContentEquals(before, f.vaultFile.readBytes())
        assertTrue(runBlocking { f.vault.getNoteDrafts().isEmpty() })
        onNodeWithTag("content_detail_back").performClick()
        topAction("Back")
        waitUntil { !f.state.isAddDialogOpen }
        assertContentEquals(before, f.vaultFile.readBytes())
        f.cold { service -> assertTrue(service.getAll().isEmpty()); assertTrue(service.getSecureItems().isEmpty()); assertTrue(service.getNoteDrafts().isEmpty()) }
    }

    @Test fun noteBackDuringPendingPickerKeepsParentSiblingAndNeverPublishesLateNote() = withScreen { f ->
        f.files.add(ExchangeFile("sibling.txt", "confirmed parent sibling".encodeToByteArray()))
        startPassword("Parent surviving late picker")
        addContent("PAYMENT")
        awaitTag("embedded_wallet_editor_BANK_CARD")
        addFile("sibling.txt")
        topAction("Confirm")
        awaitAbsent("embedded_wallet_editor_BANK_CARD")
        val acceptedFiles = f.snapshot()
        val before = f.vaultFile.readBytes()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val returned = CompletableDeferred<Unit>()
        val lateBytes = "late note bytes".encodeToByteArray()
        f.overrideOpen = { withContext(NonCancellable) {
            entered.complete(Unit); release.await(); returned.complete(Unit); ExchangeFile("late-note.txt", lateBytes)
        } }
        addContent("NOTES")
        awaitTag("content_detail_NOTES")
        onNodeWithTag("embedded_wallet_edit_NOTE").performScrollTo().performClick()
        awaitTag("embedded_wallet_editor_NOTE")
        field("Title").performTextInput("Must stay uncommitted")
        onNodeWithText("Add attachment").performScrollTo().performClick()
        waitUntil(timeoutMillis = 15_000) { entered.isCompleted }
        topAction("Back")
        awaitAbsent("embedded_wallet_editor_NOTE")
        release.complete(Unit)
        waitUntil(timeoutMillis = 15_000) { returned.isCompleted && lateBytes.all { it == 0.toByte() } }
        f.assertFiles(acceptedFiles)
        assertContentEquals(before, f.vaultFile.readBytes())
        onNodeWithTag("embedded_wallet_preview_NOTE").assertDoesNotExist()
        onNodeWithTag("content_detail_back").performClick()
        saveParent(f)
        f.cold { service ->
            val parent = service.getAll().single()
            assertTrue(parent.customFields.none { it.title == "monica.content.wallet.note" })
            assertEquals("sibling.txt", parent.attachments.single().fileName)
            assertEquals("confirmed parent sibling", service.readAttachmentContent(parent.attachments.single().id).decodeToString())
            assertTrue(service.getNoteDrafts().isEmpty()); assertTrue(service.getSecureItems().isEmpty())
        }
    }

    private fun ComposeUiTest.startPassword(title: String) {
        onNodeWithContentDescription("Add Password").performClick()
        awaitField("Title *")
        field("Title *").performTextInput(title)
    }
    private fun ComposeUiTest.addContent(section: String) {
        onNodeWithTag("password_content_editor").performScrollToNode(hasTestTag("password_content_add"))
        onNodeWithTag("password_content_add").performClick()
        awaitTag("password_content_choose_$section")
        onNodeWithTag("password_content_choose_$section").performScrollTo().performClick()
    }
    private fun ComposeUiTest.reopenContent(section: String) {
        onNodeWithTag("password_content_editor").performScrollToNode(hasTestTag("content_panel_$section"))
        onNodeWithTag("content_panel_$section").performClick()
    }
    private fun walletChild() = hasAnyAncestor(hasTestTag("embedded_wallet_editor_BANK_CARD") or
        hasTestTag("embedded_wallet_editor_DOCUMENT") or hasTestTag("embedded_wallet_editor_ADDRESS"))
    private fun ComposeUiTest.walletList() = onNode(
        SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex) and
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and walletChild())
    private fun ComposeUiTest.section(label: String) {
        val target = hasText(label) and hasClickAction() and walletChild()
        walletList().performScrollToNode(target)
        onNode(target).performScrollTo().performClick(); waitForIdle()
    }
    private fun ComposeUiTest.addSection(label: String) {
        val addContent = hasText("Add content") and hasClickAction() and walletChild()
        walletList().performScrollToNode(addContent)
        onNode(addContent).performScrollTo().performClick()
        onNodeWithText(label).performScrollTo().performClick(); waitForIdle()
    }
    private fun ComposeUiTest.addFile(name: String) {
        section("Attachments")
        onNodeWithText("Add attachment").performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        topAction("Back")
    }
    private fun ComposeUiTest.importPhoto(role: String) {
        onNodeWithTag("photo_gallery_$role").performScrollTo().performClick()
        awaitTag("photo_crop")
        onNodeWithTag("photo_crop_skip").performClick()
        awaitTag("photo_import_dialog")
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasTestTag("photo_import_confirm") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("photo_import_confirm").performClick()
        awaitTag("photo_remove_$role")
    }
    private fun ComposeUiTest.topAction(label: String) {
        val nodes = onAllNodesWithContentDescription(label)
        nodes[nodes.fetchSemanticsNodes().lastIndex].performClick(); waitForIdle()
    }
    private fun ComposeUiTest.saveParent(f: Fixture) {
        onNodeWithTag("password_editor_save").performClick()
        waitUntil(timeoutMillis = 30_000) { !f.state.isAddDialogOpen && f.state.entries.size == 1 }
        assertNull(f.state.operationError)
    }
    private fun ComposeUiTest.field(label: String) = onNode(hasText(label) and hasSetTextAction())
    private fun ComposeUiTest.awaitField(value: String) = waitUntil(timeoutMillis = 15_000) { onAllNodes(hasText(value) and hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.awaitTag(tag: String) = waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.awaitAbsent(tag: String) = waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }
    private fun wallet(parent: VaultEntry, kind: String) = Json.parseToJsonElement(parent.customFields.single { it.title == "monica.content.wallet.$kind" }.value).jsonObject

    private fun withScreen(source: Boolean = false, block: ComposeUiTest.(Fixture) -> Unit) {
        Fixture().use { f ->
            runBlocking { f.seed(source) }
            runDesktopComposeUiTest(width = 1180, height = 1000) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { VaultAppState(f.vault, scope, System::currentTimeMillis, fileGateway = f.gateway) }
                    f.state = state
                    LaunchedEffect(state) { state.initialize(); state.unlock(MASTER) }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        Surface(Modifier.fillMaxSize()) { if (state.isUnlocked) PasswordVaultScreen(state) }
                    } }
                }
                waitUntil(timeoutMillis = 30_000) { onAllNodesWithContentDescription("Add Password").fetchSemanticsNodes().isNotEmpty() }
                block(f)
            }
        }
    }

    private class Fixture : AutoCloseable {
        val directory = Files.createTempDirectory("monica-embedded-editor-ui-").toFile()
        val vaultFile = File(directory, "vault.mkv")
        val blobDirectory = File(directory, "attachments")
        val blobs = JvmFileAttachmentBlobStorage(blobDirectory)
        val vault = newService()
        val previousLocale = Locale.getDefault()
        val files = ArrayDeque<ExchangeFile>()
        var overrideOpen: (suspend () -> ExchangeFile?)? = null
        lateinit var state: VaultAppState
        val gateway = object : ExchangeFileGateway {
            override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? =
                overrideOpen?.invoke() ?: files.removeFirstOrNull()?.let { it.copy(bytes = it.bytes.copyOf()) }
            override suspend fun save(request: ExchangeSaveRequest): String? = error("Export not expected")
        }
        init { Locale.setDefault(Locale.US) }
        fun newService() = SecureVaultService(JvmFileVaultStorage(vaultFile), JvmVaultCrypto(10_000), blobs,
            workerContext = Dispatchers.IO.limitedParallelism(1))
        suspend fun seed(source: Boolean) {
            assertIs<VaultCreateResult.Success>(vault.create(MASTER))
            vault.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true, language = "en"))
            if (source) {
                val attachment = vault.createLocalWalletDraftAttachment("source-card", vault.sessionGeneration,
                    "source bytes".encodeToByteArray(), "source.txt", "text/plain", null, 1)
                vault.saveSecureItem(VaultSecureItem("source-card", VaultSecureItemType.BANK_CARD, "Source card",
                    bankCard = VaultBankCardData("4111111111111111", "Synthetic Holder", "12", "2030"), attachments = listOf(attachment)), 2)
            }
            vault.lock()
        }
        fun fileNames() = blobDirectory.listFiles().orEmpty().filter(File::isFile).mapTo(mutableSetOf()) { it.name }
        fun snapshot() = blobDirectory.listFiles().orEmpty().filter(File::isFile).associate { it.name to it.readBytes() }
        fun assertFiles(expected: Map<String, ByteArray>) {
            val actual = snapshot(); assertEquals(expected.keys, actual.keys)
            expected.forEach { (name, bytes) -> assertContentEquals(bytes, actual.getValue(name), name) }
        }
        fun cold(body: suspend (SecureVaultService) -> Unit) = runBlocking<Unit> {
            val service = newService()
            try { assertIs<VaultOpenResult.Success>(service.unlock(MASTER)); body(service) } finally { service.close() }
        }
        override fun close() {
            vault.close(); Locale.setDefault(previousLocale)
            check(directory.name.startsWith("monica-embedded-editor-ui-")); directory.deleteRecursively()
        }
    }

    private companion object { const val MASTER = "Embedded-Editor-UI-Synthetic-Master!" }
}
