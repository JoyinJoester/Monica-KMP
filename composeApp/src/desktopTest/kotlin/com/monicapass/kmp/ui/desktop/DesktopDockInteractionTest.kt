package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.MigrationInteractionFixture
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.navigation.DesktopDock
import com.monicapass.kmp.ui.platform.LocalAppResumed
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.settings.SettingsPage
import org.jetbrains.compose.resources.getString
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.dock_edit
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopDockInteractionTest {
    @Test fun physicalKeyPageOpensFromPasskeysAndReturnsWithoutLeavingItsDock() = withDock(fullScreen = true) { state, _, _ ->
        onNodeWithTag("dock_item_PASSKEY").performClick()
        capture("passkey-capsule")
        onNodeWithTag("passkey_more").performClick()
        onNodeWithTag("passkey_physical_key").performClick()
        onNodeWithTag("physical_key_page").assertIsDisplayed()
        onNodeWithText("Find USB key").assertIsDisplayed()
        onNodeWithText("NFC").assertIsDisplayed()
        capture("physical-key-manager")
        onNodeWithContentDescription("Back").performClick()
        onNodeWithTag("passkey_page").assertIsDisplayed()
        assertEquals(VaultDestination.PASSKEY, state.currentDestination)
        onNodeWithTag("dock_icon_PASSKEY").assertIsSelected()
    }

    @Test fun passkeyIsAnIndependentPageAndCanBeHiddenAcrossReopen() = withDock(fullScreen = true) { state, fixture, _ ->
        onNodeWithTag("dock_item_PASSKEY").performClick()
        waitUntil { state.currentDestination == VaultDestination.PASSKEY }
        onNodeWithTag("passkey_page").assertIsDisplayed()
        onNodeWithTag("dock_icon_PASSKEY").assertIsSelected()
        onNodeWithTag("dock_icon_AUTHENTICATOR").assertIsNotSelected()
        onNodeWithTag("dock_item_PASSKEY").performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithText("Hide from Dock").performClick()
        waitUntil { VaultDestination.PASSKEY !in state.visibleDestinations }
        assertEquals(VaultDestination.PASSKEY, state.currentDestination)
        onNodeWithTag("passkey_page").assertIsDisplayed()
        cold(fixture, state)
        val reader = fixture.newService()
        try { runBlocking {
            assertIs<VaultOpenResult.Success>(reader.unlock(MASTER))
            val prefs = reader.getUiPreferences()
            assertEquals(5, prefs.defaultsVersion)
            assertFalse(VaultDestination.PASSKEY in state.navigationPolicy.restoreDestinations(
                prefs.destinationOrder.map(VaultDestination::valueOf), prefs.defaultsVersion))
        } } finally { reader.close() }
    }

    @Test fun settingsMouseNavigationSurvivesEditorResetInTheActualDesktopShell() = withDock(fullScreen = true, workspaceEnabled = true) { state, fixture, _ ->
        onNodeWithTag("dock_settings").performMouseInput { click() }
        val before = fixture.vaultFile.readBytes()
        val inList = hasAnyAncestor(hasTestTag("desktop_master_list"))
        val categoryLabel = runBlocking { getString(SettingsPage.CATEGORIES.label) }
        val search = onNode(hasTestTag("settings-overview-search"))
        onNode(hasText(categoryLabel) and hasClickAction() and !hasSetTextAction() and inList).assertDoesNotExist()
        search.performTextInput(categoryLabel)
        onNode(hasText(categoryLabel) and hasClickAction() and !hasSetTextAction() and inList).assertDoesNotExist()
        search.performTextReplacement("")
        runOnIdle { state.openSettingsPage(SettingsPage.CATEGORIES.name) }
        waitForIdle()
        assertFalse(state.settingsDetailVisible)

        for (page in listOf(SettingsPage.SECURITY, SettingsPage.PERMISSIONS,
            SettingsPage.DATA, SettingsPage.AUTOFILL,
            SettingsPage.COMMON_ACCOUNTS, SettingsPage.TRASH, SettingsPage.THEME, SettingsPage.COLOR_SCHEME,
            SettingsPage.LANGUAGE, SettingsPage.NAVIGATION, SettingsPage.PAGE_CUSTOMIZATION, SettingsPage.ABOUT,
            SettingsPage.DEVELOPER)) {
            val label = runBlocking { getString(page.label) }
            onNode(hasText(label) and hasClickAction() and hasAnyAncestor(hasTestTag("desktop_master_list")))
                .performScrollTo().performMouseInput { click() }
            waitForIdle()
            assertTrue(state.settingsDetailVisible, "The actual shell must keep the selected settings page: $page")
            val detailLabel = runBlocking { getString(when (page) {
                SettingsPage.NAVIGATION -> Res.string.dock_edit
                else -> page.label
            }) }
            onNode(hasText(detailLabel) and hasAnyAncestor(hasTestTag("desktop_master_detail")) and
                !hasAnyAncestor(hasScrollAction())).assertIsDisplayed()
            if (page == SettingsPage.SECURITY) capture("settings-shell-security", directory = compactEvidenceDirectory())
        }
        assertContentEquals(before, fixture.vaultFile.readBytes())
    }

    @Test fun settingsSearchStaysInDirectoryOnWideDesktop() = checkSettingsToolbar(1180, 1f)

    @Test fun compactSettingsToolbarWorksAtLargeText() = checkSettingsToolbar(780, 1.5f)

    private fun checkSettingsToolbar(width: Int, fontScale: Float) = withDock(
        fullScreen = true, workspaceEnabled = true, width = width, height = 760, fontScale = fontScale,
    ) { _, _, _ ->
        onNodeWithContentDescription("Settings", useUnmergedTree = true).performMouseInput { click() }
        val inList = hasAnyAncestor(hasTestTag("desktop_master_list"))
        val search = onNode(hasTestTag("settings-overview-search"))
        val shield = onNode(hasContentDescription("Security Analysis") and hasAnyAncestor(hasTestTag("settings-overview-toolbar")))
        val first = onNode(hasText("Master Password & Locking") and hasClickAction() and inList)
        val last = onNode(hasText("Developer Settings") and hasClickAction() and inList)
        val bar = onNode(hasTestTag("settings-overview-toolbar") and inList).assertIsDisplayed()
        val barBounds = bar.fetchSemanticsNode().boundsInRoot
        val title = onNode(hasText("Settings") and hasAnyAncestor(hasTestTag("settings-overview-toolbar")))
        onNode(hasText("Security Analysis") and inList).assertDoesNotExist()
        val searchBounds = search.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        if (width >= 900) title.assertDoesNotExist() else {
            val titleBounds = title.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(titleBounds.right <= searchBounds.left, "The page title must leave the search field unobstructed")
        }
        val shieldBounds = shield.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(searchBounds.right <= shieldBounds.left && shieldBounds.center.y in searchBounds.top..searchBounds.bottom,
            "Security must stay alongside the search field")
        assertTrue(searchBounds.left >= barBounds.left && shieldBounds.right <= barBounds.right)
        capture("settings-toolbar-$width")
        last.performScrollTo().assertIsDisplayed()
        first.assertIsNotDisplayed()
        assertEquals(barBounds, bar.fetchSemanticsNode().boundsInRoot)
        assertEquals(searchBounds, search.fetchSemanticsNode().boundsInRoot)
        assertEquals(shieldBounds, shield.fetchSemanticsNode().boundsInRoot)

        search.performMouseInput { click() }
        search.performTextInput("screenshot")
        onNode(hasText("Screenshot Protection") and hasClickAction() and inList).assertIsDisplayed()
        onAllNodes(isToggleable() and inList).assertCountEquals(0)
        last.assertDoesNotExist()
        shield.performMouseInput { click() }
        onNodeWithTag("security_analysis_back").assertIsDisplayed().performMouseInput { click() }
        search.assertIsDisplayed().assertTextContains("screenshot")
        onNodeWithContentDescription("Clear settings search").performMouseInput { click() }
        search.assertIsFocused()
        first.assertIsDisplayed()
        last.assertExists()
    }

    @Test fun compactSettingsMouseNavigationAndBackKeepTheActualShellUsableAtLargeText() = withDock(
        fullScreen = true, workspaceEnabled = true, width = 780, height = 760, fontScale = 1.5f,
    ) { state, fixture, _ ->
        onNodeWithContentDescription("Settings", useUnmergedTree = true).performMouseInput { click() }
        val before = fixture.vaultFile.readBytes()
        onNode(hasText("Master Password & Locking") and hasClickAction()).performScrollTo().performMouseInput { click() }
        waitForIdle()
        assertTrue(state.settingsDetailVisible)
        onNodeWithText("Reset Master Password").assertIsDisplayed()
        onNode(hasContentDescription("Back") and hasAnyAncestor(hasTestTag("desktop_master_detail"))).performMouseInput { click() }
        waitForIdle()
        assertFalse(state.settingsDetailVisible)
        val appearanceLabel = runBlocking { getString(SettingsPage.THEME.label) }
        onNode(hasText(appearanceLabel) and hasClickAction()).performScrollTo().performMouseInput { click() }
        waitForIdle()
        assertTrue(state.settingsDetailVisible)
        onNode(hasText(appearanceLabel) and hasAnyAncestor(hasTestTag("desktop_master_detail")) and
            !hasAnyAncestor(hasScrollAction())).assertIsDisplayed()
        capture("settings-shell-compact-theme", directory = compactEvidenceDirectory())
        assertContentEquals(before, fixture.vaultFile.readBytes())
    }
    @Test fun actualPasswordEditorRetainsDraftWhenItsDockEntryIsHidden() = withDock(fullScreen = true) { state, _, _ ->
        onNodeWithContentDescription("Add Password").performClick()
        val title = hasText("Title *") and hasSetTextAction()
        waitUntil(timeoutMillis = 15_000) { onAllNodes(title).fetchSemanticsNodes().isNotEmpty() }
        onNode(title).performTextInput("Retain this unsaved draft")
        onNodeWithTag("dock_item_PASSWORDS").performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithText("Hide from Dock").performClick()
        waitUntil(timeoutMillis = 15_000) { VaultDestination.PASSWORDS !in state.visibleDestinations }
        assertTrue(state.isAddDialogOpen)
        onNode(title).assertTextContains("Retain this unsaved draft")
        onNodeWithTag("dock_item_AUTHENTICATOR").performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithText("Edit Dock").performClick()
        capture("actual-workspace-hidden-current")
        onNodeWithTag("dock_done").performClick()
        onNode(title).assertTextContains("Retain this unsaved draft")
    }

    @Test fun rightClickBlankAreaShowsHiddenItemsAndClosePreservesCurrentPageAndColdSettings() = withDock { state, fixture, _ ->
        val settingsBefore = onNodeWithTag("dock_settings").fetchSemanticsNode().boundsInRoot
        onNodeWithTag("desktop_dock").performMouseInput { click(Offset(40f, 620f), MouseButton.Secondary) }
        val menuBounds = onNodeWithTag("desktop_item_context_menu").fetchSemanticsNode().boundsInRoot
        assertTrue(menuBounds.width <= 200f, "A one-action Dock menu must not stretch to a wide action panel: $menuBounds")
        assertTrue(menuBounds.height <= 48f, "A one-action Dock menu must have compact vertical padding: $menuBounds")
        capture("dock-one-action", onNodeWithTag("desktop_item_context_menu"), compactEvidenceDirectory())
        onNodeWithText("Edit Dock").performClick()
        onNodeWithTag("dock_hidden_divider").assertIsDisplayed()
        onNodeWithTag("dock_item_NOTES").assertExists()
        onNodeWithTag("dock_hide_SETTINGS").assertDoesNotExist()
        assertEquals(settingsBefore, onNodeWithTag("dock_settings").fetchSemanticsNode().boundsInRoot)
        onNodeWithTag("dock_hide_PASSWORDS").performMouseInput { click() }
        waitUntil(timeoutMillis = 15_000) { VaultDestination.PASSWORDS !in state.visibleDestinations }
        assertEquals(VaultDestination.PASSWORDS, state.currentDestination)
        onNodeWithTag("dock_hide_PASSWORDS").assertDoesNotExist()
        onNodeWithTag("dock_item_PASSWORDS").assertExists()
        capture("edit-hidden-password")
        onNodeWithTag("dock_done").performClick()
        onNodeWithTag("dock_item_PASSWORDS").assertDoesNotExist()
        onNodeWithTag("dock_settings").assertIsDisplayed()
        cold(fixture, state)
    }

    @Test fun immediateMouseDragReordersOnlyOnReleaseAndColdReopens() = withDock { state, fixture, _ ->
        edit()
        val before = fixture.vaultFile.readBytes()
        val order = state.navigationDestinationOrder
        drag("dock_item_PASSWORDS", "dock_item_AUTHENTICATOR") {
            assertEquals(order, state.navigationDestinationOrder)
            assertContentEquals(before, fixture.vaultFile.readBytes())
            root().performMouseInput { release() }
        }
        waitUntil(timeoutMillis = 15_000) { state.visibleDestinations.getOrNull(1) == VaultDestination.AUTHENTICATOR }
        assertEquals(VaultDestination.VAULT_V2, state.visibleDestinations.first())
        assertEquals(VaultDestination.PASSWORDS, state.visibleDestinations[2])
        cold(fixture, state)
    }

    @Test fun draggingHiddenItemAboveDividerAddsAndDraggingItBackHides() = withDock { state, fixture, _ ->
        edit()
        drag("dock_item_NOTES", "dock_item_AUTHENTICATOR") { root().performMouseInput { release() } }
        waitUntil(timeoutMillis = 15_000) { VaultDestination.NOTES in state.visibleDestinations }
        onNodeWithTag("dock_hide_NOTES").assertExists()
        assertEquals(VaultDestination.PASSWORDS, state.currentDestination)
        capture("drag-added-note")
        drag("dock_item_NOTES", "dock_hidden_divider") { root().performMouseInput { release() } }
        waitUntil(timeoutMillis = 15_000) { VaultDestination.NOTES !in state.visibleDestinations }
        cold(fixture, state)
    }

    @OptIn(InternalComposeUiApi::class)
    @Test fun cancelledDragAndBackgroundNeverSavePreview() = withDock { state, fixture, resumed ->
        edit()
        val before = fixture.vaultFile.readBytes()
        val order = state.navigationDestinationOrder
        drag("dock_item_PASSWORDS", "dock_item_AUTHENTICATOR") {
            runOnUiThread { (this as SkikoComposeUiTest).scene.cancelPointerInput() }
            root().performMouseInput { release() }
        }
        waitForIdle()
        assertEquals(order, state.navigationDestinationOrder)
        assertContentEquals(before, fixture.vaultFile.readBytes())
        drag("dock_item_PASSWORDS", "dock_item_AUTHENTICATOR") {
            runOnIdle { resumed.value = false }
            mainClock.advanceTimeByFrame(); waitForIdle()
            root().performMouseInput { release() }
        }
        waitForIdle()
        onNodeWithTag("dock_done").assertDoesNotExist()
        assertContentEquals(before, fixture.vaultFile.readBytes())
    }

    @Test fun lockingDuringDragDiscardsPreviewAndUnlockRestoresSavedOrder() = withDock { state, fixture, _ ->
        edit()
        val before = fixture.vaultFile.readBytes()
        val order = state.navigationDestinationOrder
        drag("dock_item_PASSWORDS", "dock_item_AUTHENTICATOR") {
            runOnIdle { state.lock() }
            mainClock.advanceTimeByFrame(); waitForIdle()
            root().performMouseInput { release() }
        }
        waitUntil(timeoutMillis = 15_000) { !state.isUnlocked }
        onNodeWithTag("desktop_dock").assertDoesNotExist()
        assertContentEquals(before, fixture.vaultFile.readBytes())
        runOnIdle { state.unlock(MASTER) }
        waitUntil(timeoutMillis = 15_000) { state.isUnlocked }
        onNodeWithTag("dock_done").assertDoesNotExist()
        assertEquals(order, state.navigationDestinationOrder)
        cold(fixture, state)
    }

    @Test fun contextMenuHideRestoreLastTabGuardAndEscape() = withDock { state, fixture, _ ->
        onNodeWithTag("dock_item_WALLET").performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithText("Hide from Dock").performClick()
        waitUntil(timeoutMillis = 15_000) { VaultDestination.WALLET !in state.visibleDestinations }
        edit()
        onNodeWithTag("dock_item_WALLET").performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithText("Add to Dock").performClick()
        waitUntil(timeoutMillis = 15_000) { VaultDestination.WALLET in state.visibleDestinations }
        onNodeWithTag("dock_hide_WALLET").performClick()
        waitUntil(timeoutMillis = 15_000) { VaultDestination.WALLET !in state.visibleDestinations }
        onNodeWithTag("dock_hide_AUTHENTICATOR").performClick()
        waitUntil(timeoutMillis = 15_000) { VaultDestination.AUTHENTICATOR !in state.visibleDestinations }
        onNodeWithTag("dock_hide_PASSKEY").performClick()
        onNodeWithTag("dock_hide_VAULT_V2").performClick()
        waitUntil(timeoutMillis = 15_000) { state.visibleDestinations.size == 2 }
        onNodeWithTag("dock_hide_PASSWORDS").assertIsNotEnabled()
        onNodeWithTag("desktop_dock").performKeyInput { pressKey(Key.Escape) }
        onNodeWithTag("dock_done").assertDoesNotExist()
        onNodeWithTag("dock_settings").assertIsDisplayed()
        cold(fixture, state)
    }

    @Test fun sidebarAdaptsAcrossResizesWithoutLosingSearchOrDraft() {
        MigrationInteractionFixture().use { fixture ->
            runBlocking {
                assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER))
                fixture.service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true,
                    language = "en", reduceAnimations = false,
                    destinationOrder = listOf("PASSWORDS", "AUTHENTICATOR", "WALLET", "SETTINGS"),
                    navigationDestinationOrder = listOf("PASSWORDS", "AUTHENTICATOR", "WALLET", "NOTES", "GENERATOR", "STEAM")))
                fixture.service.lock()
            }
            runDesktopComposeUiTest(width = 1280, height = 900) {
                lateinit var state: VaultAppState
                val hostWidth = mutableStateOf(1240.dp)
                setContent {
                    state = fixture.rememberState()
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
                    CompositionLocalProvider(LocalAppResumed provides true, LocalDensity provides Density(1f, 1f)) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) {
                            MonicaTheme(themeMode = VaultThemeMode.DARK) {
                                Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.TopStart) {
                                    Surface(Modifier.width(hostWidth.value).fillMaxHeight().testTag("dock_test_root")) {
                                        if (state.isUnlocked) PasswordVaultScreen(state)
                                    }
                                }
                            }
                        }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { state.isUnlocked }
                waitForIdle()

                fun assertSidebar() {
                    val sidebar = onNodeWithTag("desktop_dock").fetchSemanticsNode().boundsInRoot
                    assertTrue(sidebar.width in 168f..230f)
                    val database = onNodeWithTag("sidebar-database").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                    assertTrue(database.bottom <= onNodeWithTag("dock_list").fetchSemanticsNode().boundsInRoot.top)
                    val inSidebar = hasAnyAncestor(hasTestTag("desktop_dock"))
                    for (label in listOf("Passwords", "Authenticator", "Card Wallet", "Settings")) {
                        val icon = onNode(hasContentDescription(label) and inSidebar, useUnmergedTree = true)
                            .fetchSemanticsNode().boundsInRoot
                        val text = onNode(hasText(label) and inSidebar, useUnmergedTree = true)
                            .fetchSemanticsNode().boundsInRoot
                        assertTrue(icon.right < text.left && text.right <= sidebar.right)
                        assertEquals(icon.center.y, text.center.y, 1f, label)
                    }
                }
                assertSidebar()
                assertTrue(onNodeWithTag("password-detail-pane").fetchSemanticsNode().boundsInRoot.width >= 370f)
                capture("sidebar-1240")
                onNodeWithTag("dock_collapse_toggle").performClick()
                waitForIdle()
                onNodeWithTag("sidebar-database-name", useUnmergedTree = true).assertDoesNotExist()
                onNodeWithTag("sidebar-database").performClick()
                onNodeWithTag("sidebar-source-local").assertIsDisplayed().performClick()
                assertEquals("local", state.selectedPasswordSourceKey)
                capture("sidebar-collapsed")
                onNodeWithTag("dock_collapse_toggle").performClick()
                waitForIdle()
                assertSidebar()

                // Search state remains mounted while the viewport changes.
                onNodeWithTag("topbar-search-input").performClick()
                waitForIdle()
                onNodeWithTag("topbar-search-input").assertIsDisplayed().assertIsFocused().performTextInput("rail-query")
                for (width in listOf(1080.dp, 1240.dp)) {
                    runOnIdle { hostWidth.value = width }
                    waitForIdle()
                    assertSidebar()
                    assertEquals("rail-query", state.searchQuery)
                    onNodeWithTag("topbar-search-input").assertIsDisplayed().assertIsFocused().assertTextContains("rail-query")
                }
                onNodeWithTag("topbar-search-clear").performClick()
                waitForIdle()

                // Preserve drafts and first-frame split layout across desktop/compact sizes.
                onNodeWithContentDescription("Add Password").performClick()
                val titleField = hasText("Title *") and hasSetTextAction()
                waitUntil(timeoutMillis = 15_000) { onAllNodes(titleField).fetchSemanticsNodes().isNotEmpty() }
                onNode(titleField).performTextInput("Draft-Across-Resize")
                waitForIdle()

                val advancing = mainClock.autoAdvance
                mainClock.autoAdvance = false
                try {
                    hostWidth.value = 1080.dp
                    mainClock.advanceTimeByFrame()
                    val dockAt1080 = onNodeWithTag("desktop_dock").fetchSemanticsNode().boundsInRoot.width
                    val detailAt1080 = onNodeWithTag("password-detail-pane").fetchSemanticsNode().boundsInRoot.width
                    assertTrue(dockAt1080 in 168f..230f)
                    assertTrue(detailAt1080 >= 370f, "Detail width $detailAt1080 must stay >= 370dp at 1080dp")

                    hostWidth.value = 900.dp
                    mainClock.advanceTimeByFrame()
                    val dockAt900 = onNodeWithTag("desktop_dock").fetchSemanticsNode().boundsInRoot.width
                    val detailAt900 = onNodeWithTag("password-detail-pane").fetchSemanticsNode().boundsInRoot.width
                    assertTrue(dockAt900 in 52f..80f)
                    onNodeWithTag("sidebar-database").assertIsDisplayed()
                    assertTrue(detailAt900 >= 370f, "Detail width $detailAt900 must stay >= 370dp at 900dp")

                    hostWidth.value = 840.dp
                    mainClock.advanceTimeByFrame()
                    assertEquals(0, onAllNodesWithTag("desktop_dock").fetchSemanticsNodes().size)
                } finally {
                    mainClock.autoAdvance = advancing
                }
                hostWidth.value = 1240.dp
                waitForIdle()
                onNode(titleField).assertIsDisplayed().assertTextContains("Draft-Across-Resize")

                // Settings and other destinations retain the same sidebar.
                onNodeWithContentDescription("Back").performClick()
                waitForIdle()
                onNodeWithTag("dock_settings").performClick()
                waitForIdle()
                assertEquals(VaultDestination.SETTINGS, state.currentDestination)
                assertSidebar()
                val appearanceLabel = runBlocking { getString(SettingsPage.THEME.label) }
                onNode(hasText(appearanceLabel) and hasClickAction()).performClick()
                waitForIdle()
                onNodeWithText("Dark").assertIsDisplayed()

                onNodeWithTag("dock_item_WALLET").performClick()
                waitForIdle()
                assertEquals(VaultDestination.WALLET, state.currentDestination)
                assertSidebar()
            }
        }
    }

    @Test fun largeFontScrollKeepsSettingsFixedAndHiddenItemCanBeRestoredFromMenu() = withDock(fontScale = 1.5f, height = 650) { state, _, _ ->
        edit()
        val fixed = onNodeWithTag("dock_settings").fetchSemanticsNode().boundsInRoot
        onNodeWithTag("dock_list").performScrollToNode(hasTestTag("dock_item_GENERATOR"))
        onNodeWithTag("dock_item_GENERATOR").assertIsDisplayed().performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithText("Add to Dock").performClick()
        waitUntil(timeoutMillis = 15_000) { VaultDestination.GENERATOR in state.visibleDestinations }
        assertEquals(fixed, onNodeWithTag("dock_settings").fetchSemanticsNode().boundsInRoot)
        onNodeWithTag("dock_list").performScrollToIndex(0)
        val labelLayouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        onNodeWithText("Authenticator", useUnmergedTree = true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(labelLayouts) }
        assertEquals(1, labelLayouts.single().lineCount)
        assertFalse(labelLayouts.single().didOverflowHeight)
        onNodeWithContentDescription("Authenticator", useUnmergedTree = true).assertIsDisplayed()
        capture("large-font-edit")
    }

    private fun ComposeUiTest.edit() {
        onNodeWithTag("dock_item_PASSWORDS").performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithText("Edit Dock").performClick()
        onNodeWithTag("dock_done").assertIsDisplayed()
    }

    private fun ComposeUiTest.root() = onNodeWithTag("dock_test_root")

    private fun ComposeUiTest.drag(from: String, to: String, end: ComposeUiTest.() -> Unit) {
        val start = onNodeWithTag(from).fetchSemanticsNode().boundsInRoot.center
        val target = onNodeWithTag(to).fetchSemanticsNode().boundsInRoot.center
        val advancing = mainClock.autoAdvance
        mainClock.autoAdvance = false
        try {
            root().performMouseInput { moveTo(start); press(); moveBy(Offset(0f, if (target.y > start.y) 20f else -20f), delayMillis = 16) }
            repeat(4) { mainClock.advanceTimeByFrame(); waitForIdle() }
            onNodeWithTag("dock_drag_active").assertExists()
            root().performMouseInput { moveTo(target, delayMillis = 64) }
            mainClock.advanceTimeBy(180); waitForIdle()
            end()
        } finally { mainClock.autoAdvance = advancing }
    }

    private fun cold(fixture: MigrationInteractionFixture, state: VaultAppState) {
        val reader = fixture.newService()
        try { runBlocking {
            assertIs<VaultOpenResult.Success>(reader.unlock(MASTER))
            val prefs = reader.getUiPreferences()
            assertEquals(state.visibleDestinations, state.navigationPolicy.restoreDestinations(
                prefs.destinationOrder.map(VaultDestination::valueOf), prefs.defaultsVersion))
            assertEquals(state.navigationDestinationOrder, state.navigationPolicy.restoreDestinationOrder(
                prefs.navigationDestinationOrder.map(VaultDestination::valueOf), prefs.defaultsVersion))
        } } finally { reader.close() }
    }

    private fun withDock(fontScale: Float = 1f, height: Int = 1000, fullScreen: Boolean = false, workspaceEnabled: Boolean = false,
        width: Int = if (fullScreen) 1180 else 900,
        body: ComposeUiTest.(VaultAppState, MigrationInteractionFixture, MutableState<Boolean>) -> Unit) {
        MigrationInteractionFixture().use { fixture ->
            runBlocking {
                assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER))
                fixture.service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true,
                    language = "en", reduceAnimations = true,
                    destinationOrder = listOf("PASSWORDS", "AUTHENTICATOR", "WALLET", "SETTINGS"),
                    navigationDestinationOrder = listOf("PASSWORDS", "AUTHENTICATOR", "WALLET", "NOTES", "GENERATOR", "STEAM")))
                fixture.service.lock()
            }
            runDesktopComposeUiTest(width = width, height = height) {
                lateinit var state: VaultAppState
                val resumed = mutableStateOf(true)
                setContent {
                    state = fixture.rememberState()
                    SideEffect { state.desktopWorkspace.enabled = workspaceEnabled }
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
                    CompositionLocalProvider(LocalAppResumed provides resumed.value, LocalDensity provides Density(1f, fontScale),
                        LocalDesktopWorkspace provides state.desktopWorkspace.takeIf { workspaceEnabled }) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(themeMode = VaultThemeMode.DARK) {
                            Surface(Modifier.fillMaxSize().testTag("dock_test_root")) {
                                if (fullScreen) { if (state.isUnlocked) PasswordVaultScreen(state) }
                                else Row { if (state.isUnlocked) DesktopDock(state, state::selectDestination)
                                    Column(Modifier.padding(24.dp)) {
                                        Text("Synthetic workspace", style = MaterialTheme.typography.headlineSmall)
                                        Text("Dock editing preserves the current page and its draft.")
                                    }
                                }
                            }
                        } }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { state.isUnlocked }
                try { body(state, fixture, resumed) } catch (failure: Throwable) {
                    runCatching { capture("failure-${System.nanoTime()}") }; throw failure
                }
            }
        }
    }

    private fun evidenceDirectory(name: String): File? =
        System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it, name) }

    private fun compactEvidenceDirectory() = evidenceDirectory("compact-menus")

    private fun ComposeUiTest.capture(name: String, node: SemanticsNodeInteraction = root(),
        directory: File? = evidenceDirectory("dock")) {
        val dir = directory?.apply { mkdirs() } ?: return
        val bitmap = node.captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height); bitmap.readPixels(pixels)
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        ImageIO.write(image, "png", File(dir, "$name.png"))
        File(dir, "$name.txt").writeText(node.printToString())
    }

    companion object { private const val MASTER = "Synthetic-Dock-Master!" }
}

