package com.monicapass.kmp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.password.PasswordEditorPane
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.vault.*
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

/** Actual editor/selector actions with synthetic PNG/file bytes and encrypted cold reopening. */
@OptIn(ExperimentalTestApi::class)
class MigrationEmbeddedWalletCopyInteractionTest {
    @Test fun sourceSelectionCopiesCompleteNoteAndParentSaveColdReadsEveryAsset() {
        MigrationInteractionFixture().use { fixture ->
            val source = seed(fixture, lock = true)
            lateinit var state: VaultAppState
            runDesktopComposeUiTest(width = 1180, height = 900) {
                passwordScreen(fixture) { state = it }
                startPassword("Copied note parent")
                copyNote(source.item)
                awaitCopiedNote(source.item)
                onNodeWithTag("content_detail_back").performClick()
                onNodeWithTag("password_editor_save").performClick()
                waitUntil(timeoutMillis = 30_000) { !state.isAddDialogOpen && state.entries.size == 1 }
                assertNull(state.operationError)
                cold(fixture) { service ->
                    val row = service.getAll().single()
                    assertEquals("Copied note parent", row.title)
                    assertCopiedNote(service, row, source)
                    assertEquals(source.item, service.getSecureItems().single())
                }
            }
        }
    }

    @Test fun copyingThenCancellingParentKeepsExactVaultAndOnlySourceAssetFiles() {
        MigrationInteractionFixture().use { fixture ->
            val source = seed(fixture, lock = true)
            lateinit var state: VaultAppState
            runDesktopComposeUiTest(width = 1180, height = 900) {
                passwordScreen(fixture) { state = it }
                await(hasContentDescription("Add Password"))
                val before = fixture.vaultFile.readBytes()
                val sourceFiles = fileSnapshot(fixture)
                startPassword("Cancelled copied note")
                copyNote(source.item)
                awaitCopiedNote(source.item)
                waitUntil(timeoutMillis = 15_000) { fileNames(fixture).size == sourceFiles.size + 2 }
                assertContentEquals(before, fixture.vaultFile.readBytes())
                onNodeWithTag("content_detail_back").performClick()
                onNodeWithContentDescription("Back").performClick()
                assertFalse(state.isAddDialogOpen, "Parent Back must synchronously close its editor")
                waitUntil(timeoutMillis = 15_000) { fileNames(fixture) == sourceFiles.keys }
                assertFileBytes(sourceFiles, fileSnapshot(fixture))
                assertContentEquals(before, fixture.vaultFile.readBytes())
                assertTrue(state.entries.isEmpty())
                cold(fixture) { service ->
                    assertTrue(service.getAll().isEmpty())
                    assertEquals(source.item, service.getSecureItems().single())
                    source.item.attachments.forEach { assertContentEquals(source.bytes.getValue(it.fileName), service.readAttachmentContent(it.id)) }
                }
            }
        }
    }

    @Test fun independentLateCopyStaysWithOriginalAccountOrIsDiscardedWhenThatAccountWasRemoved() {
        for (removeTarget in listOf(false, true)) MigrationInteractionFixture().use { fixture ->
            val source = seed(fixture, lock = false)
            val sourceFiles = fileSnapshot(fixture)
            val before = fixture.vaultFile.readBytes()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            var discarded = false
            var submitted: List<Pair<String?, PasswordEntryDraft>>? = null
            runDesktopComposeUiTest(width = 1180, height = 900) {
                setContent {
                    val scope = rememberCoroutineScope()
                    MaterialTheme {
                        PasswordEditorPane(entry = null, onBack = {}, onSave = { error("Expected independent submission") },
                            onGeneratePassword = { "synthetic-generated-password" }, appDiscoveryAvailable = false,
                            faviconDiscoveryAvailable = false, onDiscoverApps = { emptyList() }, onDiscoverFavicon = { null },
                            availableWalletItems = listOf(source.item), availableNotes = listOf(source.item),
                            onSaveIndependent = { drafts, baseline -> assertTrue(baseline.isEmpty()); submitted = drafts },
                            onPrepareWalletCopy = { selected, owner ->
                                val generation = fixture.service.sessionGeneration
                                started.complete(Unit)
                                release.await()
                                fixture.service.prepareLocalEmbeddedWalletCopy(selected, owner, generation, 20)
                            },
                            onDiscardWalletCopy = { copy -> fixture.service.discardLocalEmbeddedWalletCopy(copy); discarded = true },
                            onDiscardAttachmentDrafts = { owner -> scope.launch { fixture.service.discardSecureItemAttachmentDrafts(owner) } })
                    }
                }
                await(hasText("Title *") and hasSetTextAction())
                field("Title *").performTextInput("Independent copied note")
                field("Username").performTextInput("account-a")
                onNodeWithTag("password_independent_add").performClick()
                await(hasTestTag("independent_editor"))
                field("Username").performTextInput("account-b")
                copyNote(source.item)
                waitUntil(timeoutMillis = 15_000) { started.isCompleted }
                onNodeWithTag("content_detail_back").performClick()
                onNodeWithTag("independent_save").assertIsNotEnabled()
                onNodeWithTag("independent_picker").performClick()
                if (removeTarget) {
                    await(hasTestTag("independent_remove_1"))
                    onNodeWithTag("independent_remove_1").performClick()
                    await(hasTestTag("password_credential_remove_confirmation"))
                    onNode(hasText("Delete") and hasClickAction() and
                        hasAnyAncestor(hasTestTag("password_credential_remove_confirmation"))).performClick()
                } else {
                    await(hasTestTag("independent_choose_0"))
                    onNodeWithTag("independent_choose_0").performScrollTo().performClick()
                }
                waitUntil(timeoutMillis = 15_000) { onAllNodes(hasTestTag("password_credential_sheet")).fetchSemanticsNodes().isEmpty() }
                field("Username").assertTextContains("account-a")
                release.complete(Unit)
                waitUntil(timeoutMillis = 30_000) { onAllNodes(hasTestTag("independent_save") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
                if (removeTarget) {
                    assertTrue(discarded)
                    assertFileBytes(sourceFiles, fileSnapshot(fixture))
                } else assertFalse(discarded)
                assertContentEquals(before, fixture.vaultFile.readBytes())
                onNodeWithTag("independent_save").performClick()
                val drafts = assertNotNull(submitted)
                assertEquals(if (removeTarget) 1 else 2, drafts.size)
                val a = drafts.single { it.second.username == "account-a" }.second
                assertTrue(a.attachments.isEmpty())
                assertTrue(a.customFields.none { it.title == NOTE_FIELD })
                if (!removeTarget) {
                    val b = drafts.single { it.second.username == "account-b" }.second
                    assertEquals(2, b.attachments.size)
                    assertEquals(1, b.customFields.count { it.title == NOTE_FIELD })
                }
                // Persist the exact output of the real independent Save action before disposal can clean drafts.
                runBlocking {
                    val rows = drafts.map { (_, draft) -> draft.toEntry(null, 30, fixture.service::createEntryId) }
                    fixture.service.savePasswordProject(rows, emptySet(), 30, expectedEntries = emptyList(),
                        attachmentDraftOwners = rows.zip(drafts).associate { (row, input) -> row.id to input.second.attachmentDraftOwnerId!! },
                        acceptObservedCommit = true)
                }
                cold(fixture) { service ->
                    val rows = service.getAll()
                    assertEquals(if (removeTarget) setOf("account-a") else setOf("account-a", "account-b"), rows.map { it.username }.toSet())
                    val coldA = rows.single { it.username == "account-a" }
                    assertTrue(coldA.attachments.isEmpty())
                    assertTrue(coldA.customFields.none { it.title == NOTE_FIELD })
                    if (!removeTarget) assertCopiedNote(service, rows.single { it.username == "account-b" }, source)
                    assertEquals(source.item, service.getSecureItems().single())
                }
            }
        }
    }

    private fun ComposeUiTest.passwordScreen(fixture: MigrationInteractionFixture, publish: (VaultAppState) -> Unit) {
        setContent {
            val state = fixture.rememberState()
            publish(state)
            LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
            MaterialTheme { if (state.isUnlocked) PasswordVaultScreen(state) }
        }
    }

    private fun ComposeUiTest.startPassword(title: String) {
        await(hasContentDescription("Add Password"))
        onNodeWithContentDescription("Add Password").performClick()
        await(hasText("Title *") and hasSetTextAction())
        field("Title *").performTextInput(title)
    }

    private fun ComposeUiTest.copyNote(source: VaultSecureItem) {
        onNode(hasTestTag("password_content_editor") or hasTestTag("independent_editor"))
            .performScrollToNode(hasTestTag("password_content_add"))
        onNodeWithTag("password_content_add").performClick()
        await(hasTestTag("password_content_choose_NOTES"))
        onNodeWithTag("password_content_choose_NOTES").performScrollTo().performClick()
        await(hasTestTag("content_detail_NOTES"))
        onNodeWithTag("wallet_copy_open_NOTE").performScrollTo().performClick()
        await(hasTestTag("wallet_copy_source_${source.id}"))
        onNodeWithTag("wallet_copy_source_${source.id}").performScrollTo().performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasTestTag("wallet_copy_picker_NOTE")).fetchSemanticsNodes().isEmpty() }
    }

    private fun ComposeUiTest.awaitCopiedNote(source: VaultSecureItem) {
        await(hasText(source.title) and hasAnyAncestor(hasTestTag("content_detail_NOTES")))
        onNodeWithTag("wallet_copy_open_NOTE").assertIsEnabled()
    }

    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 30_000) {
        onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }
    private fun ComposeUiTest.field(label: String) = onNode(hasText(label) and hasSetTextAction())

    private data class Source(val item: VaultSecureItem, val bytes: Map<String, ByteArray>)

    private fun seed(fixture: MigrationInteractionFixture, lock: Boolean): Source = runBlocking {
        assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER))
        fixture.service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true, language = "en"))
        val image = BufferedImage(4, 3, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until image.height) for (x in 0 until image.width) image.setRGB(x, y, 0xff3070a0.toInt() xor (x * 257 + y))
        val png = ByteArrayOutputStream().use { output -> check(ImageIO.write(image, "png", output)); output.toByteArray() }
        val payloads = linkedMapOf("diagram.png" to png, "private.bin" to byteArrayOf(0, -1, 3, 17, 0, 92))
        val attachments = payloads.entries.mapIndexed { index, (name, bytes) ->
            val id = "note-source-file-$index"
            val blob = fixture.service.putAttachmentContent(id, bytes, "note-source")
            VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, name, if (name.endsWith("png")) "image/png" else "application/octet-stream",
                blob.plaintextSize, sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        }
        fixture.service.saveSecureItem(VaultSecureItem("note-source", VaultSecureItemType.NOTE, "Original complete note",
            note = VaultNoteData("# Original\n![diagram](monica-image://${attachments.first().id})\nPrivate text", listOf("original"), true),
            attachments = attachments), 2)
        val source = Source(fixture.service.getSecureItems().single(), payloads)
        if (lock) fixture.service.lock()
        source
    }

    private fun cold(fixture: MigrationInteractionFixture, body: suspend (SecureVaultService) -> Unit) = runBlocking<Unit> {
        val service = fixture.newService()
        try { assertIs<VaultOpenResult.Success>(service.unlock(MASTER)); body(service) } finally { service.close() }
    }

    private suspend fun assertCopiedNote(service: SecureVaultService, row: VaultEntry, source: Source) {
        val field = row.customFields.single { it.title == NOTE_FIELD }
        assertTrue(field.isProtected)
        val envelope = Json.parseToJsonElement(field.value).jsonObject
        val content = envelope.getValue("data").jsonObject.getValue("content").jsonPrimitive.content
        assertEquals(2, row.attachments.size)
        val ids = row.attachments.map { it.id }.toSet()
        assertTrue(ids.intersect(source.item.attachments.map { it.id }.toSet()).isEmpty())
        assertEquals(ids, envelope.getValue("assets").jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content }.toSet())
        val image = row.attachments.single { it.fileName == "diagram.png" }
        assertTrue("monica-image://${image.id}" in content)
        assertTrue("# Original" in content && "Private text" in content)
        row.attachments.forEach { assertContentEquals(source.bytes.getValue(it.fileName), service.readAttachmentContent(it.id)) }
    }

    private fun fileSnapshot(fixture: MigrationInteractionFixture): Map<String, ByteArray> =
        File(fixture.directory, "attachments").listFiles().orEmpty().filter(File::isFile).associate { it.name to it.readBytes() }

    // Reading every blob during cleanup can hold a Windows handle that denies deletion.
    // Observe directory entries first, then verify all retained encrypted bytes above.
    private fun fileNames(fixture: MigrationInteractionFixture): Set<String> =
        File(fixture.directory, "attachments").listFiles().orEmpty().filter(File::isFile).mapTo(mutableSetOf()) { it.name }

    private fun assertFileBytes(expected: Map<String, ByteArray>, actual: Map<String, ByteArray>) {
        assertEquals(expected.keys, actual.keys)
        expected.forEach { (name, bytes) -> assertContentEquals(bytes, actual.getValue(name), name) }
    }

    private companion object {
        const val MASTER = "Embedded-ui-synthetic-master-2026!"
        const val NOTE_FIELD = "monica.content.wallet.note"
    }
}
