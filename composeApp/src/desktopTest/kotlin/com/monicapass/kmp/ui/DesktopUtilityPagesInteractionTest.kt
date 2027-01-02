package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.exchange.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.send.*
import com.monicapass.kmp.ui.platform.*
import com.monicapass.kmp.ui.secondary.*
import com.monicapass.kmp.ui.settings.SettingsScreen
import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import com.monicapass.kmp.ui.generator.GeneratorMode
import com.monicapass.kmp.vault.VaultCreateResult
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import org.jetbrains.compose.resources.getString
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopUtilityPagesInteractionTest {
    @Test fun generatorResultStaysBesideOptionsAndResizeRetainsGpgInput() = withPage(VaultDestination.GENERATOR) { state, width, _ ->
        panes()
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("generator_result").fetchSemanticsNodes().isNotEmpty() }
        val resultBounds = onNodeWithTag("generator_result").fetchSemanticsNode().boundsInRoot
        val optionsBounds = onNodeWithTag("desktop_master_list").fetchSemanticsNode().boundsInRoot
        assertTrue(resultBounds.left >= optionsBounds.right)
        onNodeWithTag("generator-type-action").assertTextEquals("Generate").assertIsDisplayed()
        capture("generator-wide")
        // Verify keyboard 1-step integer stepping on dense-range (>12 steps) sliders
        val lengthBefore = state.generatorPreferences.length
        val lengthSlider = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))[0]
        lengthSlider.requestFocus()
        lengthSlider.performKeyInput { pressKey(Key.DirectionRight) }
        waitUntil(timeoutMillis = 5_000) { state.generatorPreferences.length == lengthBefore + 1 }
        lengthSlider.performKeyInput { pressKey(Key.DirectionLeft) }
        waitUntil(timeoutMillis = 5_000) { state.generatorPreferences.length == lengthBefore }
        onNodeWithContentDescription("Switch generator type").performClick()
        val phraseLabel = runBlocking { getString(GeneratorMode.PASSPHRASE.label) }
        onNode(hasText(phraseLabel) and hasAnyAncestor(isPopup())).performClick()
        val wordsBefore = state.generatorPreferences.wordCount
        val wordsSlider = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))[0]
        wordsSlider.requestFocus()
        wordsSlider.performKeyInput { pressKey(Key.DirectionRight) }
        waitUntil(timeoutMillis = 5_000) { state.generatorPreferences.wordCount == wordsBefore + 1 }
        wordsSlider.performKeyInput { pressKey(Key.DirectionLeft) }
        waitUntil(timeoutMillis = 5_000) { state.generatorPreferences.wordCount == wordsBefore }
        onNodeWithContentDescription("Switch generator type").performClick()
        onNode(hasText("GPG key") and hasAnyAncestor(isPopup())).performClick()
        onNodeWithTag("gpg_name").performScrollTo().performTextReplacement("Synthetic draft identity")
        onNodeWithTag("gpg_email").performScrollTo().performTextReplacement("draft@example.invalid")
        onNodeWithTag("desktop_split_handle").performMouseInput {
            moveTo(center); press(); moveBy(Offset(60f, 0f), delayMillis = 120); release()
        }
        runOnIdle { width.value = 700.dp }
        onNodeWithTag("desktop_split_handle").assertDoesNotExist()
        onNodeWithTag("gpg_name").performScrollTo().assertTextContains("Synthetic draft identity")
        runOnIdle { width.value = 1200.dp }
        panes()
        onNodeWithTag("gpg_email").performScrollTo().assertTextContains("draft@example.invalid")
        capture("generator-gpg")
        assertTrue(state.generatorHistory.none { it.mode == "GPG_KEY" })
    }

    @Test fun generateStaysVisibleWhenTheLongResultScrollsAndRefreshesTheValue() =
        withPage(VaultDestination.GENERATOR, language = VaultLanguage.CHINESE, fontScale = 1.5f, height = 640) { _, width, _ ->
            runOnIdle { width.value = 380.dp }
            waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("generator_result").fetchSemanticsNodes().isNotEmpty() }
            val generate = onNodeWithTag("generator-type-action").assertTextEquals("生成").assertIsDisplayed()
            val top = generate.getUnclippedBoundsInRoot().top
            val slider = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))[0]
            slider.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(128f) }
            fun displayed() = onNodeWithTag("generator-result-value", useUnmergedTree = true)
                .fetchSemanticsNode().config[SemanticsProperties.Text].single().text
            waitUntil(timeoutMillis = 15_000) { displayed().length == 128 }
            val first = displayed()
            val result = onNodeWithTag("generator_result")
            val beforeScroll = result.getUnclippedBoundsInRoot().top
            result.performMouseInput { moveTo(Offset(12f, 24f)); scroll(20f) }
            waitForIdle()
            capture("generator-scrolled-zh")
            onNodeWithTag("generator-create").assertIsDisplayed()
            assertTrue(result.getUnclippedBoundsInRoot().top < beforeScroll)
            assertEquals(top, generate.getUnclippedBoundsInRoot().top)
            generate.assertIsDisplayed().performMouseInput { click() }
            waitUntil(timeoutMillis = 15_000) { displayed() != first }
            assertEquals(128, displayed().length)
            assertEquals(beforeScroll, result.getUnclippedBoundsInRoot().top)
        }

    @Test fun narrowGeneratorOpensAnUnsavedUsernameDraftWithTheDisplayedValue() = withPage(VaultDestination.GENERATOR, fontScale = 1.3f) { state, width, _ ->
        runOnIdle { width.value = 480.dp }
        waitForIdle()
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("generator-create").fetchSemanticsNodes().isNotEmpty() }
        val value = onNodeWithTag("generator-result-value", useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsProperties.Text].single().text
        assertTrue(value.isNotBlank())
        onNodeWithTag("generator-create").performScrollTo()
        capture("generator-compact")
        onNodeWithTag("generator-create").performMouseInput { click() }
        onNodeWithTag("generator-create-password").assertIsDisplayed()
        onNodeWithTag("generator-create-username").assertIsDisplayed().performMouseInput { click() }
        onNodeWithTag("password_editor_save").assertExists()
        onNode(hasText("Username") and hasSetTextAction()).assertTextContains(value)
        assertTrue(state.entries.isEmpty())
    }

    @Test fun advancedGeneratorRulesRemainAppliedWhenCollapsedAndAfterResize() = withPage(VaultDestination.GENERATOR) { state, width, _ ->
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("generator_result").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Exclude Similar Characters (0,O,l,I)").assertDoesNotExist()
        onNodeWithTag("generator-advanced-options").performScrollTo().performClick()
        val option = onNodeWithText("Exclude Similar Characters (0,O,l,I)")
        val before = state.generatorPreferences.excludeSimilar
        option.performScrollTo().performClick()
        waitUntil { state.generatorPreferences.excludeSimilar != before }
        onNodeWithTag("generator-advanced-options").performScrollTo().performClick()
        option.assertDoesNotExist()
        runOnIdle { width.value = 700.dp }
        assertEquals(!before, state.generatorPreferences.excludeSimilar)
        runOnIdle { width.value = 1200.dp }
        onNodeWithTag("generator-advanced-options").performScrollTo().performClick()
        option.performScrollTo().assertIsDisplayed()
        assertEquals(!before, state.generatorPreferences.excludeSimilar)
        capture("generator-advanced")
    }

    @Test fun settingsDirectoryRemainsBesideSelectedAndNestedPages() = withPage(VaultDestination.SETTINGS) { state, width, _ ->
        panes()
        onNode(hasText("Appearance") and hasClickAction() and hasAnyAncestor(hasTestTag("desktop_master_list"))).performScrollTo().performClick()
        onNode(hasText("Dark") and hasAnyAncestor(hasTestTag("desktop_master_detail"))).performClick()
        waitUntil(timeoutMillis = 15_000) { state.themeMode == VaultThemeMode.DARK }
        capture("settings-wide")
        runOnIdle { width.value = 700.dp }
        onNodeWithTag("desktop_master_list").assertDoesNotExist()
        onNodeWithTag("desktop_master_detail").assertIsDisplayed()
        onNodeWithTag("settings-overview-toolbar").assertDoesNotExist()
        onNodeWithTag("settings-detail-toolbar").assertIsDisplayed()
        onNodeWithText("Dark").assertIsDisplayed()
        runOnIdle { width.value = 1200.dp }
        panes()
        onNode(hasText("Page Customization") and hasClickAction() and hasAnyAncestor(hasTestTag("desktop_master_list"))).performScrollTo().performClick()
        onNode(hasText("Password List Customization") and hasClickAction() and hasAnyAncestor(hasTestTag("desktop_master_detail"))).performScrollTo().performClick()
        onNodeWithContentDescription("Back").performClick()
        onNode(hasText("Password List Customization") and hasAnyAncestor(hasTestTag("desktop_master_detail"))).assertExists()
        panes()
    }

    @Test fun narrowChoiceGroupSkipsDisabledRowsAndWrapsWithArrowKeys() = runDesktopComposeUiTest(width = 240, height = 600) {
        val labels = listOf("European server", "Unavailable server", "Self-hosted server")
        setContent {
            var selected by remember { mutableStateOf(0) }
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                ConnectedChoiceGroup(labels, selected, enabled = { it != 1 }) { selected = it }
            }
        }
        val first = onNodeWithText(labels.first())
        val last = onNodeWithText(labels.last())
        onNodeWithText(labels[1]).assertIsNotEnabled()
        assertTrue(first.getUnclippedBoundsInRoot().bottom <= last.getUnclippedBoundsInRoot().top)
        first.assertIsSelected().requestFocus()
        first.performKeyInput { pressKey(Key.DirectionDown) }
        last.assertIsSelected().assertIsFocused()
        last.performKeyInput { pressKey(Key.DirectionDown) }
        first.assertIsSelected().assertIsFocused()
    }

    @Test fun disconnectedSendOffersOneConnectionGuideAcrossResize() = withPage(VaultDestination.SEND) { _, width, service ->
        onNodeWithTag("desktop_master_detail").assertDoesNotExist()
        onNodeWithText("Bitwarden not connected").assertIsDisplayed()
        onNodeWithText("Connect Bitwarden").assertIsDisplayed()
        capture("send-disconnected-wide")
        runOnIdle { width.value = 500.dp }
        onNodeWithTag("desktop_split_handle").assertDoesNotExist()
        onNodeWithTag("send-connect").assertIsDisplayed().performClick()
        onNodeWithText("Sign in to Bitwarden").assertIsDisplayed()
        assertEquals(0, service.logins)
    }

    @Test fun noMatchCanBeClearedWithoutLosingConnection() = withPage(VaultDestination.SEND) { state, _, service ->
        runOnIdle { state.beginBitwardenSendLogin("https://vault.example.invalid", "synthetic@example.invalid", "synthetic") }
        waitUntil(timeoutMillis = 15_000) { state.bitwardenSends.size == 2 && !state.bitwardenSendBusy }
        runOnIdle { state.searchQuery = "missing-synthetic-item" }
        onNodeWithText("No matching Send").assertIsDisplayed()
        onNodeWithTag("send-clear-search").performClick()
        onNodeWithTag("send-row-alpha").assertIsDisplayed()
        panes()
        assertEquals(1, service.logins)
    }

    @Test fun sendCreateAndEditRetainDraftsAcrossResizeAndProtectSwitching() = withPage(VaultDestination.SEND) { state, width, service ->
        runOnIdle { state.beginBitwardenSendLogin("https://vault.example.invalid", "synthetic@example.invalid", "synthetic") }
        waitUntil(timeoutMillis = 15_000) { state.bitwardenSends.size == 2 && !state.bitwardenSendBusy }
        panes()
        onNodeWithTag("send-row-alpha").performMouseInput { doubleClick() }
        onNodeWithTag("send-edit-name").performTextReplacement("Unsaved edit")
        runOnIdle { width.value = 700.dp }
        onNodeWithTag("send-edit-name").assertTextContains("Unsaved edit")
        runOnIdle { width.value = 1200.dp }
        runOnIdle { assertTrue(state.desktopWorkspace.hasUnsavedChanges) }
        onNodeWithTag("send-row-beta").performMouseInput { click() }
        waitUntil(timeoutMillis = 5_000) { state.desktopWorkspace.leaveConfirmationVisible }
        onNodeWithText("Discard unsaved changes?").assertIsDisplayed()
        onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        onNodeWithTag("send-edit-name").assertTextContains("Unsaved edit")
        runOnIdle { assertTrue(state.desktopWorkspace.hasUnsavedChanges) }
        onNodeWithTag("send-row-beta").performMouseInput { click() }
        waitUntil(timeoutMillis = 5_000) { state.desktopWorkspace.leaveConfirmationVisible }
        onNodeWithText("Discard and continue").performClick()
        onNodeWithContentDescription("Create Send").performClick()
        onNode(hasText("Title") and hasSetTextAction()).performTextReplacement("Unsaved create")
        runOnIdle { width.value = 700.dp }
        onNode(hasText("Title") and hasSetTextAction()).assertTextContains("Unsaved create")
        runOnIdle { width.value = 1200.dp }
        panes()
        onNodeWithContentDescription("Create Send").assertIsNotEnabled()
        val save = onNodeWithTag("send-create-save").assertIsNotEnabled()
        val body = onNodeWithTag("send-create-body")
        body.performTextReplacement("Synthetic draft text")
        save.assertIsEnabled()
        val searchBar = onNodeWithTag("desktop-page-toolbar").getUnclippedBoundsInRoot()
        val editorBar = onNodeWithTag("desktop-detail-toolbar").getUnclippedBoundsInRoot()
        assertTrue(searchBar.right <= editorBar.left && searchBar.top == editorBar.top && searchBar.bottom == editorBar.bottom)
        capture("send-create-wide")
        val detail = hasAnyAncestor(hasTestTag("desktop_master_detail"))
        val text = onNode(hasText("Text") and hasClickAction() and detail)
        val file = onNode(hasText("File") and hasClickAction() and detail)
        text.assertIsSelected().requestFocus()
        text.performKeyInput { pressKey(Key.DirectionRight) }
        file.assertIsSelected().assertIsFocused()
        body.assertDoesNotExist()
        save.assertIsNotEnabled()
        file.performKeyInput { pressKey(Key.DirectionLeft) }
        body.assertTextContains("Synthetic draft text")
        onNodeWithTag("send-create-days").assertDoesNotExist()
        onNodeWithTag("send-create-options").performScrollTo().performClick()
        val days = onNodeWithTag("send-create-days")
        val limit = onNodeWithTag("send-create-limit")
        val hasError = SemanticsMatcher.keyIsDefined(SemanticsProperties.Error)
        days.performScrollTo().performTextReplacement("31")
        days.assert(hasError)
        save.assertIsNotEnabled()
        days.performTextReplacement("30")
        days.assert(!hasError)
        save.assertIsEnabled()
        limit.performTextReplacement("0")
        limit.assert(hasError)
        save.assertIsNotEnabled()
        capture("send-create-options")
        val options = onNodeWithTag("send-create-options")
        options.performScrollTo().performClick()
        options.assertTextContains("Maximum access count", substring = true)
        save.assertIsNotEnabled()
        options.performClick()
        limit.assert(hasError).performTextReplacement("1")
        limit.assert(!hasError)
        onNodeWithTag("send-create-options").performScrollTo().performClick()
        days.assertDoesNotExist()
        onNodeWithTag("send-create-options").performClick()
        days.assertTextContains("30")
        limit.assertTextContains("1")
        save.assertIsEnabled()
        assertEquals(0, service.writes)
    }

    @Test fun selectedSendFileSurvivesResizeAndIsClearedOnlyAfterDiscard() = withPage(VaultDestination.SEND) { state, width, service ->
        runOnIdle { state.beginBitwardenSendLogin("https://vault.example.invalid", "synthetic@example.invalid", "synthetic") }
        waitUntil(timeoutMillis = 15_000) { state.bitwardenSends.size == 2 && !state.bitwardenSendBusy }
        onNodeWithContentDescription("Create Send").performClick()
        onNode(hasText("File") and hasClickAction() and hasAnyAncestor(hasTestTag("desktop_master_detail"))).performScrollTo().performClick()
        onNodeWithText("Select file").performScrollTo().performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithText("synthetic-send.txt", substring = true).fetchSemanticsNodes().isNotEmpty() }
        val original = service.fileBytes.copyOf()
        runOnIdle { width.value = 700.dp }
        assertContentEquals(original, service.fileBytes)
        runOnIdle { width.value = 1200.dp }
        panes()
        assertContentEquals(original, service.fileBytes)
        capture("send-file-wide")
        onNodeWithContentDescription("Back").performClick()
        onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        assertContentEquals(original, service.fileBytes)
        onNodeWithContentDescription("Back").performClick()
        onNodeWithText("Discard and continue").performClick()
        assertTrue(service.fileBytes.all { it == 0.toByte() })
        assertEquals(0, service.writes)
    }

    @Test fun rightClickEditSavesTheSameSendAfterResize() = withPage(VaultDestination.SEND) { state, width, service ->
        runOnIdle { state.beginBitwardenSendLogin("https://vault.example.invalid", "synthetic@example.invalid", "synthetic") }
        waitUntil(timeoutMillis = 15_000) { state.bitwardenSends.size == 2 && !state.bitwardenSendBusy }
        onNodeWithTag("send-row-alpha").performMouseInput { rightClick() }
        onNode(hasText("Edit Send") and hasAnyAncestor(isPopup())).performClick()
        onNodeWithTag("send-edit-name").performTextReplacement("Saved resized Send")
        runOnIdle { width.value = 700.dp }
        onNodeWithTag("send-edit-name").assertTextContains("Saved resized Send")
        runOnIdle { width.value = 1200.dp }
        onNodeWithTag("send-edit-save").performClick()
        waitUntil(timeoutMillis = 15_000) { !state.bitwardenSendBusy && state.bitwardenSends.first { it.id == "alpha" }.name == "Saved resized Send" }
        assertEquals(1, service.writes)
        assertEquals("alpha", service.edits.single().first.id)
        assertEquals("Synthetic body alpha", service.edits.single().second.text)
        assertEquals("Synthetic beta", state.bitwardenSends.first { it.id == "beta" }.name)
        panes()
    }

    @Test fun chineseLargeFontPagesRetainTheirActions() {
        listOf(VaultDestination.GENERATOR, VaultDestination.SEND, VaultDestination.SETTINGS).forEach { destination ->
            withPage(destination, language = VaultLanguage.CHINESE, fontScale = 1.5f) { _, _, _ ->
                if (destination == VaultDestination.SEND) {
                    onNodeWithTag("desktop_master_detail").assertDoesNotExist()
                    onNodeWithTag("send-connect").assertIsDisplayed()
                } else panes()
                if (destination == VaultDestination.GENERATOR) waitUntil(timeoutMillis = 15_000) {
                    onAllNodesWithTag("generator_result").fetchSemanticsNodes().isNotEmpty()
                }
                if (destination == VaultDestination.GENERATOR) {
                    val value = onNodeWithTag("generator-result-value", useUnmergedTree = true).getUnclippedBoundsInRoot()
                    val viewport = onNodeWithTag("generator-result-viewport", useUnmergedTree = true).getUnclippedBoundsInRoot()
                    assertTrue(value.bottom - value.top <= viewport.bottom - viewport.top,
                        "A 20-character password must remain fully visible at large font scale")
                }
                capture("${destination.name.lowercase()}-zh-large")
            }
        }
    }

    private fun ComposeUiTest.panes() {
        onNodeWithTag("desktop_master_list").assertIsDisplayed()
        onNodeWithTag("desktop_master_detail").assertIsDisplayed()
        onNodeWithTag("desktop_split_handle").assertIsDisplayed()
    }

    private fun withPage(destination: VaultDestination, language: VaultLanguage = VaultLanguage.ENGLISH, fontScale: Float = 1f, height: Int = 1000, body: ComposeUiTest.(VaultAppState, MutableState<Dp>, SendService) -> Unit) {
        MigrationInteractionFixture().use { fixture ->
            runBlocking { assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER)); fixture.service.lock() }
            runDesktopComposeUiTest(width = 1200, height = height) {
                lateinit var state: VaultAppState
                val width = mutableStateOf(1200.dp)
                val sendService = SendService()
                setContent {
                    val scope = rememberCoroutineScope()
                    state = remember { VaultAppState(fixture.service, scope, System::currentTimeMillis, bitwardenSendService = sendService, fileGateway = sendService.fileGateway) }
                    state.desktopWorkspace.enabled = true
                    LaunchedEffect(state) { state.initialize(); state.unlock(MASTER); state.selectDestination(destination) }
                    CompositionLocalProvider(LocalDesktopWorkspace provides state.desktopWorkspace, LocalDensity provides Density(1f, fontScale)) {
                        MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.DARK) {
                            Surface(Modifier.width(width.value).fillMaxHeight().testTag("utility-page")) { if (state.isUnlocked) when (destination) {
                                VaultDestination.GENERATOR -> GeneratorVaultScreen(state)
                                VaultDestination.SEND -> SendVaultScreen(state)
                                else -> SettingsScreen(state)
                            } }
                            if (state.desktopWorkspace.leaveConfirmationVisible) DesktopLeaveConfirmation(state.desktopWorkspace)
                        } }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { state.isUnlocked && !state.isBusy }
                waitForIdle()
                body(state, width, sendService)
            }
        }
    }

    private fun ComposeUiTest.capture(name: String) {
        val bitmap = onNodeWithTag("utility-page").captureToImage(); val pixels = bitmap.toPixelMap()
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) image.setRGB(x, y, pixels[x, y].toArgb())
        val directory = File(System.getProperty("monica.kmp.uiEvidenceDir"), "utility-layout-20261123").apply { mkdirs() }
        ImageIO.write(image, "png", File(directory, "$name.png"))
    }

    private class SendService : BitwardenSendService {
        var logins = 0
        var writes = 0
        val edits = mutableListOf<Pair<BitwardenSendItem, BitwardenSendEditDraft>>()
        val fileBytes = byteArrayOf(83, 89, 78, 84, 72, 69, 84, 73, 67)
        val fileGateway = object : ExchangeFileGateway {
            override suspend fun open(types: List<ExchangeFileType>) = ExchangeFile("synthetic-send.txt", fileBytes)
            override suspend fun save(request: ExchangeSaveRequest): String? = error("unused")
        }
        private val connection = BitwardenSendConnection("https://vault.example.invalid", "https://identity.example.invalid", "https://api.example.invalid",
            "synthetic@example.invalid", "synthetic-device", "synthetic-token", vaultKeyBase64 = "synthetic-key", premium = true)
        private var items = listOf("alpha", "beta").map { BitwardenSendItem(it, "access-$it", "synthetic-key", 0, "Synthetic $it",
            textContent = "Synthetic body $it", deletionAtEpochMillis = System.currentTimeMillis() + 7L * 86_400_000L) }
        override suspend fun beginLogin(vaultUrl: String, email: String, password: String, captchaResponse: String?): BitwardenLoginResult {
            logins++; return BitwardenLoginResult.Ready(connection)
        }
        override suspend fun sync(connection: BitwardenSendConnection) = BitwardenSendSyncResult(connection, items)
        override suspend fun submitTwoFactor(pendingSessionId: String, code: String, provider: Int, remember: Boolean): BitwardenLoginResult = error("unused")
        override suspend fun requestEmailCode(pendingSessionId: String): Boolean = error("unused")
        override suspend fun createTextSend(connection: BitwardenSendConnection, draft: BitwardenTextSendDraft, nowEpochMillis: Long): BitwardenSendCreateResult { writes++; error("unexpected write") }
        override suspend fun createFileSend(connection: BitwardenSendConnection, draft: BitwardenFileSendDraft, nowEpochMillis: Long): BitwardenSendCreateResult { writes++; error("unexpected write") }
        override suspend fun deleteSend(connection: BitwardenSendConnection, sendId: String): BitwardenSendConnection { writes++; error("unexpected write") }
        override suspend fun editSend(connection: BitwardenSendConnection, expected: BitwardenSendItem, draft: BitwardenSendEditDraft, nowEpochMillis: Long): BitwardenSendCreateResult {
            writes++; edits += expected to draft
            val updated = expected.copy(name = draft.name, textContent = draft.text, notes = draft.notes)
            items = items.map { if (it.id == updated.id) updated else it }
            return BitwardenSendCreateResult(connection, updated)
        }
        override fun cancel(pendingSessionId: String) = Unit
    }

    companion object { private const val MASTER = "Synthetic-Utility-Layout-Master!" }
}
