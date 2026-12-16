package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.ExchangeFile
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.password.*
import com.monicapass.kmp.ui.password.PasswordContentOwnerFixture.Companion.MASTER
import com.monicapass.kmp.ui.password.PasswordContentOwnerFixture.Companion.P
import com.monicapass.kmp.ui.password.PasswordContentOwnerFixture.Companion.S
import com.monicapass.kmp.ui.password.PasswordContentOwnerFixture.Companion.GROUP_S
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.util.Locale
import kotlin.test.*

/** The real Timeline row opens S; body and every attachment remain owned by P. */
@OptIn(ExperimentalTestApi::class)
class MigrationPasswordContentOwnerInteractionTest {
    @Test fun timelineSecondaryEntryShowsPrimarySharedContentAndPreviewsCorrectSameNameBytes() = withScreen { f ->
        val before = f.snapshot()
        enterSecondaryFromTimeline(f)
        scroll("password_detail_primary_credential")
        onNode(hasText("primary-user") and hasAnyAncestor(hasTestTag("password_detail_primary_credential"))).assertExists()
        scroll("password_detail_section_CREDENTIAL:$GROUP_S")
        onNode(hasText("secondary-user") and hasAnyAncestor(hasTestTag("password_detail_section_CREDENTIAL:$GROUP_S"))).assertExists()
        scroll("password_detail_section_CUSTOM_FIELDS")
        onNode(hasText("PRIMARY SHARED VALUE") and hasAnyAncestor(hasTestTag("password_detail_section_CUSTOM_FIELDS"))).assertExists()
        onNodeWithText("SECONDARY PRIVATE VALUE").assertDoesNotExist()
        scroll("password_detail_section_ATTACHMENTS")
        onNodeWithTag("attachment_tile_p-file").performClick()
        awaitTag("attachment_preview_text")
        onNodeWithTag("attachment_preview_text").assertTextEquals("PRIMARY SHARED FILE ONLY")
        onNodeWithTag("attachment_preview_save").performClick()
        waitUntil(timeoutMillis = 15_000) { f.gateway.saved.size == 1 && f.gateway.savedBuffer?.all { it == 0.toByte() } == true }
        assertContentEquals(f.payloads.getValue("p-file"), f.gateway.saved.single().second)
        closePreview()
        val ordinarySection = hasAnyAncestor(hasTestTag("password_detail_section_ATTACHMENTS"))
        onNode(hasContentDescription("Add") and ordinarySection).assertDoesNotExist()
        onNode(hasContentDescription("Delete") and ordinarySection).assertDoesNotExist()
        onNodeWithTag("attachment_tile_s-file").assertDoesNotExist()

        scroll("password_detail_section_NOTES")
        onNodeWithText("Primary bound note").assertExists()
        onNodeWithText("PRIMARY SHARED SHORT NOTE").assertExists()
        onNodeWithText("Secondary private bound note").assertDoesNotExist()
        onNodeWithTag("password_embedded_note_preview").performClick()
        awaitTag("embedded_wallet_detail_NOTE")
        onNodeWithText("PRIMARY EMBEDDED BODY").assertExists()
        val embeddedFile = f.p.attachments.single { it.id != "p-file" }
        onNode(hasTestTag("attachment_carousel_track") and hasAnyAncestor(hasTestTag("embedded_wallet_detail_NOTE")))
            .performScrollTo().assertIsDisplayed()
        onNodeWithTag("attachment_tile_${embeddedFile.id}").performScrollTo().assertIsDisplayed().performClick()
        awaitTag("attachment_preview_text")
        onNodeWithTag("attachment_preview_text").assertTextEquals("PRIMARY EMBEDDED FILE ONLY")
        closePreview()
        onNode(hasContentDescription("Back") and hasAnyAncestor(hasTestTag("embedded_wallet_detail_NOTE"))).performClick()
        awaitAbsent("embedded_wallet_detail_NOTE")
        assertEquals(S, f.state.selectedEntryId)

        scroll("password_wallet_cover")
        onNodeWithTag("password_wallet_cover").performClick()
        awaitTag("embedded_wallet_detail_DOCUMENT")
        val documentPane = hasAnyAncestor(hasTestTag("embedded_wallet_detail_DOCUMENT"))
        onNode(hasText("PRIMARY-DOC-17") and documentPane).assertDoesNotExist()
        onNode(hasContentDescription("Show") and documentPane).performScrollTo().performClick()
        onNode(hasText("PRIMARY-DOC-17") and hasTestTag("sensitive_field_value") and documentPane).performScrollTo().assertIsDisplayed()
        onNodeWithTag("embedded_wallet_detail_back").performClick()
        awaitAbsent("embedded_wallet_detail_DOCUMENT")
        assertEquals(S, f.state.selectedEntryId)
        f.assertFiles(before); runBlocking { assertEquals(f.initialEntries, f.coldEntries()); f.assertPayloads() }
    }

    @Test fun secondaryEditorCancelRestoresExactVaultAndDraftAttachmentFiles() = withScreen { f ->
        enterSecondaryFromTimeline(f); val before = f.snapshot()
        openEditor()
        field("Title *").performTextReplacement("Cancelled primary edit")
        openPanel("CUSTOM_FIELDS")
        onNode(hasText("PRIMARY SHARED VALUE") and hasSetTextAction()).performTextReplacement("CANCELLED SHARED VALUE")
        closePanel()
        openPanel("ATTACHMENTS")
        onNodeWithTag("password_attachment_editor_p-file").assertExists()
        onNodeWithTag("password_attachment_editor_s-file").assertDoesNotExist()
        runOnIdle { f.gateway.next = ExchangeFile("cancelled.txt", "cancelled synthetic attachment".encodeToByteArray()) }
        onNodeWithTag("password_attachment_add").performClick()
        await(hasText("cancelled.txt"))
        closePanel()
        onNodeWithContentDescription("Back").performClick()
        awaitTag("password_detail_list")
        waitUntil(timeoutMillis = 15_000) { f.snapshot().keys == before.keys }
        assertEquals(S, f.state.selectedEntryId)
        f.assertFiles(before); runBlocking { assertEquals(f.initialEntries, f.coldEntries()); f.assertPayloads() }
    }

    @Test fun secondaryEditorSavesPrimaryFieldAndOrdinaryAttachmentChangesWithoutTouchingPrivateRows() = withScreen { f ->
        enterSecondaryFromTimeline(f)
        openEditor()
        field("Title *").assertTextContains("Identical project title")
        openPanel("CUSTOM_FIELDS")
        onNode(hasText("PRIMARY SHARED VALUE") and hasSetTextAction()).performTextReplacement("SAVED PRIMARY VALUE")
        onNode(hasText("SECONDARY PRIVATE VALUE") and hasSetTextAction()).assertDoesNotExist()
        closePanel()
        openPanel("ATTACHMENTS")
        onNodeWithTag("password_attachment_delete_p-file").performClick()
        onNode(hasText("Delete") and hasClickAction()).performClick()
        onNodeWithTag("password_attachment_editor_p-file").assertDoesNotExist()
        val newBytes = "SAVED PRIMARY NEW ATTACHMENT".encodeToByteArray()
        runOnIdle { f.gateway.next = ExchangeFile("new-primary.txt", newBytes.copyOf()) }
        onNodeWithTag("password_attachment_add").performClick()
        await(hasText("new-primary.txt"))
        closePanel()
        onNodeWithTag("password_editor_save").performClick()
        waitUntil(timeoutMillis = 15_000) { !f.state.editorSaveBusy && !f.state.isAddDialogOpen }
        assertNull(f.state.operationError); assertEquals(S, f.state.selectedEntryId)
        awaitTag("password_detail_list")
        scroll("password_detail_section_CUSTOM_FIELDS")
        onNodeWithText("SAVED PRIMARY VALUE").assertExists()
        runBlocking {
            val cold = f.coldEntries(); val p = cold.single { it.id == P }; val s = cold.single { it.id == S }
            assertEquals("SAVED PRIMARY VALUE", p.customFields.single { it.id == "p-custom" }.value)
            assertEquals(f.s.customFields, s.customFields); assertEquals(f.s.attachments, s.attachments)
            assertEquals(f.s.notes, s.notes); assertEquals(f.s.boundNoteId, s.boundNoteId); assertEquals(f.s.passwordHistory, s.passwordHistory)
            assertTrue(p.attachments.none { it.id == "p-file" })
            val added = p.attachments.single { it.fileName == "new-primary.txt" }
            assertTrue(s.attachments.none { it.id == added.id })
            val bytes = f.service.readAttachmentContent(added.id)
            try { assertContentEquals(newBytes, bytes) } finally { bytes.fill(0) }
            f.initialEntries.filterNot { it.id in setOf(P, S) }.forEach { assertEquals(it, cold.single { row -> row.id == it.id }) }
            f.assertPayloads()
        }
    }

    @Test fun siblingNavigationAndLockRemovePreviewAndCapturedSaveCannotRevive() = withScreen { f ->
        enterSecondaryFromTimeline(f); val before = f.snapshot()
        scroll("password_detail_section_ATTACHMENTS")
        onNodeWithTag("attachment_tile_p-file").performClick(); awaitTag("attachment_preview_text")
        val oldSave = assertNotNull(onNodeWithTag("attachment_preview_save").fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        runOnIdle { f.state.select(P); f.state.select(S) }
        awaitAbsent("attachment_preview")
        runOnIdle { invokeRetiredSemanticsAction(oldSave) }
        mainClock.advanceTimeBy(500); waitForIdle(); assertTrue(f.gateway.saved.isEmpty())
        scroll("password_detail_section_ATTACHMENTS")
        onNodeWithTag("attachment_tile_p-file").performClick(); awaitTag("attachment_preview_text")
        val preLock = assertNotNull(onNodeWithTag("attachment_preview_save").fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        runOnIdle { f.state.lock() }; awaitAbsent("attachment_preview")
        runOnIdle { invokeRetiredSemanticsAction(preLock) }; mainClock.advanceTimeBy(500); waitForIdle()
        runOnIdle { f.state.unlock(MASTER) }; waitUntil(timeoutMillis = 15_000) { f.state.isUnlocked && !f.state.isBusy }
        runOnIdle { f.state.select(S); invokeRetiredSemanticsAction(preLock) }; mainClock.advanceTimeBy(500); waitForIdle()
        assertTrue(f.gateway.saved.isEmpty()); f.assertFiles(before)
        runBlocking { assertEquals(f.initialEntries, f.coldEntries()) }
    }

    private fun ComposeUiTest.enterSecondaryFromTimeline(f: PasswordContentOwnerFixture) {
        // The expanded layout retains the real list. Enter S only through its Timeline row.
        onNode(hasContentDescription("More Options") and !hasAnyAncestor(hasTestTag("password_detail_list")))
            .assertIsDisplayed().performClick()
        onNodeWithText("Timeline").performClick()
        await(hasText("secondary-user") and hasAnyAncestor(isDialog()))
        assertEquals(listOf(S), f.state.entries.filter { !it.isDeleted && it.passwordHistory.isNotEmpty() }.map { it.id })
        onNode(hasText("Password History · 1") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        onNode(hasText("Password History", substring = true) and hasClickAction() and hasAnyAncestor(isDialog()))
            .assertIsDisplayed().performClick()
        mainClock.advanceTimeBy(500); waitForIdle()
        assertEquals(S, f.state.selectedEntryId); awaitTag("password_detail_list")
    }
    private fun ComposeUiTest.openEditor() {
        onNodeWithContentDescription("Edit").performClick(); awaitTag("password_content_editor")
        onNodeWithTag("password_content_editor").performScrollToNode(hasText("Title *") and hasSetTextAction())
    }
    private fun ComposeUiTest.openPanel(section: String) {
        onNodeWithTag("password_content_editor").performScrollToNode(hasTestTag("content_panel_$section"))
        onNodeWithTag("content_panel_$section").performClick(); awaitTag("content_detail_$section")
    }
    private fun ComposeUiTest.closePanel() { onNodeWithTag("content_detail_back").performClick(); awaitAbsent("content_detail_back") }
    private fun ComposeUiTest.closePreview() { onNodeWithTag("attachment_preview_close").performClick(); awaitAbsent("attachment_preview") }
    private fun ComposeUiTest.field(label: String) = onNode(hasText(label) and hasSetTextAction())
    private fun ComposeUiTest.scroll(tag: String) { onNodeWithTag("password_detail_list").performScrollToNode(hasTestTag(tag)); waitForIdle() }
    private fun ComposeUiTest.awaitTag(tag: String) = await(hasTestTag(tag))
    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 15_000) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.awaitAbsent(tag: String) = waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }
    private fun withScreen(block: ComposeUiTest.(PasswordContentOwnerFixture) -> Unit) {
        val previousLocale = Locale.getDefault(); Locale.setDefault(Locale.US)
        try { PasswordContentOwnerFixture().use { f ->
            runBlocking { f.seed() }
            runDesktopComposeUiTest(width = 1180, height = 1100) {
                setContent {
                    val coroutineScope = rememberCoroutineScope()
                    val state = remember { VaultAppState(f.service, coroutineScope, { 50L }, fileGateway = f.gateway) }
                    f.state = state
                    LaunchedEffect(state) { state.initialize() }
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        Surface(Modifier.fillMaxSize()) { if (state.isUnlocked) PasswordVaultScreen(state) }
                    } }
                }
                waitUntil(timeoutMillis = 15_000) { f.state.isUnlocked && !f.state.isBusy }
                block(f)
            }
        } } finally { Locale.setDefault(previousLocale) }
    }
}
