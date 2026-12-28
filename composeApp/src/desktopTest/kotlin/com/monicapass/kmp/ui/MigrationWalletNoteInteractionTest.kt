package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.secondary.NoteVaultScreen
import com.monicapass.kmp.ui.secondary.NoteEditor
import com.monicapass.kmp.ui.secondary.WalletVaultScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlin.coroutines.CoroutineContext
import kotlin.test.*

/** Real page components/state/service on Compose Desktop; only temporary synthetic vaults. */
@OptIn(ExperimentalTestApi::class)
class MigrationWalletNoteInteractionTest {
    @Test fun passTemplatesSaveWithTitleOnlyAndColdReadRetainsTheirType() =
        withPage(VaultDestination.WALLET) { state, directory ->
            listOf("Membership card" to "MEMBERSHIP", "Rewards card" to "REWARDS", "Travel pass" to "TRAVEL").forEach { (label, template) ->
                runOnIdle { state.openSecondaryEditor(null) }
                awaitField("Card Name")
                onNode(hasText("Bank Card") and hasClickAction()).performClick()
                onNodeWithText(label).performClick()
                awaitField("Title")
                field("Title").performTextInput("Synthetic $label")
                onNodeWithContentDescription("Save").performClick()
                waitUntil(timeoutMillis = 15_000) { !state.isSecondaryEditorOpen && !state.editorSaveBusy }
                assertNull(state.operationError)
                val stored = cold(directory).first.single { it.document?.walletTemplate == template }
                assertEquals("Synthetic $label", stored.title)
                assertEquals("", stored.document?.documentNumber)
            }
            assertEquals(3, cold(directory).first.size)
        }

    @Test fun ordinaryDocumentStillNeedsANumberBeforeItCanSave() =
        withPage(VaultDestination.WALLET) { state, directory ->
            runOnIdle { state.openSecondaryEditor(null) }
            awaitField("Card Name")
            onNode(hasText("Bank Card") and hasClickAction()).performClick()
            onNodeWithText("ID").performClick()
            awaitField("Title")
            field("Title").performTextInput("Incomplete identity document")
            onNodeWithContentDescription("Save").performClick()
            waitForIdle()
            assertTrue(state.isSecondaryEditorOpen)
            assertTrue(cold(directory).first.isEmpty())
        }

    @Test fun bankExpirySelectionEditPreservesCursorAndColdReadValue() =
        withPage(VaultDestination.WALLET, listOf(bank())) { state, directory ->
            runOnIdle { state.openSecondaryEditor("bank") }
            awaitField("Card Name")
            field("Expiry").performScrollTo().performTextReplacement("073")
            field("Expiry").assertTextContains("07/3")
            field("Expiry").assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(4)))
            field("Expiry").performTextInputSelection(TextRange(0, 2))
            field("Expiry").performTextInput("09")
            field("Expiry").assertTextContains("09/3")
            field("Expiry").assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(2)))
            field("Expiry").performTextInputSelection(TextRange(3, 4))
            field("Expiry").performTextInput("2031")
            field("Expiry").assertTextContains("09/2031")
            onNodeWithContentDescription("Save").performClick()
            waitUntil(timeoutMillis = 15_000) { !state.isSecondaryEditorOpen && !state.editorSaveBusy }
            val stored = cold(directory).first.single().bankCard
            assertEquals("09", stored?.expiryMonth)
            assertEquals("2031", stored?.expiryYear)
        }

    @Test fun openingAndSavingLegacyExpiryDoesNotNormalizeStoredSpelling() =
        withPage(VaultDestination.WALLET, listOf(bank().let { it.copy(bankCard = it.bankCard!!.copy(expiryMonth = "7", expiryYear = "30")) })) { state, directory ->
            runOnIdle { state.openSecondaryEditor("bank") }
            awaitField("Card Name")
            field("Expiry").performScrollTo().assertTextContains("7/30")
            onNodeWithContentDescription("Save").performClick()
            waitUntil(timeoutMillis = 15_000) { !state.isSecondaryEditorOpen && !state.editorSaveBusy }
            val stored = cold(directory).first.single().bankCard
            assertEquals("7", stored?.expiryMonth)
            assertEquals("30", stored?.expiryYear)
        }

    @Test fun walletSectionBackRetainsParentDraftAndMainCancelKeepsSavedRecord() =
        withPage(VaultDestination.WALLET, listOf(bank())) { state, directory ->
            runOnIdle { state.openSecondaryEditor("bank") }
            awaitField("Card Name")
            openWalletNotes()
            field("Notes").performTextReplacement("Uncommitted child notes")
            dialogBack()
            openWalletNotes()
            field("Notes").assertTextContains("Uncommitted child notes")
            dialogBack()
            onNodeWithContentDescription("Back").performClick()
            waitUntil(timeoutMillis = 10_000) { !state.isSecondaryEditorOpen }
            val stored = cold(directory).first.single()
            assertEquals("Saved notes", stored.notes)
            assertEquals("4111111111111111", stored.bankCard?.cardNumber)
            assertTrue(cold(directory).second.isEmpty())
        }

    @Test fun walletSectionBackThenMainSavePublishesTheRetainedDraft() =
        withPage(VaultDestination.WALLET, listOf(bank())) { state, directory ->
            runOnIdle { state.openSecondaryEditor("bank") }
            awaitField("Card Name")
            openWalletNotes()
            field("Notes").performTextReplacement("Committed child notes")
            dialogBack()
            onNodeWithContentDescription("Save").performClick()
            waitUntil(timeoutMillis = 15_000) { !state.isSecondaryEditorOpen && !state.editorSaveBusy }
            assertNull(state.operationError)
            val stored = cold(directory).first.single()
            assertEquals("Committed child notes", stored.notes)
            assertEquals("4111111111111111", stored.bankCard?.cardNumber)
        }

    @Test fun noteBackPersistsEncryptedDraftAndRestoreThenSaveConsumesIt() =
        withPage(VaultDestination.NOTES) { state, directory ->
            runOnIdle { state.openSecondaryEditor(null) }
            awaitField("Title")
            field("Title").performTextInput("Restorable synthetic note")
            field("Write something...").performTextInput("Unsaved body before Back")
            onNodeWithContentDescription("Back").performClick()
            waitUntil(timeoutMillis = 15_000) { !state.isSecondaryEditorOpen }
            val before = cold(directory)
            assertTrue(before.first.isEmpty(), "Back must not publish a note")
            assertEquals("Unsaved body before Back", before.second.single().item.note?.content)
            assertFalse(File(directory, "vault.mkv").readBytes().decodeToString().contains("Unsaved body before Back"))

            runOnIdle { state.openSecondaryEditor(null) }
            awaitNode(hasText("Restore unsaved note?"))
            onNodeWithText("Restore").performClick()
            awaitNode(hasText("Unsaved body before Back") and hasSetTextAction())
            field("Restorable synthetic note").assertTextContains("Restorable synthetic note")
            onNodeWithContentDescription("Save").performClick()
            waitUntil(timeoutMillis = 15_000) { !state.isSecondaryEditorOpen && !state.editorSaveBusy }
            mainClock.advanceTimeBy(2_500)
            waitForIdle()
            val after = cold(directory)
            assertEquals("Unsaved body before Back", after.first.single().note?.content)
            assertTrue(after.second.isEmpty(), "Save/dispose must consume the draft without rebuilding it")
        }

    @Test fun noteFullscreenSaveStaysInEditorWithoutRebuildingDraftAndFurtherChangesSurviveBack() =
        withPage(VaultDestination.NOTES) { state, directory ->
            runOnIdle { state.openSecondaryEditor(null) }
            awaitField("Title")
            field("Title").performTextInput("Fullscreen synthetic note")
            field("Write something...").performTextInput("Published body")
            onNodeWithContentDescription("Edit full screen").performClick()
            mainClock.advanceTimeBy(400)
            onNodeWithContentDescription("Save").performClick()
            waitUntil(timeoutMillis = 15_000) { state.secondaryEditorItemId != null && !state.editorSaveBusy }
            assertTrue(state.isSecondaryEditorOpen)
            awaitNode(hasContentDescription("Edit full screen"))
            onNodeWithText("New Note").assertIsDisplayed()
            mainClock.advanceTimeBy(2_500)
            waitForIdle()
            val saved = cold(directory)
            assertEquals("Published body", saved.first.single().note?.content)
            assertTrue(saved.second.isEmpty(), "Freshly loaded published note must not schedule a draft")

            field("Published body").performTextReplacement("Further unsaved changes")
            onNodeWithContentDescription("Back").performClick()
            waitUntil(timeoutMillis = 15_000) { !state.isSecondaryEditorOpen }
            val afterBack = cold(directory)
            assertEquals("Published body", afterBack.first.single().note?.content)
            assertEquals("Further unsaved changes", afterBack.second.single().item.note?.content)
            runOnIdle { state.openSecondaryEditor(afterBack.first.single().id) }
            awaitNode(hasText("Further unsaved changes") and hasSetTextAction())
            onNodeWithText("Restore unsaved note?").assertDoesNotExist()
        }

    @Test fun existingNoteSaveAndStayUsesTheNewPublishedBaselineForFurtherEdits() =
        withPage(VaultDestination.NOTES, listOf(note())) { state, directory ->
            runOnIdle { state.openSecondaryEditor("note") }
            awaitNode(hasText("Original body") and hasSetTextAction())
            field("Original body").performTextReplacement("Published replacement")
            onNodeWithContentDescription("Edit full screen").performClick()
            mainClock.advanceTimeBy(400)
            onNodeWithContentDescription("Save").performClick()
            waitUntil(timeoutMillis = 15_000) {
                state.secureItems.single().note?.content == "Published replacement" && !state.editorSaveBusy
            }
            assertTrue(state.isSecondaryEditorOpen)
            awaitNode(hasContentDescription("Edit full screen"))
            mainClock.advanceTimeBy(2_500)
            waitForIdle()
            assertTrue(cold(directory).second.isEmpty())

            field("Published replacement").performTextReplacement("Original body")
            onNodeWithContentDescription("Back").performClick()
            waitUntil(timeoutMillis = 15_000) { !state.isSecondaryEditorOpen }
            val afterBack = cold(directory)
            assertEquals("Published replacement", afterBack.first.single().note?.content)
            assertEquals("Original body", afterBack.second.single().item.note?.content)
        }

    @Test fun revertingAnAutosavedNoteEditRemovesTheStaleDraftBeforeBack() =
        withPage(VaultDestination.NOTES, listOf(note())) { state, directory ->
            runOnIdle { state.openSecondaryEditor("note") }
            awaitNode(hasText("Original body") and hasSetTextAction())
            field("Original body").performTextReplacement("Temporary edit")
            mainClock.advanceTimeBy(2_500)
            waitUntil(timeoutMillis = 15_000) { state.noteDraft("note")?.item?.note?.content == "Temporary edit" }
            field("Temporary edit").performTextReplacement("Original body")
            onNodeWithContentDescription("Back").performClick()
            waitUntil(timeoutMillis = 15_000) { !state.isSecondaryEditorOpen }
            val afterBack = cold(directory)
            assertEquals("Original body", afterBack.first.single().note?.content)
            assertTrue(afterBack.second.isEmpty())
        }

    @Test fun lockingWhileTheSaveDraftWorkerIsQueuedPreservesTheLastInput() {
        val worker = PausableVaultDispatcher()
        try {
            withPage(VaultDestination.NOTES, workerContext = worker) { state, directory ->
                runOnIdle { state.openSecondaryEditor(null) }
                awaitField("Title")
                field("Title").performTextInput("Pending save note")
                field("Write something...").performTextInput("Last input before immediate lock")
                runOnIdle { worker.pause() }
                onNodeWithContentDescription("Save").performClick()
                waitUntil(timeoutMillis = 10_000) { worker.queuedCount > 0 }
                waitForIdle()
                runOnIdle { state.lock() }
                assertFalse(state.isUnlocked)
                worker.resume()
                runOnIdle { state.unlock(MASTER) }
                waitUntil(timeoutMillis = 15_000) { state.isUnlocked && !state.isBusy }
                val reopened = cold(directory)
                assertTrue(reopened.first.isEmpty(), "A queued Save must not publish after session revocation")
                assertEquals("Pending save note", reopened.second.single().item.title)
                assertEquals("Last input before immediate lock", reopened.second.single().item.note?.content)
            }
        } finally { worker.resume() }
    }

    private fun ComposeUiTest.openWalletNotes() {
        onNodeWithTag("wallet_editor_list").performScrollToNode(hasText("Notes"))
        onNodeWithText("Notes").performScrollTo().performClick()
        awaitField("Notes")
    }

    private fun ComposeUiTest.dialogBack() {
        onNode(hasContentDescription("Back") and hasAnyAncestor(isDialog()), useUnmergedTree = true).performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
    }

    private fun ComposeUiTest.awaitField(label: String) = awaitNode(hasSetTextAction() and hasText(label))
    private fun ComposeUiTest.field(label: String) = onNode(hasSetTextAction() and hasText(label))
    private fun ComposeUiTest.awaitNode(matcher: SemanticsMatcher) {
        waitUntil(timeoutMillis = 15_000) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun withPage(destination: VaultDestination, seed: List<VaultSecureItem> = emptyList(),
        workerContext: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
        block: ComposeUiTest.(VaultAppState, File) -> Unit) {
        val directory = Files.createTempDirectory("monica-migration-wallet-note-").toFile()
        val previousLocale = Locale.getDefault()
        val service = newService(directory, workerContext)
        try {
            Locale.setDefault(Locale.US)
            runBlocking {
                assertIs<VaultCreateResult.Success>(service.create(MASTER))
                seed.forEach { service.saveSecureItem(it, 1) }
                service.lock()
            }
            runDesktopComposeUiTest(width = 480, height = 960) {
                var captured: VaultAppState? = null
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { VaultAppState(service, scope, System::currentTimeMillis) }
                    captured = state
                    LaunchedEffect(state) { state.initialize(); state.unlock(MASTER) }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) {
                        MonicaTheme(VaultThemeMode.LIGHT) {
                            Surface(Modifier.fillMaxSize()) {
                                if (state.isUnlocked) {
                                    if (destination == VaultDestination.WALLET) WalletVaultScreen(state)
                                    else if (state.isSecondaryEditorOpen) {
                                        // These migration tests exercise the standalone editor's Back/fullscreen contract.
                                        // DesktopNoteWorkspaceInteractionTest covers the desktop workspace and its save/close behavior.
                                        val startedWithExistingNote = remember { state.secondaryEditorItemId != null }
                                        key(state.secondaryEditorItemId) {
                                            NoteEditor(
                                                item = state.secureItems.firstOrNull { it.id == state.secondaryEditorItemId },
                                                startedWithExistingNote = startedWithExistingNote,
                                                state = state, createId = state::createItemId,
                                                onBack = state::closeSecondaryEditor,
                                                onSave = { state.saveSecureItem(it) },
                                                onSaveAndStay = { state.saveSecureItem(it, closeEditorAfterSave = false) },
                                            )
                                        }
                                    } else NoteVaultScreen(state)
                                }
                            }
                        }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { captured?.isInitialized == true && captured?.isUnlocked == true }
                val state = checkNotNull(captured)
                runOnIdle { state.selectDestination(destination) }
                try { block(state, directory) }
                catch (failure: Throwable) {
                    runCatching { println(onRoot(useUnmergedTree = true).printToString()) }
                    throw failure
                }
            }
        } finally {
            service.close()
            Locale.setDefault(previousLocale)
            check(directory.name.startsWith("monica-migration-wallet-note-"))
            directory.deleteRecursively()
        }
    }

    private fun cold(directory: File): Pair<List<VaultSecureItem>, List<VaultNoteDraft>> = runBlocking {
        val coldService = newService(directory)
        try {
            assertIs<VaultOpenResult.Success>(coldService.unlock(MASTER))
            coldService.getSecureItems() to coldService.getNoteDrafts()
        } finally { coldService.close() }
    }

    private fun newService(directory: File, workerContext: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)) = SecureVaultService(
        JvmFileVaultStorage(File(directory, "vault.mkv")), JvmVaultCrypto(),
        JvmFileAttachmentBlobStorage(File(directory, "attachments")),
        workerContext = workerContext,
    )

    private class PausableVaultDispatcher : CoroutineDispatcher() {
        private val delegate = Dispatchers.IO.limitedParallelism(1)
        private val guard = Any()
        private val queued = java.util.ArrayDeque<Pair<CoroutineContext, Runnable>>()
        private var paused = false
        val queuedCount: Int get() = synchronized(guard) { queued.size }
        fun pause() = synchronized(guard) { paused = true }
        fun resume() = synchronized(guard) {
            paused = false
            while (queued.isNotEmpty()) {
                val (context, block) = queued.removeFirst()
                delegate.dispatch(context, block)
            }
        }
        override fun dispatch(context: CoroutineContext, block: Runnable) = synchronized(guard) {
            if (paused) queued.addLast(context to block) else delegate.dispatch(context, block)
        }
    }

    private fun bank() = VaultSecureItem("bank", VaultSecureItemType.BANK_CARD, "Synthetic card",
        bankCard = VaultBankCardData("4111111111111111", "Synthetic holder", "12", "2030"), notes = "Saved notes")
    private fun note() = VaultSecureItem("note", VaultSecureItemType.NOTE, "Synthetic note", note = VaultNoteData("Original body"))
    private companion object { const val MASTER = "Migration-Synthetic-Master-2026!" }
}
