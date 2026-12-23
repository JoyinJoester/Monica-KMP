package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.platform.*
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.vault.VaultCreateResult
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

@OptIn(ExperimentalTestApi::class)
class DesktopShortcutInteractionTest {
    @Test fun exactChordsDoNotClaimTextEditingAltGrOrOperatingSystemKeys() {
        assertEquals(DesktopCommand.CONNECTIONS, desktopCommandForKey(Key.D, ctrl = true, shift = true))
        assertEquals(DesktopCommand.NEXT_PAGE, desktopCommandForKey(Key.Tab, ctrl = true))
        assertEquals(DesktopCommand.PREVIOUS_PAGE, desktopCommandForKey(Key.Tab, ctrl = true, shift = true))
        assertEquals(DesktopCommand.BACK, desktopCommandForKey(Key.DirectionLeft, alt = true))
        assertEquals(DesktopCommand.SETTINGS, desktopCommandForKey(Key.Comma, ctrl = true))
        assertEquals(DesktopCommand.HELP, desktopCommandForKey(Key.F1))
        assertEquals(DesktopCommand.NEW_FOLDER, desktopCommandForKey(Key.N, ctrl = true, shift = true))
        listOf(Key.C, Key.X, Key.V, Key.A, Key.Z, Key.Y, Key.Enter, Key.Backspace, Key.Delete).forEach {
            assertNull(desktopCommandForKey(it, ctrl = true))
        }
        listOf(Key.F, Key.N, Key.S, Key.L, Key.R, Key.H, Key.K, Key.Tab).forEach {
            assertNull(desktopCommandForKey(it, ctrl = true, alt = true))
            assertNull(desktopCommandForKey(it, ctrl = true, meta = true))
        }
        assertNull(desktopCommandForKey(Key.F2, shift = true))
        assertNull(desktopCommandForKey(Key.F4, alt = true))
        assertNull(desktopCommandForKey(Key.S, ctrl = true, shift = true))
    }

    @Test fun focusedListEditWinsOverAnOlderSelectedDetailAndRejectsFilteredRows() = runComposeUiTest {
        val ids = mutableStateOf(listOf("new", "other"))
        val active = mutableStateOf<String?>("new")
        val enabled = mutableStateOf(true)
        val edited = mutableListOf<String>()
        setContent { MaterialTheme { DesktopCommandHost(enabled.value, modifier = Modifier.fillMaxSize()) {
            RegisterDesktopCommand(DesktopCommand.EDIT) { edited += "old-detail" }
            val focus = remember { FocusRequester() }
            Box(Modifier.size(300.dp).testTag("list").focusRequester(focus)
                .desktopListKeyboardNavigation(ids.value, active.value, { active.value = it }, {}, onEdit = { edited += it }))
            LaunchedEffect(Unit) { focus.requestFocus() }
        } } }
        onNodeWithTag("list").assertIsFocused().performKeyInput { pressKey(Key.F2) }
        assertEquals(listOf("new"), edited)
        runOnIdle { ids.value = listOf("other") }
        onNodeWithTag("list").performKeyInput { pressKey(Key.F2) }
        assertEquals(listOf("new"), edited)
        onNodeWithTag("list").performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.F2) }
        assertEquals(listOf("new", "other"), edited)
        runOnIdle { enabled.value = false }
        onNodeWithTag("list").performKeyInput { pressKey(Key.F2) }
        assertEquals(listOf("new", "other"), edited)
    }

    @Test fun disabledHostAndUnfocusedWindowCannotExecuteAnyExtendedCommand() = runComposeUiTest {
        val enabled = mutableStateOf(false)
        val focused = mutableStateOf(true)
        var count = 0
        setContent { MaterialTheme {
            val original = LocalWindowInfo.current
            val window = remember { object : WindowInfo by original { override val isWindowFocused get() = focused.value } }
            CompositionLocalProvider(LocalWindowInfo provides window) {
                DesktopCommandHost(enabled.value, Modifier.fillMaxSize().testTag("host")) {
                    DesktopCommand.entries.forEach { RegisterDesktopCommand(it) { count++ } }
                    BasicTextField("Synthetic", {}, Modifier.testTag("input"), singleLine = true)
                }
            }
        } }
        onNodeWithTag("input").performClick().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Two) }; pressKey(Key.F5) }
        assertEquals(0, count)
        runOnIdle { enabled.value = true; focused.value = false }
        onNodeWithTag("input").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Comma) }; pressKey(Key.F1) }
        assertEquals(0, count)
        runOnIdle { focused.value = true }
        onNodeWithTag("input").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Comma) } }
        assertEquals(1, count)
    }

    @Test fun searchablePaletteRunsCurrentCallbackAndCannotExecuteDisabledActions() = runComposeUiTest {
        val enabled = mutableStateOf(true)
        val version = mutableStateOf(1)
        val executed = mutableListOf<Int>()
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MaterialTheme {
            DesktopCommandHost(modifier = Modifier.fillMaxSize().testTag("host")) {
                DesktopShortcutHelpHost(true) {
                    RegisterDesktopCommand(DesktopCommand.SAVE, enabled.value) { executed += version.value }
                    BasicTextField("Synthetic editor", {}, Modifier.testTag("input"), singleLine = true)
                }
            }
        } } }
        onNodeWithTag("input").performClick().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.K) } }
        onNodeWithTag("desktop-shortcuts-search").assertIsFocused().performTextInput("Ctrl+S")
        onNodeWithTag("desktop-shortcut-SAVE").assertIsEnabled()
        runOnIdle { version.value = 2 }
        onNodeWithTag("desktop-shortcuts-search").performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 10_000) { executed.isNotEmpty() }
        assertEquals(listOf(2), executed)
        runOnIdle { enabled.value = false }
        onNodeWithTag("input").performClick().performKeyInput { pressKey(Key.F1) }
        onNodeWithTag("desktop-shortcuts-search").performTextInput("Ctrl+S")
        onNodeWithTag("desktop-shortcut-SAVE").assertIsNotEnabled()
        onNodeWithTag("desktop-shortcuts-search").performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf(2), executed)
        onNodeWithTag("desktop-shortcuts-search").performTextReplacement("no-such-synthetic-command")
        onNodeWithText("No matching actions").assertExists()
    }

    @Test fun lockingWhilePaletteIsOpenRemovesTheDialogAndPendingWork() = runComposeUiTest {
        val enabled = mutableStateOf(true)
        var saves = 0
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MaterialTheme {
            DesktopCommandHost(enabled.value, Modifier.fillMaxSize()) {
                DesktopShortcutHelpHost(enabled.value) {
                    RegisterDesktopCommand(DesktopCommand.LOCK) { enabled.value = false }
                    RegisterDesktopCommand(DesktopCommand.SAVE) { saves++ }
                    BasicTextField("Synthetic", {}, Modifier.testTag("input"), singleLine = true)
                }
            }
        } } }
        onNodeWithTag("input").performClick().performKeyInput { pressKey(Key.F1) }
        onNodeWithTag("desktop-shortcuts-dialog").assertExists()
        onNodeWithTag("desktop-shortcuts-search").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.L) } }
        waitUntil(timeoutMillis = 10_000) { !enabled.value }
        onNodeWithTag("desktop-shortcuts-dialog").assertDoesNotExist()
        runOnIdle { enabled.value = true }
        assertEquals(0, saves)
        onNodeWithTag("desktop-shortcuts-dialog").assertDoesNotExist()
    }

    @Test fun paletteRendersBothThemesAndLargeTranslatedTextWithScrollableActions() {
        listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE).forEach { language ->
            runDesktopComposeUiTest(width = 780, height = 900) {
                setContent { CompositionLocalProvider(LocalDensity provides Density(1f, if (language == VaultLanguage.CHINESE) 1.5f else 1f)) {
                    MonicaResourceProvider(language) { MonicaTheme(if (language == VaultLanguage.CHINESE) VaultThemeMode.DARK else VaultThemeMode.LIGHT) {
                        DesktopCommandHost(modifier = Modifier.fillMaxSize()) {
                            DesktopShortcutHelpHost(true) {
                                RegisterDesktopCommand(DesktopCommand.SEARCH) {}
                                RegisterDesktopCommand(DesktopCommand.SETTINGS) {}
                                BasicTextField("Synthetic", {}, Modifier.testTag("input"), singleLine = true)
                            }
                        }
                    } }
                } }
                onNodeWithTag("input").performClick().performKeyInput { pressKey(Key.F1) }
                onNodeWithTag("desktop-shortcuts-search").assertIsFocused()
                save(onNodeWithTag("desktop-shortcuts-dialog").captureToImage(), "palette-${language.name.lowercase()}")
                onNodeWithTag("desktop-shortcuts-actions").performScrollToNode(hasTestTag("desktop-shortcut-DESTINATION_9"))
                onNodeWithTag("desktop-shortcut-DESTINATION_9").assertIsDisplayed()
                onNodeWithTag("desktop-shortcuts-search").performTextInput("Ctrl+F")
                onNodeWithTag("desktop-shortcut-SEARCH").assertIsDisplayed().assertIsEnabled()
            }
        }
    }

    @Test fun queuedPaletteActionIsRevokedBeforeWindowFocusReturnsAfterLock() = runComposeUiTest {
        val enabled = mutableStateOf(true)
        val focused = mutableStateOf(true)
        var saves = 0
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MaterialTheme {
            val original = LocalWindowInfo.current
            val window = remember { object : WindowInfo by original { override val isWindowFocused get() = focused.value } }
            CompositionLocalProvider(LocalWindowInfo provides window) {
                DesktopCommandHost(enabled.value, Modifier.fillMaxSize()) {
                    DesktopShortcutHelpHost(enabled.value) {
                        RegisterDesktopCommand(DesktopCommand.SAVE) { saves++ }
                        BasicTextField("Synthetic", {}, Modifier.testTag("input"), singleLine = true)
                    }
                }
            }
        } } }
        onNodeWithTag("input").performClick().performKeyInput { pressKey(Key.F1) }
        onNodeWithTag("desktop-shortcuts-search").performTextInput("Ctrl+S")
        runOnIdle { focused.value = false }
        onNodeWithTag("desktop-shortcut-SAVE").assertIsEnabled().performClick()
        assertEquals(0, saves)
        runOnIdle { enabled.value = false }
        runOnIdle { enabled.value = true; focused.value = true }
        assertEquals(0, saves)
        onNodeWithTag("desktop-shortcuts-dialog").assertDoesNotExist()
    }

    @Test fun actualShellNavigationUsesVisibleOrderAndRetainsUnsavedDraftOnCancelledShortcutLeave() {
        MigrationInteractionFixture().use { fixture ->
            runBlocking { assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER)); fixture.service.lock() }
            runDesktopComposeUiTest(width = 1280, height = 900) {
                lateinit var state: VaultAppState
                lateinit var router: DesktopCommandRouter
                setContent {
                    state = fixture.rememberState()
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
                    state.desktopWorkspace.enabled = true
                    CompositionLocalProvider(LocalDesktopWorkspace provides state.desktopWorkspace) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MaterialTheme {
                            if (state.isUnlocked) DesktopCommandHost(modifier = Modifier.fillMaxSize().testTag("shell")) {
                                router = checkNotNull(LocalDesktopCommandRouter.current)
                                RegisterDesktopCommand(DesktopCommand.LOCK, action = state::lock)
                                PasswordVaultScreen(state)
                                if (state.desktopWorkspace.leaveConfirmationVisible) DesktopLeaveConfirmation(state.desktopWorkspace)
                            }
                        } }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { state.isUnlocked }
                fun key(key: Key) { onNodeWithTag("shell").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(key) } } }
                key(Key.Two)
                assertEquals(state.visibleDestinations[1], state.currentDestination)
                key(Key.Nine)
                assertEquals(state.visibleDestinations[1], state.currentDestination)
                key(Key.Tab)
                assertEquals(state.visibleDestinations[2], state.currentDestination)
                onNodeWithTag("shell").performKeyInput { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } } }
                assertEquals(state.visibleDestinations[1], state.currentDestination)
                key(Key.Comma); key(Key.F)
                onNode(hasText("Search settings…") and hasSetTextAction()).assertIsFocused()
                runOnIdle { state.openSettingsPage("SECURITY_ANALYSIS") }
                waitUntil(timeoutMillis = 10_000) { state.settingsDetailVisible }
                // Security analysis owns Ctrl+F while the settings overview is behind it.
                runOnIdle { assertTrue(router.isAvailable(DesktopCommand.SEARCH)) }
                key(Key.F)
                onNodeWithTag("security_search").assertIsFocused()
                val slots = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)
                key(slots[state.visibleDestinations.indexOf(VaultDestination.PASSWORDS)])
                assertEquals(VaultDestination.PASSWORDS, state.currentDestination)
                key(Key.N)
                val title = onNode(hasText("Title *") and hasSetTextAction())
                title.performTextInput("Synthetic keyboard draft")
                waitUntil(timeoutMillis = 10_000) { state.desktopWorkspace.hasUnsavedChanges }
                val before = fixture.vaultFile.readBytes()
                title.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Comma) } }
                onNodeWithText("Discard unsaved changes?").assertExists()
                onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
                title.assertTextContains("Synthetic keyboard draft")
                assertEquals(VaultDestination.PASSWORDS, state.currentDestination)
                assertContentEquals(before, fixture.vaultFile.readBytes())
                title.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.L) } }
                waitUntil(timeoutMillis = 10_000) { !state.isUnlocked }
                assertFalse(state.desktopWorkspace.hasUnsavedChanges)
                assertContentEquals(before, fixture.vaultFile.readBytes())
            }
        }
    }

    @Test fun actualNoteListF2UsesTheSameSingleItemScopeAsItsContextMenu() {
        MigrationInteractionFixture().use { fixture ->
            runBlocking {
                assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER))
                listOf("a", "b", "c").forEach { id -> fixture.service.saveSecureItem(
                    VaultSecureItem(id, VaultSecureItemType.NOTE, "Synthetic note $id", note = VaultNoteData("Synthetic body")),
                    changedAtEpochMillis = 1) }
                fixture.service.lock()
            }
            runDesktopComposeUiTest(width = 1280, height = 900) {
                lateinit var state: VaultAppState
                setContent {
                    state = fixture.rememberState()
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
                    state.desktopWorkspace.enabled = true
                    CompositionLocalProvider(LocalDesktopWorkspace provides state.desktopWorkspace) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MaterialTheme {
                            if (state.isUnlocked) DesktopCommandHost(modifier = Modifier.fillMaxSize()) { PasswordVaultScreen(state) }
                        } }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { state.isUnlocked }
                runOnIdle { state.selectDestination(VaultDestination.NOTES) }
                val list = onNodeWithTag("note-list-keyboard")
                list.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
                list.assertIsFocused().performKeyInput { pressKey(Key.DirectionDown); withKeyDown(Key.CtrlLeft) { pressKey(Key.A) }; pressKey(Key.F2) }
                runOnIdle { assertFalse(state.isSecondaryEditorOpen) }
                // Removing the active row from the batch makes its own context scope single.
                list.performKeyInput { pressKey(Key.Spacebar); pressKey(Key.F2) }
                waitUntil(timeoutMillis = 10_000) { state.isSecondaryEditorOpen }
                assertTrue(assertNotNull(state.secondaryEditorItemId) in setOf("a", "b", "c"))
            }
        }
    }

    private fun save(bitmap: ImageBitmap, name: String) {
        val pixels = bitmap.toPixelMap()
        val output = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) output.setRGB(x, y, pixels[x, y].toArgb())
        val directory = File(System.getProperty("monica.kmp.uiEvidenceDir"), "shortcuts-20261118").apply { mkdirs() }
        ImageIO.write(output, "png", File(directory, "$name.png"))
    }
    companion object { private const val MASTER = "Synthetic-Keyboard-Shortcut-Master!" }
}
