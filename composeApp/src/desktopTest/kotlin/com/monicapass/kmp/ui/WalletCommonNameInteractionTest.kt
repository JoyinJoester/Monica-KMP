package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.secondary.WalletVaultScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class WalletCommonNameInteractionTest {
    @Test fun bankFocusShowsThreeRankedSuggestionsSelectionPlacesCursorAtEndAndBlurHidesThem() =
        withPage(names = listOf("Ann Z", "Ann A", "Ann A", "Ann B", "Ann B", "Joann")) { state, _, _ ->
            openEditor(state, "bank")
            nameInput().performTextReplacement("Ann")
            awaitTag("common_name_suggestion_2")
            onNodeWithTag("common_name_suggestion_0").assertTextContains("Ann A")
            onNodeWithTag("common_name_suggestion_1").assertTextContains("Ann B")
            onNodeWithTag("common_name_suggestion_2").assertTextContains("Ann Z")
            onNodeWithTag("common_name_suggestion_3").assertDoesNotExist()
            onNodeWithTag("common_name_suggestion_0").assertIsDisplayed().performClick()
            nameInput().assertTextContains("Ann A")
            nameInput().assertIsFocused()
            nameInput().assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(5)))
            waitUntil { onAllNodesWithTag("common_name_suggestion_0").fetchSemanticsNodes().isEmpty() }
            nameInput().performTextReplacement("Ann")
            awaitTag("common_name_suggestion_0")
            onNode(hasSetTextAction() and hasText("Card Name")).performScrollTo().performClick()
            waitUntil { onAllNodesWithTag("common_name_suggestion_0").fetchSemanticsNodes().isEmpty() }
        }

    @Test fun keyboardFocusCanEnterSuggestionsAndSelectionReturnsToTheNameField() =
        withPage(names = listOf("Ann A", "Ann B")) { state, _, _ ->
            openEditor(state, "bank")
            nameInput().performTextReplacement("Ann")
            awaitTag("common_name_suggestion_0")
            onNodeWithTag("common_name_suggestion_0").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            waitForIdle()
            onNodeWithTag("common_name_suggestion_0").assertIsFocused()
                .performKeyInput { pressKey(Key.Enter) }
            nameInput().assertIsFocused().assertTextContains("Ann A")
            nameInput().assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(5)))
            waitUntil { onAllNodesWithTag("common_name_suggestion_0").fetchSemanticsNodes().isEmpty() }
        }

    @Test fun documentUsesTheSameTemplateAndAnalyzedSheetAndSelectionColdSaves() =
        withPage(seed = document(), names = listOf("Analyzed Name", "Analyzed Name"),
            templates = listOf(VaultCommonAccountTemplate("name", "NAME", " Template Name "))) { state, directory, _ ->
            openEditor(state, "document")
            onNodeWithTag("common_name_open").performScrollTo().performClick()
            awaitTag("common_name_template_0")
            onNodeWithTag("common_name_template_count").assertTextEquals("1")
            onNodeWithTag("common_name_analyzed_count").assertTextEquals("2")
            onNodeWithTag("common_name_analyzed_0").assertTextContains("Analyzed Name")
            onNodeWithTag("common_name_template_0").performClick()
            waitUntil { onAllNodesWithTag("common_name_sheet").fetchSemanticsNodes().isEmpty() }
            nameInput().assertTextContains("Template Name")
            onNodeWithContentDescription("Save").performClick()
            waitUntil(timeoutMillis = 15_000) { !state.isSecondaryEditorOpen && !state.editorSaveBusy }
            assertEquals("Template Name", cold(directory).first.single().document?.fullName)
        }

    @Test fun explicitNameSaveSurvivesParentCardCancellationAndColdUnlock() = withPage { state, directory, _ ->
        val original = cold(directory).first.single()
        openEditor(state, "bank")
        nameInput().performTextReplacement(" New   Holder ")
        onNodeWithTag("common_name_open").performClick()
        awaitTag("common_name_save")
        onNodeWithTag("common_name_save").performScrollTo().performClick()
        waitUntil(timeoutMillis = 15_000) { state.commonAccountTemplates.size == 1 }
        awaitTag("common_name_template_0")
        onNodeWithTag("common_name_template_0").performScrollTo().assertTextContains("New Holder").performClick()
        waitUntil { onAllNodesWithTag("common_name_sheet").fetchSemanticsNodes().isEmpty() }
        onNodeWithContentDescription("Back").performClick()
        waitUntil { !state.isSecondaryEditorOpen }
        val saved = cold(directory)
        assertEquals(original, saved.first.single(), "Template save must not commit the parent card draft")
        assertEquals("New Holder", saved.second.single().content)
        assertEquals("NAME", saved.second.single().type)
        assertFalse(File(directory, "vault.mkv").readBytes().decodeToString().contains("New Holder"))
    }

    @Test fun saveWaitsDisablesRepeatClicksAndFailureKeepsSheetForRetry() = withPage { state, _, storage ->
        openEditor(state, "bank")
        nameInput().performTextReplacement("Retry Holder")
        onNodeWithTag("common_name_open").performClick()
        awaitTag("common_name_save")
        val before = storage.writes.get()
        runOnIdle { storage.begin(fail = true) }
        onNodeWithTag("common_name_save").performScrollTo().performClick()
        waitUntil(timeoutMillis = 15_000) { storage.entered.isCompleted }
        onNodeWithTag("common_name_save_busy").assertExists()
        onNodeWithTag("common_name_save").assertIsNotEnabled().performClick()
        assertTrue(state.commonAccountTemplates.isEmpty())
        assertEquals(before, storage.writes.get())
        runOnIdle { storage.release() }
        awaitTag("common_name_save_error")
        onNodeWithTag("common_name_sheet").assertExists()
        onNodeWithTag("common_name_save").assertIsEnabled()
        assertTrue(state.commonAccountTemplates.isEmpty())
        runOnIdle { storage.fail = false }
        onNodeWithTag("common_name_save").performScrollTo().performClick()
        waitUntil(timeoutMillis = 15_000) { state.commonAccountTemplates.size == 1 }
        assertEquals(before + 1, storage.writes.get())
        onNodeWithTag("common_name_save_error").assertDoesNotExist()
    }

    @Test fun lockDuringPendingSaveRemovesNamesAndCannotPublishLateTemplate() = withPage(names = listOf("Private Candidate")) { state, directory, storage ->
        openEditor(state, "bank")
        nameInput().performTextReplacement("Uncommitted Name")
        onNodeWithTag("common_name_open").performClick()
        awaitTag("common_name_save")
        runOnIdle { storage.begin(fail = false) }
        onNodeWithTag("common_name_save").performScrollTo().performClick()
        waitUntil(timeoutMillis = 15_000) { storage.entered.isCompleted }
        runOnIdle { state.lock() }
        waitUntil { !state.isUnlocked }
        waitForIdle()
        onNodeWithTag("common_name_sheet").assertDoesNotExist()
        onNodeWithTag("common_name_suggestions").assertDoesNotExist()
        assertTrue(state.commonAccountTemplates.isEmpty())
        runOnIdle { storage.release() }
        assertTrue(cold(directory).second.isEmpty())
    }

    @Test fun largeFontSheetScrollsToEveryTemplateAndFillsTheLastOne() = withPage(fontScale = 1.5f,
        templates = (0..19).map { VaultCommonAccountTemplate("name-$it", "NAME", "Synthetic Name $it") }) { state, _, _ ->
        openEditor(state, "bank")
        onNodeWithTag("common_name_open").performScrollTo().performClick()
        awaitTag("common_name_template_19")
        onNodeWithTag("common_name_template_count").assertTextEquals("20")
        onNodeWithTag("common_name_template_19").performScrollTo().assertIsDisplayed().performClick()
        waitUntil { onAllNodesWithTag("common_name_sheet").fetchSemanticsNodes().isEmpty() }
        nameInput().assertTextContains("Synthetic Name 19")
    }

    private fun ComposeUiTest.nameInput() = onNodeWithTag("common_name_input")
    private fun ComposeUiTest.awaitTag(tag: String) = waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.openEditor(state: VaultAppState, id: String) {
        runOnIdle { state.openSecondaryEditor(id) }
        awaitTag("common_name_input")
        nameInput().performScrollTo().performClick()
    }

    private fun withPage(seed: VaultSecureItem = bank(), names: List<String> = emptyList(),
        templates: List<VaultCommonAccountTemplate> = emptyList(), fontScale: Float = 1f,
        block: ComposeUiTest.(VaultAppState, File, GateStorage) -> Unit) {
        val directory = Files.createTempDirectory("monica-common-name-").toFile()
        val locale = Locale.getDefault()
        val storage = GateStorage(JvmFileVaultStorage(File(directory, "vault.mkv")))
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000), workerContext = Dispatchers.IO.limitedParallelism(1))
        try {
            Locale.setDefault(Locale.US)
            runBlocking {
                assertIs<VaultCreateResult.Success>(service.create(MASTER))
                service.saveSecureItem(seed, 1)
                names.forEachIndexed { index, name -> service.saveEntry(VaultEntry("owner-$index", "Owner $index", "", "synthetic", creditCardHolder = name), 1) }
                templates.forEach { service.saveCommonAccountTemplate(it) }
                service.lock()
            }
            runDesktopComposeUiTest(width = 480, height = 960) {
                var captured: VaultAppState? = null
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { VaultAppState(service, scope, System::currentTimeMillis) }
                    captured = state
                    LaunchedEffect(state) { state.initialize(); state.unlock(MASTER) }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                            Surface(Modifier.fillMaxSize()) { if (state.isUnlocked) WalletVaultScreen(state) }
                        }
                    } }
                }
                waitUntil(timeoutMillis = 15_000) { captured?.isInitialized == true && captured?.isUnlocked == true }
                val state = checkNotNull(captured)
                runOnIdle { state.selectDestination(VaultDestination.WALLET) }
                try { block(state, directory, storage) }
                finally { storage.release() }
            }
        } finally {
            storage.release(); service.close(); Locale.setDefault(locale)
            check(directory.name.startsWith("monica-common-name-")); directory.deleteRecursively()
        }
    }

    private fun cold(directory: File) = runBlocking {
        val service = SecureVaultService(JvmFileVaultStorage(File(directory, "vault.mkv")), JvmVaultCrypto(10_000))
        try {
            assertIs<VaultOpenResult.Success>(service.unlock(MASTER))
            service.getSecureItems() to service.getCommonAccountTemplates()
        } finally { service.close() }
    }

    private class GateStorage(private val delegate: VaultStorage) : VaultStorage by delegate {
        val writes = AtomicInteger()
        @Volatile var fail = false
        @Volatile var entered = CompletableDeferred<Unit>()
        @Volatile private var gate: CompletableDeferred<Unit>? = null
        fun begin(fail: Boolean) { this.fail = fail; entered = CompletableDeferred(); gate = CompletableDeferred() }
        fun release() { gate?.complete(Unit); gate = null }
        override suspend fun write(data: ByteArray) = gatedWrite { delegate.write(data) }
        override suspend fun writeIfUnchanged(data: ByteArray, expected: ByteArray) = gatedWrite {
            delegate.writeIfUnchanged(data, expected)
        }
        private suspend fun gatedWrite(commit: suspend () -> Unit) {
            gate?.let { entered.complete(Unit); it.await() }
            if (fail) error("Synthetic name save failure")
            commit()
            writes.incrementAndGet()
        }
    }

    private fun bank() = VaultSecureItem("bank", VaultSecureItemType.BANK_CARD, "Synthetic card", bankCard = VaultBankCardData("4111", "Saved holder", "12", "2030"))
    private fun document() = VaultSecureItem("document", VaultSecureItemType.DOCUMENT, "Synthetic document", document = VaultDocumentData(VaultDocumentType.ID_CARD, "ID-1", "Saved holder"))
    private companion object { const val MASTER = "Common-Name-Synthetic-Master!" }
}
