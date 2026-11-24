package com.monicapass.kmp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopCommand
import com.monicapass.kmp.ui.desktop.DesktopCommandHost
import com.monicapass.kmp.ui.desktop.RegisterDesktopCommand
import com.monicapass.kmp.ui.password.ProjectCredentialGroup
import com.monicapass.kmp.ui.platform.DesktopLeaveConfirmation
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.vault.*
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

/** Actual production shell/editor; disposal is synthetic, storage and cold reads are real. */
@OptIn(ExperimentalTestApi::class)
class DesktopWorkspaceSafetyInteractionTest {
    @Test fun passwordGroupAndAttachmentSurviveShieldDisposalAndPersistOnlyWithExplicitShortcutSave() = withUi(
        picker = Picker("retained.txt", byteArrayOf(3, 1, 4, 1, 5)),
    ) {
        val before = fixture.file.readBytes()
        startEntry("Retained synthetic project")
        field("Username").performScrollTo().performTextInput("group-user")
        field("Password").performScrollTo().performTextInput("Synthetic-secret-one")
        onNodeWithText("Add password").performScrollTo().performClick()
        scrollToField("Password 2").performTextInput("Synthetic-secret-two")
        addAttachment()
        await(hasText("retained.txt"))
        onNodeWithTag("content_detail_back").performClick()
        assertContentEquals(before, fixture.file.readBytes())
        assertTrue(fixture.coldEntries().isEmpty())
        suspendAndRestore()
        scrollToField("Password 2").assertTextContains("Synthetic-secret-two")
        scrollToField("Username").assertTextContains("group-user")
        openExistingAttachment()
        await(hasText("retained.txt"))
        onNodeWithTag("content_detail_back").performClick()
        assertContentEquals(before, fixture.file.readBytes())
        scrollToField("Title *").performClick().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.S) } }
        await(hasContentDescription("Edit"))
        val rows = fixture.coldEntries()
        assertEquals(2, rows.size)
        assertEquals(setOf("Synthetic-secret-one", "Synthetic-secret-two"), rows.map { it.password }.toSet())
        assertTrue(rows.all { it.title == "Retained synthetic project" && it.username == "group-user" })
        assertEquals(1, ProjectCredentialGroup.restore(rows, rows.associate { it.id to it.customFields }).size)
        val attachments = rows.flatMap { it.attachments }.distinctBy { it.id }
        assertEquals(1, attachments.size)
        assertContentEquals(byteArrayOf(3, 1, 4, 1, 5), fixture.coldAttachment(attachments.single().id))
        assertFalse(state.desktopWorkspace.hasUnsavedChanges)
    }

    @Test fun backCancelRetainsDraftAndDiscardRemovesAttachmentBeforeACompletelyFreshDraft() = withUi(
        picker = Picker("discarded.txt", byteArrayOf(8, 9, 10)),
    ) {
        val before = fixture.file.readBytes()
        startEntry("Discard this synthetic draft")
        field("Password").performScrollTo().performTextInput("Discard-this-secret")
        addAttachment()
        await(hasText("discarded.txt"))
        onNodeWithTag("content_detail_back").performClick()
        onNodeWithContentDescription("Back").performClick()
        await(hasText("Discard unsaved changes?"))
        onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        assertTrue(state.desktopWorkspace.hasUnsavedChanges)
        scrollToField("Title *").assertTextContains("Discard this synthetic draft")
        assertContentEquals(before, fixture.file.readBytes())
        onNodeWithContentDescription("Back").performClick()
        await(hasText("Discard and continue"))
        onNodeWithText("Discard and continue").performClick()
        await(hasContentDescription("Add Password"))
        waitUntil(timeoutMillis = 15_000) { fixture.attachmentFiles().isEmpty() }
        startEntry("A completely fresh draft")
        scrollToField("Password").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        onNodeWithText("Discard this synthetic draft").assertDoesNotExist()
        onNodeWithText("discarded.txt").assertDoesNotExist()
        assertTrue(fixture.coldEntries().isEmpty())
        assertContentEquals(before, fixture.file.readBytes())
    }

    @Test fun lockingWhileShieldedClearsDraftAndDeferredLeaveWithoutPersistingPassword() = withUi {
        val before = fixture.file.readBytes()
        startEntry("Lock must clear this draft")
        scrollToField("Password").performTextInput("Synthetic-never-saved")
        var staleAction = false
        runOnIdle {
            state.desktopWorkspace.requestLeave { staleAction = true }
            state.desktopWorkspace.suspending = true
            visible.value = false
        }
        waitForIdle()
        assertTrue(state.desktopWorkspace.retainedValueCount > 0)
        runOnIdle { state.lock() }
        waitUntil(timeoutMillis = 15_000) { !state.isUnlocked }
        assertEquals(0, state.desktopWorkspace.retainedValueCount)
        assertFalse(state.desktopWorkspace.hasUnsavedChanges)
        assertFalse(state.desktopWorkspace.leaveConfirmationVisible)
        runOnIdle { state.desktopWorkspace.discardAndLeave() }
        assertFalse(staleAction)
        assertTrue(fixture.coldEntries().isEmpty())
        assertContentEquals(before, fixture.file.readBytes())
        runOnIdle { visible.value = true; state.unlock(MASTER) }
        waitUntil(timeoutMillis = 15_000) { state.isUnlocked }
        startEntry("New draft after unlock")
        onNodeWithText("Lock must clear this draft").assertDoesNotExist()
        scrollToField("Password").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }

    @Test fun controlNewDiscardActuallyReplacesTheSameNullIdEditorSession() = withUi {
        val before = fixture.file.readBytes()
        startEntry("Old unsaved null-id draft")
        scrollToField("Password").performTextInput("Old-unsaved-secret")
        scrollToField("Title *").performClick().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.N) } }
        await(hasText("Discard unsaved changes?"))
        onNodeWithText("Discard and continue").performClick()
        await(hasText("Title *") and hasSetTextAction())
        field("Title *").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        suspendAndRestore(expectedDirty = false)
        field("Title *").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        field("Title *").performTextInput("Fresh Ctrl+N draft")
        scrollToField("Password").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        scrollToField("Password").performTextInput("Fresh-unsaved-secret")
        suspendAndRestore()
        scrollToField("Title *").assertTextContains("Fresh Ctrl+N draft")
        scrollToField("Password").assertTextContains("Fresh-unsaved-secret")
        assertTrue(fixture.coldEntries().isEmpty())
        assertContentEquals(before, fixture.file.readBytes())
    }

    @Test fun independentAccountsKeepSeparateAttachmentsThroughShieldDisposalAndShortcutSave() = withUi(
        picker = Picker("account-b.txt", byteArrayOf(2, 4)),
    ) {
        val before = fixture.file.readBytes()
        startEntry("Independent retained project")
        scrollToField("Username").performTextInput("account-a")
        scrollToField("Password").performTextInput("Synthetic-A")
        onNodeWithTag("password_independent_add").performClick()
        await(hasTestTag("independent_editor"))
        scrollToField("Username").performTextInput("account-b")
        scrollToField("Password").performTextInput("Synthetic-B")
        addAttachment()
        await(hasText("account-b.txt"))
        onNodeWithTag("content_detail_back").performClick()
        suspendAndRestore()
        scrollToField("Username").assertTextContains("account-b")
        scrollToField("Password").assertTextContains("Synthetic-B")
        openExistingAttachment()
        await(hasText("account-b.txt"))
        onNodeWithTag("content_detail_back").performClick()
        assertContentEquals(before, fixture.file.readBytes())
        scrollToField("Username").performClick().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.S) } }
        await(hasContentDescription("Edit"))
        val rows = fixture.coldEntries().associateBy { it.username }
        assertEquals(setOf("account-a", "account-b"), rows.keys)
        assertEquals("Synthetic-A", rows.getValue("account-a").password)
        assertEquals("Synthetic-B", rows.getValue("account-b").password)
        assertTrue(rows.getValue("account-a").attachments.isEmpty())
        assertContentEquals(byteArrayOf(2, 4), fixture.coldAttachment(rows.getValue("account-b").attachments.single().id))
    }

    private class Scope(val test: ComposeUiTest, val state: VaultAppState, val fixture: Fixture,
                        val visible: MutableState<Boolean>) {
        fun suspendAndRestore(expectedDirty: Boolean = true) {
            test.runOnIdle { state.desktopWorkspace.suspending = true; visible.value = false }
            test.waitForIdle()
            test.onNodeWithTag("password_content_editor").assertDoesNotExist()
            test.onNodeWithTag("independent_editor").assertDoesNotExist()
            assertEquals(expectedDirty, state.desktopWorkspace.hasUnsavedChanges)
            assertTrue(state.desktopWorkspace.retainedValueCount > 0)
            test.runOnIdle { state.desktopWorkspace.suspending = false; visible.value = true }
            await(hasTestTag("password_content_editor") or hasTestTag("independent_editor"))
        }
        fun startEntry(title: String) {
            await(hasContentDescription("Add Password"))
            test.onNodeWithContentDescription("Add Password").performClick()
            await(hasText("Title *") and hasSetTextAction())
            field("Title *").performTextInput(title)
        }
        fun addAttachment() {
            editorList().performScrollToNode(hasTestTag("password_content_add"))
            test.onNodeWithTag("password_content_add").performClick()
            await(hasTestTag("password_content_choose_ATTACHMENTS"))
            test.onNodeWithTag("password_content_choose_ATTACHMENTS").performScrollTo().performClick()
            await(hasTestTag("content_detail_ATTACHMENTS"))
            test.onNode(hasContentDescription("Add") and hasAnyAncestor(hasTestTag("content_detail_ATTACHMENTS"))).performClick()
        }
        fun openExistingAttachment() {
            editorList().performScrollToNode(hasTestTag("content_panel_ATTACHMENTS"))
            test.onNodeWithTag("content_panel_ATTACHMENTS").performClick()
            await(hasTestTag("content_detail_ATTACHMENTS"))
        }
        fun field(label: String) = test.onNode(hasText(label) and hasSetTextAction())
        fun scrollToField(label: String): SemanticsNodeInteraction {
            editorList().performScrollToNode(hasText(label) and hasSetTextAction())
            return field(label)
        }
        fun editorList() = test.onNode(hasTestTag("password_content_editor") or hasTestTag("independent_editor"))
        fun await(matcher: SemanticsMatcher) = test.waitUntil(timeoutMillis = 15_000) {
            test.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        }
        fun runOnIdle(action: () -> Unit) = test.runOnIdle(action)
        fun waitForIdle() = test.waitForIdle()
        fun waitUntil(timeoutMillis: Long, condition: () -> Boolean) = test.waitUntil(timeoutMillis = timeoutMillis, condition = condition)
        fun onNode(matcher: SemanticsMatcher) = test.onNode(matcher)
        fun onNodeWithText(text: String) = test.onNodeWithText(text)
        fun onNodeWithTag(tag: String) = test.onNodeWithTag(tag)
        fun onNodeWithContentDescription(text: String) = test.onNodeWithContentDescription(text)
    }

    private fun withUi(picker: ExchangeFileGateway = UnavailableExchangeFileGateway, body: Scope.() -> Unit) {
        Fixture().use { fixture ->
            runBlocking {
                assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER))
                fixture.service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true,
                    language = "en", reduceAnimations = true))
                fixture.service.lock()
            }
            runDesktopComposeUiTest(width = 1180, height = 1000) {
                val visible = mutableStateOf(true)
                lateinit var state: VaultAppState
                setContent {
                    val scope = rememberCoroutineScope()
                    state = remember { VaultAppState(fixture.service, scope, System::currentTimeMillis, fileGateway = picker)
                        .apply { desktopWorkspace.enabled = true } }
                    LaunchedEffect(state) { state.initialize() }
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
                    MaterialTheme {
                        CompositionLocalProvider(LocalDesktopWorkspace provides state.desktopWorkspace) {
                            DesktopCommandHost(enabled = state.isUnlocked && visible.value, modifier = Modifier.fillMaxSize()) {
                                RegisterDesktopCommand(DesktopCommand.LOCK, state.isUnlocked) { state.lock() }
                                if (visible.value && state.isUnlocked) PasswordVaultScreen(state)
                                if (visible.value && state.isUnlocked && state.desktopWorkspace.leaveConfirmationVisible) {
                                    DesktopLeaveConfirmation(state.desktopWorkspace)
                                }
                            }
                        }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { state.isInitialized && state.isUnlocked }
                try { Scope(this, state, fixture, visible).body() }
                catch (failure: Throwable) {
                    println(onAllNodes(isRoot(), useUnmergedTree = true).printToString())
                    throw failure
                }
            }
        }
    }

    private class Fixture : AutoCloseable {
        val directory = Files.createTempDirectory("monica-desktop-workspace-safety-").toFile()
        val file = File(directory, "vault.mkv")
        val service = newService()
        private val previousLocale = Locale.getDefault()
        init { Locale.setDefault(Locale.US) }
        fun newService() = SecureVaultService(JvmFileVaultStorage(file), JvmVaultCrypto(defaultKdfIterations = 10_000),
            attachmentStorage = JvmFileAttachmentBlobStorage(File(directory, "attachments")),
            workerContext = Dispatchers.IO.limitedParallelism(1))
        fun coldEntries(): List<VaultEntry> = runBlocking {
            val cold = newService()
            try {
                assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
                cold.getAll().also { rows ->
                    val encrypted = file.readBytes().decodeToString()
                    rows.forEach { row ->
                        assertFalse(encrypted.contains(row.title))
                        if (row.password.isNotBlank()) assertFalse(encrypted.contains(row.password))
                    }
                }
            } finally { cold.close() }
        }
        fun coldAttachment(id: String) = runBlocking {
            val cold = newService()
            try { assertIs<VaultOpenResult.Success>(cold.unlock(MASTER)); cold.readAttachmentContent(id) }
            finally { cold.close() }
        }
        fun attachmentFiles() = File(directory, "attachments").walkTopDown().filter { it.isFile }.toList()
        override fun close() {
            service.close()
            Locale.setDefault(previousLocale)
            check(directory.name.startsWith("monica-desktop-workspace-safety-"))
            directory.deleteRecursively()
        }
    }

    private class Picker(private val name: String, private val bytes: ByteArray) : ExchangeFileGateway {
        private var used = false
        override suspend fun open(types: List<ExchangeFileType>): ExchangeFile {
            check(!used) { "Unexpected second synthetic attachment request" }
            used = true
            return ExchangeFile(name, bytes.copyOf())
        }
        override suspend fun save(request: ExchangeSaveRequest): String? = error("No exports expected")
    }

    private companion object { const val MASTER = "Synthetic-Desktop-Workspace-Master!" }
}
