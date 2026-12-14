package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.password.*
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlin.test.*

/** Actual lazy-list positions and navigation on a cold encrypted project, not a planner snapshot. */
@OptIn(ExperimentalTestApi::class)
class MigrationPasswordDetailOrderInteractionTest {
    @Test fun savedInterleavingOrdersRenderedSectionsAndOneWalletStackKeepsItsStoredCardOrder() = withScreen { f ->
        assertEquals(listOf(PRIMARY, section("NOTES"), section(CREDENTIAL_B), section(BLOCK_TOKEN), section("DOCUMENT"),
            section("CUSTOM_FIELDS"), section("ATTACHMENTS")), renderedOrder())
        scrollTo(PRIMARY)
        onNode(hasText("primary-user") and hasAnyAncestor(hasTestTag(PRIMARY))).assertExists()
        onNode(hasText("additional-user") and hasAnyAncestor(hasTestTag(PRIMARY))).assertDoesNotExist()
        scrollTo(section(CREDENTIAL_B))
        onNode(hasText("additional-user") and hasAnyAncestor(hasTestTag(section(CREDENTIAL_B)))).assertExists()

        scrollTo(section(BLOCK_TOKEN))
        // Material3 ListItem merges its text independently of the clickable outer Card.
        // Match that exact card and its title in the unmerged tree, then inject a real click.
        val blockTitle = hasText("Ordered API block")
        val inBlock = hasAnyAncestor(hasTestTag(section(BLOCK_TOKEN)))
        onNode(blockTitle and inBlock, useUnmergedTree = true).assertIsDisplayed()
        onNode(hasClickAction() and hasAnyDescendant(blockTitle) and inBlock, useUnmergedTree = true)
            .assertIsDisplayed().performClick()
        await(hasText("https://api.invalid.test/ordered") and hasTestTag("sensitive_field_value"))
        dismissSheet()
        onNode(hasText("https://api.invalid.test/ordered") and hasTestTag("sensitive_field_value")).assertDoesNotExist()

        scrollTo(section("DOCUMENT"))
        onAllNodesWithTag("password_wallet_stack").assertCountEquals(1)
        onNode(hasTestTag("password_wallet_stack") and hasAnyAncestor(hasTestTag(section("DOCUMENT")))).performClick()
        mainClock.advanceTimeBy(500)
        awaitTag("wallet_stack_browser")
        onNodeWithTag("wallet_stack_position").assertTextEquals("1 / 3")
        val document = f.walletIds.getValue("DOCUMENT")
        onNodeWithTag("wallet_stack_card_$document").performClick()
        awaitTag("embedded_wallet_detail_DOCUMENT")
        val documentPane = hasAnyAncestor(hasTestTag("embedded_wallet_detail_DOCUMENT"))
        onNode(hasText("ORDER-DOC-123") and documentPane).assertDoesNotExist()
        onNode(hasText("••••••••") and hasTestTag("sensitive_field_value") and documentPane).performScrollTo().assertIsDisplayed()
        onNode(hasContentDescription("Show") and documentPane).performScrollTo().performClick()
        onNode(hasText("ORDER-DOC-123") and hasTestTag("sensitive_field_value") and
            hasAnyAncestor(hasTestTag("embedded_wallet_detail_DOCUMENT"))).performScrollTo().assertExists()
        onNodeWithTag("embedded_wallet_detail_back").performClick()
        awaitAbsent("embedded_wallet_detail_DOCUMENT")
        stackNext()
        onNodeWithTag("wallet_stack_position").assertTextEquals("2 / 3")
        onNodeWithTag("wallet_stack_card_${f.walletIds.getValue("BANK_CARD")}").performClick()
        awaitTag("embedded_wallet_detail_BANK_CARD")
        onNodeWithTag("embedded_wallet_detail_back").performClick()
        awaitAbsent("embedded_wallet_detail_BANK_CARD")
        stackNext()
        onNodeWithTag("wallet_stack_position").assertTextEquals("3 / 3")
        onNodeWithTag("wallet_stack_card_${f.walletIds.getValue("ADDRESS")}").assertExists()
        onNodeWithTag("wallet_stack_collapse").performClick()
        mainClock.advanceTimeBy(500)
        awaitAbsent("wallet_stack_browser")
        assertEquals(PARENT, f.state.selectedEntryId)
        assertNull(f.state.secondaryDetailItemId)
        assertFalse(f.state.isSecondaryEditorOpen)
        f.assertUnchanged()
    }

    @Test fun noteSectionShowsEmbeddedThenBoundThenShortAndEmbeddedBackPreservesEverySource() = withScreen { f ->
        scrollTo(section("NOTES"))
        onNodeWithTag(section("NOTES")).performScrollTo()
        val embedded = onNodeWithTag("password_detail_embedded_note").fetchSemanticsNode().boundsInRoot
        val bound = onNodeWithTag("password_detail_bound_note").fetchSemanticsNode().boundsInRoot
        val short = onNodeWithTag("password_detail_short_note").fetchSemanticsNode().boundsInRoot
        assertTrue(embedded.height > 0 && bound.height > 0 && short.height > 0)
        assertTrue(embedded.bottom <= bound.top && bound.bottom <= short.top,
            "The rendered note children must be embedded, bound, then short")
        onNode(hasText("Embedded ordered note") and hasAnyAncestor(hasTestTag("password_detail_embedded_note"))).assertExists()
        onNode(hasText("Bound original note") and hasAnyAncestor(hasTestTag("password_detail_bound_note"))).assertExists()
        onNode(hasText("Short parent note") and hasAnyAncestor(hasTestTag("password_detail_short_note"))).assertExists()
        onNodeWithTag("password_embedded_note_preview").performClick()
        awaitTag("embedded_wallet_detail_NOTE")
        onNode(hasText("Independent embedded body") and hasAnyAncestor(hasTestTag("embedded_wallet_detail_NOTE"))).assertExists()
        onNode(hasContentDescription("Edit") and hasAnyAncestor(hasTestTag("embedded_wallet_detail_NOTE"))).assertDoesNotExist()
        onNode(hasContentDescription("Back") and hasAnyAncestor(hasTestTag("embedded_wallet_detail_NOTE"))).performClick()
        awaitAbsent("embedded_wallet_detail_NOTE")
        onNodeWithTag(section("NOTES")).assertExists()
        onNode(hasText("Bound original note") and hasAnyAncestor(hasTestTag("password_detail_bound_note"))).assertExists()
        assertEquals(PARENT, f.state.selectedEntryId)
        assertNull(f.state.secondaryDetailItemId)
        f.assertUnchanged()
    }

    @Test fun unreadableCredentialAndContentMetadataRemainVisibleInPlaceWithoutOrderRewrite() = withScreen(broken = true) { f ->
        assertEquals(listOf(PRIMARY, section("NOTES"), section(BLOCK_TOKEN), section("DOCUMENT"),
            section("CUSTOM_FIELDS"), section("ATTACHMENTS")), renderedOrder())
        scrollTo(PRIMARY)
        onNode(hasText("This account group cannot be read. The original data is preserved.") and
            hasAnyAncestor(hasTestTag(PRIMARY))).assertExists()
        onNode(hasText("primary-user") and hasAnyAncestor(hasTestTag(PRIMARY))).assertExists()
        onNode(hasText("additional-user") and hasAnyAncestor(hasTestTag(PRIMARY))).assertExists()
        scrollTo(section(BLOCK_TOKEN))
        onNode(hasText("Unsupported content") and hasAnyAncestor(hasTestTag(section(BLOCK_TOKEN)))).assertExists()
        scrollTo(section("DOCUMENT"))
        onNode(hasText("Original content preserved. Open with a compatible version to edit.") and
            hasAnyAncestor(hasTestTag(section("DOCUMENT")))).assertExists()
        onNodeWithTag("password_wallet_stack").assertDoesNotExist()
        onNodeWithTag("password_wallet_cover").assertDoesNotExist()
        scrollTo(section("ATTACHMENTS"))
        val ordinary = f.beforeEntries.single { it.id == PARENT }.attachments.single { it.fileName == "ordinary-parent.txt" }
        assertTrue(ordinary.id.startsWith("wallet-"), "Exercise the shared draft-id prefix with an ordinary attachment")
        onNodeWithTag("attachment_tile_${ordinary.id}").assertIsDisplayed().performClick()
        awaitTag("attachment_preview_text")
        onNodeWithTag("attachment_preview_text").assertTextEquals("ordinary parent attachment")
        onNodeWithTag("attachment_preview_close").performClick()
        awaitAbsent("attachment_preview")
        onNodeWithContentDescription("Edit").assertDoesNotExist()
        f.assertUnchanged()
        val parent = runBlocking { f.vault.getAll().single { it.id == PARENT } }
        assertEquals(ORDER, parent.customFields.single { it.title == EntryContentFields.ORDER }.value)
        assertEquals("{future block v9}", parent.customFields.single { it.title == PasswordContentBlocks.PREFIX + BLOCK_ID }.value)
        assertEquals("{future wallet v9}", parent.customFields.single { it.title == "monica.content.wallet.document" }.value)
    }

    /** Traverse the real viewport in small steps and record first visible wrapper order. */
    private fun ComposeUiTest.renderedOrder(): List<String> {
        val list = onNodeWithTag("password_detail_list")
        list.performScrollToIndex(0)
        val observed = linkedSetOf<String>()
        val wrapper = SemanticsMatcher("rendered password content wrapper") { node ->
            val tag = node.config.getOrNull(SemanticsProperties.TestTag).orEmpty()
            tag == PRIMARY || tag.startsWith("password_detail_section_")
        }
        repeat(100) {
            val viewport = list.fetchSemanticsNode().boundsInRoot
            onAllNodes(wrapper).fetchSemanticsNodes().filter { node ->
                val bounds = node.boundsInRoot
                bounds.height > 0 && bounds.bottom > viewport.top && bounds.top < viewport.bottom
            }.sortedBy { it.boundsInRoot.top }.forEach { observed += it.config[SemanticsProperties.TestTag] }
            val before = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 180f) }
            waitForIdle()
            val after = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            if (after == before) return observed.toList()
        }
        error("The password detail list did not reach its end")
    }
    private fun ComposeUiTest.scrollTo(tag: String) {
        onNodeWithTag("password_detail_list").performScrollToNode(hasTestTag(tag))
        onNodeWithTag(tag).assertExists()
        waitForIdle()
    }
    private fun ComposeUiTest.dismissSheet() {
        onNodeWithTag("desktop-modal-close").assertIsDisplayed().performClick()
        mainClock.advanceTimeBy(500); waitForIdle()
    }
    private fun ComposeUiTest.stackNext() {
        val next = onNodeWithTag("wallet_stack_scroll").fetchSemanticsNode()
            .config[SemanticsActions.CustomActions].single { it.label == "Next card" }
        runOnIdle { assertTrue(next.action()) }
        mainClock.advanceTimeBy(1_000); waitForIdle()
    }
    private fun ComposeUiTest.awaitTag(tag: String) = await(hasTestTag(tag))
    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 15_000) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.awaitAbsent(tag: String) = waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }

    private fun withScreen(broken: Boolean = false, block: ComposeUiTest.(Fixture) -> Unit) {
        Fixture().use { f ->
            runBlocking { f.seed(broken) }
            runDesktopComposeUiTest(width = 1180, height = 1100) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { VaultAppState(f.vault, scope, System::currentTimeMillis) }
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
                block(f)
            }
        }
    }

    private class Fixture : AutoCloseable {
        val directory = Files.createTempDirectory("monica-password-detail-order-").toFile()
        val vaultFile = File(directory, "vault.mkv")
        val blobDirectory = File(directory, "attachments")
        val blobs = JvmFileAttachmentBlobStorage(blobDirectory)
        val vault = newService()
        val previousLocale = Locale.getDefault()
        val walletIds = mutableMapOf<String, String>()
        val expectedAttachmentContents = mutableMapOf<String, String>()
        lateinit var state: VaultAppState
        lateinit var beforeVault: ByteArray
        lateinit var beforeFiles: Map<String, ByteArray>
        lateinit var beforeEntries: List<VaultEntry>
        lateinit var beforeItems: List<VaultSecureItem>
        init { Locale.setDefault(Locale.US) }
        fun newService() = SecureVaultService(JvmFileVaultStorage(vaultFile), JvmVaultCrypto(10_000), blobs,
            workerContext = Dispatchers.IO.limitedParallelism(1))

        suspend fun seed(broken: Boolean) {
            val seeder = newService()
            try {
                assertIs<VaultCreateResult.Success>(seeder.create(MASTER))
                seeder.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true, language = "en"))
                val sources = listOf(
                    VaultSecureItem("order-bank", VaultSecureItemType.BANK_CARD, "Ordered bank",
                        bankCard = VaultBankCardData("4111111111111111", "Synthetic holder", "12", "2030")),
                    VaultSecureItem("order-document", VaultSecureItemType.DOCUMENT, "Ordered document",
                        document = VaultDocumentData(VaultDocumentType.ID_CARD, "ORDER-DOC-123", "Synthetic holder")),
                    VaultSecureItem("order-address", VaultSecureItemType.BILLING_ADDRESS, "Ordered address",
                        billingAddress = VaultBillingAddressData(streetAddress = "42 Order Street")),
                    VaultSecureItem("order-note", VaultSecureItemType.NOTE, "Embedded ordered note", note = VaultNoteData("Independent embedded body")))
                val copies = mutableListOf<PreparedLocalWalletCopy>()
                if (!broken) sources.forEach { source ->
                    val content = "synthetic ${source.id} attachment"
                    val file = seeder.createLocalWalletDraftAttachment(source.id, seeder.sessionGeneration,
                        content.encodeToByteArray(), "${source.id}.txt", "text/plain", null, 1)
                    expectedAttachmentContents[file.id] = content
                    seeder.saveSecureItem(source.copy(attachments = listOf(file)), 2)
                    val saved = seeder.getSecureItems().single { it.id == source.id }
                    val copy = seeder.prepareLocalEmbeddedWalletCopy(saved, OWNER, seeder.sessionGeneration, 3)
                    copies += copy
                    expectedAttachmentContents[copy.attachments.single().id] = content
                    val raw = Json.parseToJsonElement(copy.snapshotJson).jsonObject
                    val kind = raw.getValue("kind").jsonPrimitive.content
                    walletIds[kind] = "embedded:$PARENT:$kind:${raw.getValue("id").jsonPrimitive.content}"
                }
                seeder.saveSecureItem(VaultSecureItem("bound-original", VaultSecureItemType.NOTE, "Bound original note",
                    note = VaultNoteData("Bound original body")), 3)
                val ordinary = seeder.createLocalWalletDraftAttachment(OWNER, seeder.sessionGeneration,
                    "ordinary parent attachment".encodeToByteArray(), "ordinary-parent.txt", "text/plain", null, 3)
                expectedAttachmentContents[ordinary.id] = "ordinary parent attachment"
                val sharedFields = listOf(field(EntryContentFields.ORDER, ORDER), field("Question", "ordinary custom answer")) +
                    copies.mapIndexed { index, copy -> VaultCustomField("wallet-$index", copy.fieldName, copy.snapshotJson, isProtected = true) }
                val commonFields = PasswordContentBlocks.put(sharedFields, PasswordContentBlocks.Block(BLOCK_ID, buildJsonObject {
                    put("version", 1); put("id", BLOCK_ID); put("kind", "API_KEY"); put("title", "Ordered API block")
                    put("data", buildJsonObject { put("key", "synthetic-api-key"); put("url", "https://api.invalid.test/ordered") })
                }))
                val groups = listOf(
                    ProjectCredentialGroup.Group(GROUP_A, "Primary account", "primary-user", listOf(ProjectCredentialGroup.Password(PASSWORD_A, "Primary-Synthetic-Secret!"))),
                    ProjectCredentialGroup.Group(GROUP_B, "Additional account", "additional-user", listOf(ProjectCredentialGroup.Password(PASSWORD_B, "Additional-Synthetic-Secret!"))))
                val entries = ProjectCredentialGroup.rows(groups).mapIndexed { index, row ->
                    val metadata = ProjectCredentialGroup.put(commonFields, row.metadata.forProject(PROJECT))
                    VaultEntry(if (index == 0) PARENT else "order-additional-row", "Ordered synthetic project", row.username, row.password.value,
                        notes = "Short parent note", boundNoteId = "bound-original", passwordGroupId = PROJECT,
                        attachments = copies.flatMap { it.attachments } + ordinary,
                        customFields = metadata)
                }
                seeder.savePasswordProject(entries, emptySet(), 5, expectedEntries = emptyList(),
                    attachmentDraftOwners = entries.associate { it.id to OWNER })
                if (broken) {
                    // Persist valid attachment ownership first. The generic legacy-row path then
                    // seeds retained opaque metadata without asking the editor to create it.
                    seeder.getAll().forEach { saved ->
                        val opaque = saved.customFields.filterNot { it.title.startsWith(PasswordContentBlocks.PREFIX + BLOCK_ID) }
                            .map { if (saved.id == "order-additional-row" && it.title == ProjectCredentialGroup.FIELD) it.copy(value = "{future credential v9}") else it } +
                            listOf(field(PasswordContentBlocks.PREFIX + BLOCK_ID, "{future block v9}"),
                                field("monica.content.wallet.document", "{future wallet v9}"))
                        seeder.saveEntry(saved.copy(customFields = opaque), 6)
                    }
                }
            } finally { seeder.close() }
        }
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
                val attachments = (beforeEntries.flatMap { it.attachments } + beforeItems.flatMap { it.attachments }).distinctBy { it.id }
                assertEquals(expectedAttachmentContents.keys, attachments.mapTo(mutableSetOf()) { it.id })
                attachments.forEach { attachment ->
                    val actual = cold.readAttachmentContent(attachment.id)
                    try { assertContentEquals(expectedAttachmentContents.getValue(attachment.id).encodeToByteArray(), actual, attachment.id) }
                    finally { actual.fill(0) }
                }
            } finally { cold.close() }
        }
        override fun close() {
            vault.close(); Locale.setDefault(previousLocale)
            check(directory.name.startsWith("monica-password-detail-order-")); directory.deleteRecursively()
        }
    }

    private companion object {
        const val MASTER = "Password-Detail-Order-Synthetic-Master!"
        const val PARENT = "order-parent"
        const val OWNER = "order-parent-editor"
        const val PRIMARY = "password_detail_primary_credential"
        const val PROJECT = "10000000-0000-4000-8000-000000000021"
        const val GROUP_A = "20000000-0000-4000-8000-000000000021"
        const val GROUP_B = "20000000-0000-4000-8000-000000000022"
        const val PASSWORD_A = "30000000-0000-4000-8000-000000000021"
        const val PASSWORD_B = "30000000-0000-4000-8000-000000000022"
        const val BLOCK_ID = "40000000-0000-4000-8000-000000000021"
        const val CREDENTIAL_B = "CREDENTIAL:$GROUP_B"
        const val BLOCK_TOKEN = "BLOCK:$BLOCK_ID"
        const val ORDER = "NOTES,$CREDENTIAL_B,$BLOCK_TOKEN,DOCUMENT,CUSTOM_FIELDS,PAYMENT,ATTACHMENTS,CONTACT,FUTURE_SECTION"
        fun section(token: String) = "password_detail_section_$token"
        fun field(title: String, value: String) = VaultCustomField("field-$title", title, value, isProtected = false)
    }
}
