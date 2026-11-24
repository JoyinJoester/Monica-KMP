package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.ui.MigrationInteractionFixture
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.password.*
import com.monicapass.kmp.ui.secondary.MigratedWalletDraftEditor
import com.monicapass.kmp.ui.secondary.WalletEditorAttachmentAccess
import com.monicapass.kmp.vault.VaultCreateResult
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

/** Short pointer gestures exercise the actual editors and their existing explicit-save callbacks. */
@OptIn(ExperimentalTestApi::class)
class DesktopEditorDragInteractionTest {
    @Test fun passwordContentHandleReordersWithoutEditingOrSavingTheCredential() {
        val original = VaultEntry("password", "Synthetic editor", "synthetic-user", "synthetic-password",
            notes = "Synthetic note", email = "synthetic@example.test")
        var saved: PasswordEntryDraft? = null
        withEditor(content = {
            PasswordEditorPane(original, {}, { saved = it }, { "generated" }, false, false, { emptyList() }, { null },
                reduceAnimations = true)
        }) { _, _ ->
            drag("password_editor", "NOTES", "CONTACT")
            assertNull(saved, "Dragging must not submit the editor")
            onNodeWithTag("password_editor_save").performClick()
            waitUntil { saved != null }
            val result = assertNotNull(saved)
            assertEquals(listOf("CONTACT", "NOTES"), EntryContentFields.order(result.customFields))
            assertEquals(original.username, result.username); assertEquals(original.password, result.password)
            assertEquals(original.notes, result.notes); assertEquals(original.email, result.email)
        }
    }

    @Test fun independentAccountHandleReordersOnlyItsDraftBeforeExplicitSave() {
        val draft = PasswordEntryDraft(title = "Synthetic independent", username = "account", password = "secret",
            notes = "Account note", email = "account@example.test")
        val original = IndependentCredentialSession(PasswordEntryDraft(title = draft.title),
            listOf(IndependentCredentialDraft(id = "account-a", draft = draft, attachmentOwner = "owner-a")), emptyList())
        var saved: List<Pair<String?, PasswordEntryDraft>>? = null
        withEditor(content = {
            IndependentCredentialEditor(original, {}, { values, _ -> saved = values }, { "generated" },
                false, false, { emptyList() }, { null }, UiCustomizationPreferences(), emptyList(), emptyList(),
                { "unused-id" }, { null }, { _, _ -> null }, {}, true, emptyList(), null, null, null, null, false)
        }) { _, _ ->
            drag("independent_editor", "NOTES", "CONTACT")
            assertNull(saved)
            assertTrue(EntryContentFields.order(original.accounts.single().draft.customFields).isEmpty())
            onNodeWithTag("independent_save").performClick()
            waitUntil { saved != null }
            val result = assertNotNull(saved).single().second
            assertEquals(listOf("CONTACT", "NOTES"), EntryContentFields.order(result.customFields))
            assertEquals(draft.username, result.username); assertEquals(draft.password, result.password)
            assertEquals(draft.notes, result.notes); assertEquals(draft.email, result.email)
        }
    }

    @Test fun walletSectionHandleReordersAndCancellationDoesNotCommit() {
        val original = VaultSecureItem("card", VaultSecureItemType.BANK_CARD, "Synthetic card", notes = "Card note",
            bankCard = VaultBankCardData("4111111111111111", "Synthetic holder", "12", "2030",
                customFields = listOf(VaultSecureField("Synthetic field", "unchanged")),
                editorSectionOrder = listOf("custom", "notes", "attachments")))
        var saved: VaultSecureItem? = null
        var cancelled by mutableStateOf(false)
        var generation by mutableIntStateOf(0)
        withEditor(content = { state ->
            key(generation) {
                if (!cancelled) MigratedWalletDraftEditor(original, "card-draft", state,
                    WalletEditorAttachmentAccess("card-draft", false, { null }, { null }, { null }, { _, _, _, _ -> null }),
                    { saved = it }, { cancelled = true })
            }
        }) { _, fixture ->
            val encryptedBefore = fixture.vaultFile.readBytes()
            drag("wallet_editor", "custom", "notes")
            assertNull(saved)
            onNodeWithContentDescription("Back").performClick()
            waitUntil { cancelled }
            assertNull(saved)
            assertContentEquals(encryptedBefore, fixture.vaultFile.readBytes())
            runOnIdle { generation++; cancelled = false }
            waitForIdle()
            onNodeWithTag("wallet_editor_drag_notes", useUnmergedTree = true).performScrollTo()
            assertTrue(onNodeWithTag("wallet_editor_content_custom").fetchSemanticsNode().boundsInRoot.top <
                onNodeWithTag("wallet_editor_content_notes").fetchSemanticsNode().boundsInRoot.top)
            drag("wallet_editor", "custom", "notes")
            onNodeWithContentDescription("Confirm").performClick()
            waitUntil { saved != null }
            val result = assertNotNull(saved)
            assertEquals(listOf("notes", "custom", "attachments"), result.bankCard!!.editorSectionOrder)
            assertEquals(original, result.copy(bankCard = result.bankCard!!.copy(editorSectionOrder = original.bankCard!!.editorSectionOrder)))
            assertContentEquals(encryptedBefore, fixture.vaultFile.readBytes(), "The parent owns persistence after draft confirmation")
        }
    }

    private fun ComposeUiTest.drag(prefix: String, first: String, second: String) {
        val firstHandle = "${prefix}_drag_$first"
        val secondHandle = "${prefix}_drag_$second"
        onNodeWithTag(secondHandle, useUnmergedTree = true).performScrollTo()
        waitForIdle()
        val start = onNodeWithTag(firstHandle, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center
        val target = onNodeWithTag(secondHandle, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center
        val before = onNodeWithTag("${prefix}_content_$second").fetchSemanticsNode().boundsInRoot.top
        val root = onNode(isRoot() and hasAnyDescendant(hasTestTag("desktop_editor_drag_root")))
        val autoAdvance = mainClock.autoAdvance
        mainClock.autoAdvance = false
        val startedAt = mainClock.currentTime
        try {
            root.performMouseInput { moveTo(start); press(); moveBy(Offset(0f, 24f), delayMillis = 16) }
            repeat(4) { mainClock.advanceTimeByFrame(); waitForIdle() }
            root.performMouseInput { moveTo(target, delayMillis = 64) }
            var moved = false
            repeat(12) { index ->
                if (!moved) {
                    root.performMouseInput { moveTo(target + Offset(0f, if (index % 2 == 0) 2f else -2f), delayMillis = 8) }
                    mainClock.advanceTimeByFrame(); waitForIdle()
                    moved = onNodeWithTag("${prefix}_content_$second").fetchSemanticsNode().boundsInRoot.top < before - 20f
                }
            }
            assertTrue(moved, "The adjacent editor section must move during a short held mouse drag")
            root.performMouseInput { release() }
            assertTrue(mainClock.currentTime - startedAt < 500, "A desktop handle must not require a long press")
        } finally { mainClock.autoAdvance = autoAdvance }
        waitForIdle()
    }

    private fun withEditor(content: @Composable (VaultAppState) -> Unit,
        block: ComposeUiTest.(VaultAppState, MigrationInteractionFixture) -> Unit) {
        MigrationInteractionFixture().use { fixture ->
            runBlocking { assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER)); fixture.service.lock() }
            runDesktopComposeUiTest(width = 900, height = 1200) {
                lateinit var state: VaultAppState
                setContent {
                    state = fixture.rememberState()
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MaterialTheme {
                        Box(Modifier.fillMaxSize().testTag("desktop_editor_drag_root")) { if (state.isUnlocked) content(state) }
                    } }
                }
                waitUntil(timeoutMillis = 15_000) { state.isInitialized && state.isUnlocked }
                block(state, fixture)
            }
        }
    }
    private companion object { const val MASTER = "Desktop-Editor-Drag-Synthetic!" }
}
