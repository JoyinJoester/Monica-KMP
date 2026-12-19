package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.ui.settings.SecurityAnalysisScreen
import com.monicapass.kmp.ui.settings.DesktopSecurityToolContent
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopWorkflowInteractionTest {
    @Test fun batchMenuExplainsScopeDisablesSingleActionsAndArrowsWrapThroughEnabledActions() = menu(3) { events ->
        onNodeWithTag("context_target").performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithTag("desktop_menu_scope").assertTextEquals("3 items selected")
        onAllNodesWithTag("desktop_menu_selection_hint").assertCountEquals(1)
        onNodeWithText("Open").assertIsNotEnabled().performMouseInput { click() }
        onNodeWithText("Edit").assertIsNotEnabled()
        assertTrue(events.isEmpty())
        onNodeWithText("Select").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        onNodeWithText("Delete").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        onNodeWithText("Select").assertIsFocused().performKeyInput { pressKey(Key.MoveEnd) }
        onNodeWithText("Delete").assertIsFocused().performKeyInput { pressKey(Key.MoveHome) }
        onNodeWithText("Select").assertIsFocused()
        save(onNodeWithTag("desktop_item_context_menu").captureToImage(), "batch-menu-light")
        onNodeWithText("Select").performKeyInput { pressKey(Key.F2) }
        assertTrue(events.isEmpty())
        onNodeWithText("Select").performKeyInput { pressKey(Key.Escape) }
        onNodeWithTag("desktop_item_context_menu").assertDoesNotExist()
    }

    @Test fun keyboardContextMenuFromFocusedListSupportsF2WithoutChangingTextEditing() = menu(1, dark = true, keyboardOnly = true) { events ->
        onNodeWithTag("context_target").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        onNodeWithTag("context_target").assertIsFocused()
        onNodeWithTag("context_target").performKeyInput { keyDown(Key.ShiftLeft); pressKey(Key.F10); keyUp(Key.ShiftLeft) }
        onNodeWithText("Open").assertIsFocused()
        save(onNodeWithTag("desktop_item_context_menu").captureToImage(), "single-menu-dark")
        onNodeWithText("Open").performKeyInput { pressKey(Key.F2) }
        assertEquals(listOf("edit"), events)
        onNodeWithTag("desktop_item_context_menu").assertDoesNotExist()
        onNodeWithTag("native_text").performTextInput("Synthetic")
        onNodeWithTag("native_text").performKeyInput { keyDown(Key.CtrlLeft); pressKey(Key.A); keyUp(Key.CtrlLeft) }
        onNodeWithTag("native_text").performTextInput("Replacement")
        onNodeWithTag("native_text").assertTextEquals("Replacement")
        assertEquals(listOf("edit"), events)
    }

    @Test fun largeTextMenuKeepsLastActionReachableAndDispatchesOnlyThatAction() = menu(2, dark = true, large = true) { events ->
        onNodeWithTag("context_target").performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithText("Delete").performScrollTo().assertIsDisplayed()
        save(onNodeWithTag("desktop_item_context_menu").captureToImage(), "batch-menu-large-text")
        onNodeWithText("Delete").performClick()
        assertEquals(listOf("delete"), events)
    }

    @Test fun desktopAnalysisKeepsCategoriesVisibleWhileExactResultsChange() = analysis { report, opens, _ ->
        onNodeWithTag("security_analysis_desktop_split").assertIsDisplayed()
        onNodeWithTag("security_analysis_all").assertIsDisplayed()
        onNodeWithTag("security_issue_WEAK").performClick()
        onNodeWithTag("security_issue_STALE").assertIsDisplayed()
        onNodeWithTag("security_entry_weak").assertIsDisplayed()
        onNodeWithTag("security_entry_old").assertDoesNotExist()
        onNodeWithTag("security_issue_WEAK").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        save(onRoot().captureToImage(), "analysis-desktop-light")
        onNodeWithTag("security_issue_INSECURE_WEBSITE").performClick()
        onNodeWithTag("security_entry_old").assertIsDisplayed()
        onNodeWithTag("security_entry_weak").assertDoesNotExist()
        onNodeWithTag("security_issue_STALE").performClick()
        onNodeWithTag("security_issue_INSECURE_WEBSITE").assertIsNotSelected()
        onNodeWithTag("security_issue_STALE").assertIsSelected()
        onNodeWithTag("security_entry_old").performClick()
        assertEquals(listOf("old"), opens)
        runOnIdle { report.value = analyzePasswordSecurity(records().take(1), NOW) }
        onNodeWithTag("security_entry_old").assertDoesNotExist()
        onNodeWithText("No accounts have this risk.").assertIsDisplayed()
        onNodeWithTag("security_analysis_all").performClick()
        onNodeWithTag("security_entry_weak").assertIsDisplayed()
    }

    @Test fun desktopAnalysisAtLargeTextFallsBackToScrollableNavigationAndRetainsWindowAction() = analysis(width = 680, height = 720, large = true, dark = true) { _, _, windows ->
        onNodeWithTag("security_analysis_desktop_split").assertDoesNotExist()
        onNodeWithTag("security_issue_INSECURE_WEBSITE").performScrollTo().performClick()
        onNodeWithTag("security_entry_old").assertIsDisplayed()
        save(onRoot().captureToImage(), "analysis-desktop-large-text")
        onNodeWithTag("security_analysis_window_action").performClick()
        assertEquals(1, windows.value)
    }

    @Test fun realPasswordListBatchRightClickAndKeyboardMenuUseVisibleProjectScope() {
        MigrationInteractionFixture().use { fixture ->
            runBlocking { fixture.service.create(MASTER); records().forEach { fixture.service.upsert(it) }; fixture.service.lock() }
            runDesktopComposeUiTest(width = 1180, height = 900) {
                lateinit var state: VaultAppState
                setContent {
                    state = fixture.rememberState()
                    state.desktopWorkspace.enabled = true
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        if (state.isUnlocked) PasswordVaultScreen(state)
                    } }
                }
                waitUntil(timeoutMillis = 15_000) { state.isUnlocked }
                val original = fixture.vaultFile.readBytes()
                onNode(hasText("Synthetic weak") and hasAnyAncestor(hasTestTag("password_list")), useUnmergedTree = true).performMultiModalInput {
                    key { keyDown(Key.CtrlLeft) }; mouse { click() }; key { keyUp(Key.CtrlLeft) }
                }
                onNodeWithText("1 items selected").assertExists()
                onNode(hasText("Synthetic old") and hasAnyAncestor(hasTestTag("password_list")), useUnmergedTree = true).performMultiModalInput {
                    key { keyDown(Key.CtrlLeft) }; mouse { click() }; key { keyUp(Key.CtrlLeft) }
                }
                onNodeWithText("2 items selected").assertExists()
                onNode(hasText("Synthetic weak") and hasAnyAncestor(hasTestTag("password_list")), useUnmergedTree = true).performMouseInput { click(button = MouseButton.Secondary) }
                onNodeWithTag("desktop_menu_scope").assertTextEquals("2 items selected")
                onNode(hasText("Edit") and hasAnyAncestor(isPopup())).assertIsNotEnabled()
                onNode(hasText("Delete") and hasAnyAncestor(isPopup())).performClick()
                onNodeWithTag("desktop_item_context_menu").assertDoesNotExist()
                assertContentEquals(original, fixture.vaultFile.readBytes())
                onNodeWithText("Cancel").performClick()
                onNodeWithTag("password_list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
                onNodeWithTag("password_list").performKeyInput { keyDown(Key.ShiftLeft); pressKey(Key.F10); keyUp(Key.ShiftLeft) }
                onNodeWithTag("desktop_menu_scope").assertTextEquals("2 items selected")
                onNode(hasText("Select item") and hasAnyAncestor(isPopup())).performKeyInput { pressKey(Key.Escape) }
                assertContentEquals(original, fixture.vaultFile.readBytes())
                // Right-clicking an unselected row must not reuse the remaining selection.
                onNode(hasText("Synthetic weak") and hasAnyAncestor(hasTestTag("password_list")), useUnmergedTree = true).performMultiModalInput {
                    key { keyDown(Key.CtrlLeft) }; mouse { click() }; key { keyUp(Key.CtrlLeft) }
                }
                onNodeWithText("1 items selected").assertExists()
                onNode(hasText("Synthetic weak") and hasAnyAncestor(hasTestTag("password_list")), useUnmergedTree = true).performMouseInput { click(button = MouseButton.Secondary) }
                onNodeWithTag("desktop_menu_scope").assertTextEquals("Current item")
                onNode(hasText("Edit") and hasAnyAncestor(isPopup())).assertIsEnabled()
                onNode(hasText("Edit") and hasAnyAncestor(isPopup())).performKeyInput { pressKey(Key.Escape) }
                runOnIdle { state.searchQuery = "weak" }
                onNodeWithText("1 items selected").assertDoesNotExist()
                onNode(hasText("Synthetic weak") and hasAnyAncestor(hasTestTag("password_list")), useUnmergedTree = true).performMouseInput { click(button = MouseButton.Secondary) }
                onNodeWithTag("desktop_menu_scope").assertTextEquals("Current item")
                onNode(hasText("Edit") and hasAnyAncestor(isPopup())).assertIsEnabled().performKeyInput { pressKey(Key.Escape) }
                assertContentEquals(original, fixture.vaultFile.readBytes())
            }
        }
    }

    @Test fun toolRecordNavigationWaitsForDraftDecisionAndLockRevokesPendingNavigation() = toolFixture { state, fixture, version, activated ->
        val original = fixture.vaultFile.readBytes()
        runOnIdle { state.select("old"); state.desktopWorkspace.track("synthetic-draft", true) }
        onNodeWithTag("security_entry_weak").performClick()
        runOnIdle {
            assertEquals(1, activated.value)
            assertTrue(state.desktopWorkspace.leaveConfirmationVisible)
            assertEquals("old", state.selectedEntryId)
            state.desktopWorkspace.cancelLeave()
        }
        onNodeWithTag("security_entry_weak").performClick()
        var closes = 0
        runOnIdle {
            state.desktopSecurityTool.attachNative { closes++ }
            state.lock()
            assertEquals(1, closes)
            assertFalse(state.desktopSecurityTool.isOpenFor(true, version))
            assertFalse(state.desktopWorkspace.leaveConfirmationVisible)
            state.desktopWorkspace.discardAndLeave()
            assertNull(state.selectedEntryId)
        }
        onNodeWithTag("security_analysis_screen").assertDoesNotExist()
        assertContentEquals(original, fixture.vaultFile.readBytes())
    }

    @Test fun dockingReadOnlyToolUsesLeaveConfirmationAndReturnsToAnalysisWithoutVaultWrites() = toolFixture { state, fixture, version, activated ->
        val original = fixture.vaultFile.readBytes()
        runOnIdle { state.desktopWorkspace.track("synthetic-draft", true) }
        onNodeWithTag("security_analysis_window_action").performClick()
        runOnIdle {
            assertEquals(1, activated.value)
            assertTrue(state.desktopSecurityTool.isOpenFor(true, version))
            assertTrue(state.desktopWorkspace.leaveConfirmationVisible)
            state.desktopWorkspace.discardAndLeave()
            assertFalse(state.desktopSecurityTool.isOpenFor(true, version))
            assertEquals("SECURITY_ANALYSIS", state.requestedSettingsPage)
            assertEquals(VaultDestination.SETTINGS, state.currentDestination)
        }
        onNodeWithTag("security_analysis_screen").assertDoesNotExist()
        assertContentEquals(original, fixture.vaultFile.readBytes())
    }

    private fun toolFixture(block: ComposeUiTest.(VaultAppState, MigrationInteractionFixture, Long, MutableState<Int>) -> Unit) {
        MigrationInteractionFixture().use { fixture ->
            runBlocking { fixture.service.create(MASTER); records().forEach { fixture.service.upsert(it) }; fixture.service.lock() }
            runDesktopComposeUiTest(width = 1180, height = 1000) {
                lateinit var state: VaultAppState
                val version = mutableStateOf<Long?>(null); val activated = mutableStateOf(0)
                setContent {
                    state = fixture.rememberState()
                    state.desktopWorkspace.enabled = true
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
                    LaunchedEffect(state.isUnlocked) { if (state.isUnlocked && version.value == null) {
                        version.value = state.desktopSessionVersion; state.desktopSecurityTool.open(state.desktopSessionVersion)
                    } }
                    MonicaTheme(VaultThemeMode.LIGHT) {
                        version.value?.let { DesktopSecurityToolContent(state, it, true) { activated.value++ } }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { state.isUnlocked && version.value != null }
                block(state, fixture, checkNotNull(version.value), activated)
            }
        }
    }

    private fun menu(count: Int, dark: Boolean = false, large: Boolean = false, keyboardOnly: Boolean = false,
        block: ComposeUiTest.(MutableList<String>) -> Unit) = runDesktopComposeUiTest(width = 700, height = if (large) 360 else 600) {
        val events = mutableListOf<String>()
        setContent { CompositionLocalProvider(LocalDensity provides Density(1f, if (large) 1.7f else 1f)) {
            MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(if (dark) VaultThemeMode.DARK else VaultThemeMode.LIGHT) {
                Column {
                    DesktopItemContextMenu(listOf(
                        DesktopMenuAction("Open", MonicaIcons.Field.document, singleItemOnly = true, shortcut = DesktopMenuShortcut.OPEN) { events += "open" },
                        DesktopMenuAction("Edit", MonicaIcons.Action.edit, singleItemOnly = true, shortcut = DesktopMenuShortcut.EDIT) { events += "edit" },
                        DesktopMenuAction("Select", MonicaIcons.Action.checklist, group = DesktopMenuGroup.SELECTION) { events += "select" },
                        DesktopMenuAction("Favorite", MonicaIcons.Action.favorite, group = DesktopMenuGroup.ORGANIZE) { events += "favorite" },
                        DesktopMenuAction("Delete", MonicaIcons.Action.delete, destructive = true) { events += "delete" },
                    ).withDesktopSelectionScope(count), keyboardOnly) {
                        Box(Modifier.size(180.dp, 60.dp).testTag("context_target").desktopListKeyboardNavigation(listOf("a"), "a", {}, {})) { Text("Target") }
                    }
                    var text by remember { mutableStateOf("") }
                    OutlinedTextField(text, { text = it }, Modifier.testTag("native_text"))
                }
            } }
        } }
        block(events)
    }

    private fun analysis(width: Int = 1180, height: Int = 1000, large: Boolean = false, dark: Boolean = false,
        block: ComposeUiTest.(MutableState<PasswordSecurityReport>, MutableList<String>, MutableState<Int>) -> Unit) = runDesktopComposeUiTest(width = width, height = height) {
        val report = mutableStateOf(analyzePasswordSecurity(records(), NOW)); val opens = mutableListOf<String>(); val windows = mutableStateOf(0)
        setContent { CompositionLocalProvider(LocalDensity provides Density(1f, if (large) 1.6f else 1f)) {
            MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(if (dark) VaultThemeMode.DARK else VaultThemeMode.LIGHT) {
                SecurityAnalysisScreen(report.value, {}, { opens += it }, desktopLayout = true, onWindowAction = { windows.value++ })
            } }
        } }
        block(report, opens, windows)
    }

    private fun save(image: ImageBitmap, name: String) {
        val pixels = image.toPixelMap(); val output = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until image.height) for (x in 0 until image.width) output.setRGB(x, y, pixels[x, y].toArgb())
        val dir = File(System.getProperty("monica.kmp.uiEvidenceDir"), "desktop-workflows-20261117").apply { mkdirs() }
        ImageIO.write(output, "png", File(dir, "$name.png"))
    }
    companion object {
        const val NOW = 1_900_000_000_000L
        const val MASTER = "Desktop-Workflow-Synthetic-Master!"
        fun records() = listOf(VaultEntry("weak", "Synthetic weak", "user", "short", updatedAtEpochMillis = NOW),
            VaultEntry("old", "Synthetic old", "user", "Q7!n4@rP9#kL2%sT", website = "http://example.invalid", updatedAtEpochMillis = 1))
    }
}
