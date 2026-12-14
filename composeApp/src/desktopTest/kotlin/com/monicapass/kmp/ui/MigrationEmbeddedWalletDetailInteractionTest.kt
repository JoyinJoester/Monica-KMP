package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO
import kotlin.test.*

/** Cold encrypted parents, real source copies and actual screen actions; no external accounts. */
@OptIn(ExperimentalTestApi::class)
class MigrationEmbeddedWalletDetailInteractionTest {
    @Test fun coldSingleCardReadsAndExportsParentAssetsDespiteSameIdAndTitleIndependentItem() = withScreen { f ->
        val card = f.cards.single()
        assertParentAttachmentInventory(f)
        openCover()
        awaitTag("embedded_wallet_detail_BANK_CARD")
        onNodeWithTag("wallet_stack_browser").assertDoesNotExist()
        assertReadOnly("BANK_CARD")
        detailField("Embedded holder").performScrollTo().assertExists()
        detailField("Synthetic Bank").performScrollTo().assertExists()
        detailText("parent custom value").performScrollTo().assertExists()
        detailText("parent card notes").performScrollTo().assertExists()
        onNode(hasText("WRONG independent holder") and inDetail("BANK_CARD")).assertDoesNotExist()
        showPhoto("front", red = true, close = false)
        val front = card.files.single { it.walletPhotoRole == VaultAttachment.PHOTO_FRONT }
        onNodeWithTag("embedded_wallet_photo_export_${front.id}").assertDoesNotExist()
        closeImage()
        showPhoto("back", red = false)
        val file = card.files.single { it.fileName == "proof.bin" }
        openAttachment(file.id)
        onNodeWithTag("attachment_preview_save").performClick()
        awaitExports(f, 1)
        assertEquals(file.fileName, f.exports.single().name)
        assertEquals("application/octet-stream", f.exports.single().mime)
        assertContentEquals(card.payloads.getValue(file.fileName), f.exports.single().bytes)
        assertTrue(f.exportBuffers.single().all { it == 0.toByte() })
        assertTrue(f.reads.containsAll(card.files.map { it.id }))
        assertTrue(f.reads.none { it in f.forbiddenReadIds }, "Embedded details must never read an independent source or decoy asset")
        assertNull(f.state.secondaryDetailItemId)
        assertFalse(f.state.isSecondaryEditorOpen)
        onNodeWithTag("attachment_preview_close").performClick()
        awaitAbsent("attachment_preview")
        onNodeWithTag("embedded_wallet_detail_back").performClick()
        awaitAbsent("embedded_wallet_detail_BANK_CARD")
        f.assertUnchanged()
    }

    @Test fun threeCardStackReturnsToFocusedCardAndPhotoExportLeavesParentAndSourcesUnchanged() = withScreen(stack = true) { f ->
        assertParentAttachmentInventory(f)
        onNodeWithTag("password_detail_list").performScrollToNode(hasTestTag("password_wallet_stack"))
        onNodeWithTag("password_wallet_stack").assertExists()
        openCover(stack = true)
        awaitTag("wallet_stack_browser")
        onNodeWithTag("wallet_stack_position").assertTextEquals("1 / 3")
        onNode(hasContentDescription("Manage stack") and hasAnyAncestor(hasTestTag("wallet_stack_browser"))).assertDoesNotExist()
        moveStack("Next card")
        onNodeWithTag("wallet_stack_position").assertTextEquals("2 / 3")
        val document = f.cards.single { it.kind == "DOCUMENT" }
        onNodeWithTag("wallet_stack_card_${document.detailId}").performClick()
        awaitTag("embedded_wallet_detail_DOCUMENT")
        assertReadOnly("DOCUMENT")
        val documentPane = hasAnyAncestor(hasTestTag("embedded_wallet_detail_DOCUMENT"))
        onNode(hasText("ID-SYNTHETIC-2048") and documentPane).assertDoesNotExist()
        onNode(hasText("••••••••") and hasTestTag("sensitive_field_value") and documentPane).performScrollTo().assertIsDisplayed()
        onNode(hasContentDescription("Show") and documentPane).performScrollTo().performClick()
        detailField("ID-SYNTHETIC-2048").performScrollTo().assertExists()
        detailField("Document holder").performScrollTo().assertExists()
        showPhoto("front", red = true, close = false)
        val front = document.files.single { it.walletPhotoRole == VaultAttachment.PHOTO_FRONT }
        onNodeWithTag("embedded_wallet_photo_export_${front.id}").performClick()
        awaitExports(f, 1)
        assertContentEquals(document.payloads.getValue(front.fileName), f.exports.single().bytes)
        assertEquals("image/jpeg", f.exports.single().mime)
        closeImage()
        onNodeWithTag("embedded_wallet_detail_back").performClick()
        awaitAbsent("embedded_wallet_detail_DOCUMENT")
        awaitTag("wallet_stack_browser")
        onNodeWithTag("wallet_stack_position").assertTextEquals("2 / 3")
        moveStack("Next card")
        onNodeWithTag("wallet_stack_position").assertTextEquals("3 / 3")
        val address = f.cards.single { it.kind == "ADDRESS" }
        onNodeWithTag("wallet_stack_card_${address.detailId}").performClick()
        awaitTag("embedded_wallet_detail_ADDRESS")
        assertReadOnly("ADDRESS")
        detailField("42 Synthetic Street").performScrollTo().assertExists()
        onNodeWithTag("embedded_wallet_detail_back").performClick()
        awaitAbsent("embedded_wallet_detail_ADDRESS")
        moveStack("Previous card")
        onNodeWithTag("wallet_stack_position").assertTextEquals("2 / 3")
        onNodeWithTag("wallet_stack_collapse").performClick()
        mainClock.advanceTimeBy(500)
        awaitAbsent("wallet_stack_browser")
        onNodeWithTag("password_wallet_stack").assertExists()
        onNodeWithTag("password_wallet_cover", useUnmergedTree = true).assertExists()
        assertEquals(PARENT, f.state.selectedEntryId)
        assertNull(f.state.secondaryDetailItemId)
        assertFalse(f.state.isSecondaryEditorOpen)
        assertTrue(f.reads.none { it in f.forbiddenReadIds })
        f.assertUnchanged()
    }

    @Test fun parentSwitchAndLockCloseDetailsAndOldExportActionsCannotRedirectOrRevive() = withScreen { f ->
        val file = f.cards.single().files.single { it.fileName == "proof.bin" }
        openCover()
        awaitTag("embedded_wallet_detail_BANK_CARD")
        val oldExport = exportAction(file.id)
        runOnIdle { f.state.select(OTHER) }
        awaitAbsent("embedded_wallet_detail_BANK_CARD")
        onNodeWithTag("wallet_stack_browser").assertDoesNotExist()
        runOnIdle { invokeRetiredSemanticsAction(oldExport) }
        mainClock.advanceTimeBy(500); waitForIdle()
        assertTrue(f.exports.isEmpty())
        assertEquals(OTHER, f.state.selectedEntryId)
        runOnIdle { f.state.select(PARENT) }
        openCover()
        awaitTag("embedded_wallet_detail_BANK_CARD")
        val preLockExport = exportAction(file.id)
        runOnIdle { f.state.lock() }
        waitUntil(timeoutMillis = 15_000) { !f.state.isUnlocked }
        awaitAbsent("embedded_wallet_detail_BANK_CARD")
        runOnIdle { invokeRetiredSemanticsAction(preLockExport) }
        mainClock.advanceTimeBy(500); waitForIdle()
        assertTrue(f.exports.isEmpty())
        runOnIdle { f.state.unlock(MASTER) }
        waitUntil(timeoutMillis = 15_000) { f.state.isUnlocked && !f.state.isBusy }
        awaitAbsent("embedded_wallet_detail_BANK_CARD")
        onNodeWithTag("wallet_stack_browser").assertDoesNotExist()
        runOnIdle { invokeRetiredSemanticsAction(preLockExport) }
        mainClock.advanceTimeBy(500); waitForIdle()
        assertTrue(f.exports.isEmpty(), "A pre-lock detail action must not become valid after unlock")
        runOnIdle { f.state.select(PARENT) }
        openCover()
        awaitTag("embedded_wallet_detail_BANK_CARD")
        openAttachment(file.id)
        onNodeWithTag("attachment_preview_save").performClick()
        awaitExports(f, 1)
        assertContentEquals(f.cards.single().payloads.getValue(file.fileName), f.exports.single().bytes)
        assertNull(f.state.secondaryDetailItemId)
        assertFalse(f.state.isSecondaryEditorOpen)
        f.assertUnchanged()
    }

    private fun ComposeUiTest.openCover(stack: Boolean = false) {
        awaitTag("password_detail_list")
        val target = if (stack) "password_wallet_stack" else "password_wallet_cover"
        onNodeWithTag("password_detail_list").performScrollToNode(hasTestTag(target))
        onNodeWithTag(target).performClick()
        mainClock.advanceTimeBy(500); waitForIdle()
    }
    private fun ComposeUiTest.assertParentAttachmentInventory(f: Fixture) {
        val parentList = hasAnyAncestor(hasTestTag("password_detail_list"))
        onNodeWithTag("password_detail_list").performScrollToNode(hasText("parent-only.txt"))
        onNode(hasText("parent-only.txt") and parentList).assertExists()
        f.cards.flatMap { it.files }.map { it.fileName }.distinct().forEach { name ->
            onNode(hasText(name) and parentList).assertDoesNotExist()
        }
    }
    private fun inDetail(kind: String) = hasAnyAncestor(hasTestTag("embedded_wallet_detail_$kind"))
    private fun ComposeUiTest.detailText(value: String) = onNode(hasText(value) and hasAnyAncestor(hasTestTag("embedded_wallet_detail_list")))
    private fun ComposeUiTest.detailField(value: String) = onNode(hasText(value) and hasTestTag("sensitive_field_value") and
        hasAnyAncestor(hasTestTag("embedded_wallet_detail_list")))
    private fun ComposeUiTest.assertReadOnly(kind: String) {
        listOf("Edit", "Delete", "Favorite", "Add to favorites").forEach { label ->
            onNode(hasContentDescription(label) and inDetail(kind)).assertDoesNotExist()
        }
        listOf("Customize card face", "Add barcode", "Add Barcode", "Add attachment").forEach { label ->
            onNode(hasText(label) and inDetail(kind)).assertDoesNotExist()
        }
        onNode(hasSetTextAction() and inDetail(kind)).assertDoesNotExist()
    }
    private fun ComposeUiTest.showPhoto(role: String, red: Boolean, close: Boolean = true) {
        await(hasTestTag("embedded_wallet_photo_$role") and hasClickAction())
        onNodeWithTag("embedded_wallet_photo_$role").performScrollTo().performClick()
        awaitTag("embedded_wallet_image_dialog")
        val pixels = onNodeWithTag("embedded_wallet_image_dialog").captureToImage().toPixelMap()
        val center = pixels[pixels.width / 2, pixels.height / 2]
        if (red) assertTrue(center.red > .55f && center.green < .3f && center.blue < .3f, "Expected the parent's red front image")
        else assertTrue(center.blue > .55f && center.red < .3f, "Expected the parent's blue back image")
        if (close) closeImage()
    }
    private fun ComposeUiTest.closeImage() {
        onNodeWithTag("embedded_wallet_image_close").performClick()
        awaitAbsent("embedded_wallet_image_dialog")
    }
    private fun ComposeUiTest.moveStack(label: String) {
        val action = onNodeWithTag("wallet_stack_scroll").fetchSemanticsNode()
            .config[SemanticsActions.CustomActions].single { it.label == label }
        runOnIdle { assertTrue(action.action()) }
        mainClock.advanceTimeBy(1_000); waitForIdle()
    }
    private fun ComposeUiTest.exportAction(id: String): () -> Boolean {
        openAttachment(id)
        val node = onNodeWithTag("attachment_preview_save").fetchSemanticsNode()
        return assertNotNull(node.config[SemanticsActions.OnClick].action)
    }
    private fun ComposeUiTest.openAttachment(id: String) {
        // performScrollTo targets only the nearest scrollable ancestor. Bring the horizontal
        // track into the outer detail viewport before positioning and physically clicking a tile.
        onNode(hasTestTag("attachment_carousel_track") and hasAnyAncestor(hasTestTag("embedded_wallet_detail_list")))
            .performScrollTo().assertIsDisplayed()
        onNodeWithTag("attachment_tile_$id").performScrollTo().assertIsDisplayed().performClick()
        awaitTag("attachment_preview")
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasTestTag("attachment_preview_save") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun ComposeUiTest.awaitExports(f: Fixture, count: Int) = waitUntil(timeoutMillis = 15_000) {
        f.exports.size == count && f.exportBuffers.size == count && f.exportBuffers.all { buffer -> buffer.all { it == 0.toByte() } }
    }
    private fun ComposeUiTest.awaitTag(tag: String) = await(hasTestTag(tag))
    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 15_000) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.awaitAbsent(tag: String) = waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }

    private fun withScreen(stack: Boolean = false, block: ComposeUiTest.(Fixture) -> Unit) {
        Fixture().use { f ->
            runBlocking { f.seed(stack) }
            runDesktopComposeUiTest(width = 1180, height = 1000) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { VaultAppState(f.vault, scope, System::currentTimeMillis, fileGateway = f.gateway) }
                    f.state = state
                    LaunchedEffect(state) { state.initialize() }
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        Surface(Modifier.fillMaxSize()) { if (state.isUnlocked) PasswordVaultScreen(state) }
                    } }
                }
                waitUntil(timeoutMillis = 15_000) { f.state.isUnlocked && !f.state.isBusy }
                runOnIdle { f.state.select(PARENT) }
                awaitTag("password_detail_list")
                f.captureBaseline()
                try { block(f) }
                catch (failure: Throwable) {
                    runCatching { println(onAllNodes(isRoot(), useUnmergedTree = true).printToString()) }
                    throw failure
                }
            }
        }
    }

    private data class Card(val kind: String, val snapshotId: String, val files: List<VaultAttachment>, val payloads: Map<String, ByteArray>) {
        val detailId get() = "embedded:$PARENT:$kind:$snapshotId"
    }
    private data class Export(val name: String, val mime: String, val bytes: ByteArray)
    private class Fixture : AutoCloseable {
        val directory = Files.createTempDirectory("monica-embedded-detail-ui-").toFile()
        val vaultFile = File(directory, "vault.mkv")
        val blobDirectory = File(directory, "attachments")
        val reads = CopyOnWriteArrayList<String>()
        val delegate = JvmFileAttachmentBlobStorage(blobDirectory)
        val blobs = object : AttachmentBlobStorage {
            override suspend fun read(attachmentId: String): ByteArray? { reads += attachmentId; return delegate.read(attachmentId) }
            override suspend fun write(attachmentId: String, data: ByteArray) = delegate.write(attachmentId, data)
            override suspend fun delete(attachmentId: String) = delegate.delete(attachmentId)
        }
        val vault = newService()
        val previousLocale = Locale.getDefault()
        val cards = mutableListOf<Card>()
        val forbiddenReadIds = mutableSetOf<String>()
        val exports = CopyOnWriteArrayList<Export>()
        val exportBuffers = CopyOnWriteArrayList<ByteArray>()
        lateinit var state: VaultAppState
        lateinit var beforeVault: ByteArray
        lateinit var beforeFiles: Map<String, ByteArray>
        lateinit var beforeEntries: List<VaultEntry>
        lateinit var beforeItems: List<VaultSecureItem>
        val gateway = object : ExchangeFileGateway {
            override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? = error("Read-only detail cannot open a picker")
            override suspend fun save(request: ExchangeSaveRequest): String {
                exports += Export(request.suggestedName, request.mimeType, request.bytes.copyOf())
                exportBuffers += request.bytes
                return "synthetic-export"
            }
        }
        init { Locale.setDefault(Locale.US) }
        fun newService() = SecureVaultService(JvmFileVaultStorage(vaultFile), JvmVaultCrypto(10_000), blobs,
            workerContext = Dispatchers.IO.limitedParallelism(1))

        suspend fun seed(stack: Boolean) {
            val seeder = newService()
            try {
                assertIs<VaultCreateResult.Success>(seeder.create(MASTER))
                seeder.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true, language = "en"))
                val kinds = if (stack) listOf("BANK_CARD", "DOCUMENT", "ADDRESS") else listOf("BANK_CARD")
                val prepared = kinds.map { kind ->
                    val owner = "source-${kind.lowercase()}"
                    val payloads = if (kind == "ADDRESS") emptyMap() else linkedMapOf(
                        "face.png" to image("png", 0xff208040.toInt()),
                        "front.jpg" to image("jpg", 0xffb02020.toInt()),
                        "back.jpg" to image("jpg", 0xff2070c0.toInt()),
                        "proof.bin" to byteArrayOf(0, -1, 17, 42, 0, 91))
                    val files = payloads.map { (name, bytes) ->
                        attachment(seeder, owner, name, bytes, when {
                            name.endsWith("png") -> "image/png"; name.endsWith("jpg") -> "image/jpeg"; else -> "application/octet-stream"
                        }, when (name) { "front.jpg" -> VaultAttachment.PHOTO_FRONT; "back.jpg" -> VaultAttachment.PHOTO_BACK; else -> null })
                    }
                    forbiddenReadIds += files.map { it.id }
                    val face = files.firstOrNull { it.fileName == "face.png" }?.let {
                        VaultCardFaceConfig(it.id, crop = VaultCardCropGeometry(8f, 4f, 180f, 113.5f))
                    }
                    val source = when (kind) {
                        "BANK_CARD" -> VaultSecureItem(owner, VaultSecureItemType.BANK_CARD, "Synthetic embedded card", notes = "parent card notes",
                            bankCard = VaultBankCardData("4111111111111111", "Embedded holder", "12", "2030", "123", bankName = "Synthetic Bank",
                                customFields = listOf(VaultSecureField("Custom detail", "parent custom value")), cardFace = face), attachments = files)
                        "DOCUMENT" -> VaultSecureItem(owner, VaultSecureItemType.DOCUMENT, "Synthetic embedded document",
                            document = VaultDocumentData(VaultDocumentType.ID_CARD, "ID-SYNTHETIC-2048", "Document holder", issuedBy = "Synthetic Authority", cardFace = face), attachments = files)
                        else -> VaultSecureItem(owner, VaultSecureItemType.BILLING_ADDRESS, "Synthetic embedded address",
                            billingAddress = VaultBillingAddressData(fullName = "Address holder", streetAddress = "42 Synthetic Street", city = "Example City"))
                    }
                    seeder.saveSecureItem(source, 2)
                    val savedSource = seeder.getSecureItems().single { it.id == owner }
                    val copy = seeder.prepareLocalEmbeddedWalletCopy(savedSource, DRAFT_OWNER, seeder.sessionGeneration, 3)
                    val snapshotId = Json.parseToJsonElement(copy.snapshotJson).jsonObject.getValue("id").jsonPrimitive.content
                    cards += Card(kind, snapshotId, copy.attachments, payloads)
                    if (kind == "BANK_CARD") {
                        val decoyId = "embedded:$PARENT:$kind:$snapshotId"
                        val decoyFile = attachment(seeder, decoyId, "proof.bin", "WRONG independent bytes".encodeToByteArray(), "application/octet-stream", null)
                        forbiddenReadIds += decoyFile.id
                        seeder.saveSecureItem(source.copy(id = decoyId,
                            bankCard = source.bankCard!!.copy(cardholderName = "WRONG independent holder", cardFace = null), attachments = listOf(decoyFile)), 4)
                    }
                    copy
                }
                val ordinary = attachment(seeder, DRAFT_OWNER, "parent-only.txt", "parent ordinary attachment".encodeToByteArray(), "text/plain", null)
                val parent = VaultEntry(PARENT, "Password with embedded wallet", "synthetic-user", "synthetic-secret",
                    customFields = prepared.mapIndexed { index, copy -> VaultCustomField("wallet-field-$index", copy.fieldName, copy.snapshotJson, isProtected = true) },
                    attachments = prepared.flatMap { it.attachments } + ordinary)
                seeder.savePasswordProject(listOf(parent), emptySet(), 5, expectedEntries = emptyList(), attachmentDraftOwners = mapOf(PARENT to DRAFT_OWNER))
                seeder.saveEntry(VaultEntry(OTHER, "Another password without wallet", "other-user", "other-secret"), 6)
            } finally { seeder.close() }
            reads.clear()
        }

        private suspend fun attachment(service: SecureVaultService, owner: String, name: String, bytes: ByteArray, mime: String, role: String?) =
            service.createLocalWalletDraftAttachment(owner, service.sessionGeneration, bytes, name, mime, role, 1)
        fun captureBaseline() = runBlocking<Unit> {
            beforeVault = vaultFile.readBytes(); beforeFiles = snapshot()
            beforeEntries = vault.getAll(); beforeItems = vault.getSecureItems()
        }
        fun snapshot() = blobDirectory.listFiles().orEmpty().filter(File::isFile).associate { it.name to it.readBytes() }
        fun assertUnchanged() = runBlocking<Unit> {
            assertContentEquals(beforeVault, vaultFile.readBytes())
            val currentFiles = snapshot(); assertEquals(beforeFiles.keys, currentFiles.keys)
            beforeFiles.forEach { (name, bytes) -> assertContentEquals(bytes, currentFiles.getValue(name), name) }
            val cold = newService()
            try {
                assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
                assertEquals(beforeEntries, cold.getAll()); assertEquals(beforeItems, cold.getSecureItems())
                assertTrue(cold.getNoteDrafts().isEmpty())
            } finally { cold.close() }
        }
        override fun close() {
            vault.close(); Locale.setDefault(previousLocale)
            check(directory.name.startsWith("monica-embedded-detail-ui-")); directory.deleteRecursively()
        }
    }

    private companion object {
        const val MASTER = "Embedded-Detail-UI-Synthetic-Master!"
        const val PARENT = "detail-parent"
        const val OTHER = "detail-other-parent"
        const val DRAFT_OWNER = "detail-parent-editor"
        fun image(format: String, color: Int): ByteArray {
            val bitmap = BufferedImage(200, 126, BufferedImage.TYPE_INT_RGB)
            for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) bitmap.setRGB(x, y, color)
            return try { ByteArrayOutputStream().use { output -> check(ImageIO.write(bitmap, format, output)); output.toByteArray() } }
            finally { bitmap.flush() }
        }
    }
}
