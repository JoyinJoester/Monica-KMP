package com.monicapass.kmp.platform

import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.platform.globalfill.GlobalFillMessage
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.ProviderSearchKind
import com.monicapass.kmp.providers.ProviderSearchResult
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.capturePageDesign
import com.monicapass.kmp.vault.*
import java.awt.*
import java.awt.event.ActionEvent
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopQuickSearchTest {
    @Test fun duplicateTitlesKeepTheirSourceAndEscapeDoesNotOpenAnotherRow() = runDesktopComposeUiTest(width = 540, height = 670) {
        val rows = listOf(
            ProviderSearchResult(ProviderSearchKind.KEEPASS, "First", "same", "rev", "First", "Example", "user", "example.test"),
            ProviderSearchResult(ProviderSearchKind.MDBX, "Second", "same", "rev", "Second", "Example", "", "",
                mdbxType = "note", readOnly = true),
        )
        val opened = mutableListOf<String>()
        var dismissed = false
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) {
                    DesktopQuickSearchDialog(rows, emptyList(), false, false, "Ctrl+Alt+K", false,
                        GlobalFillMessage.NONE, {}, { opened += it.sourceId }, { dismissed = true })
                } }
            }
        }
        val query = onNodeWithTag("desktop_quick_query").assertIsFocused()
        onNodeWithText("Read only", substring = true).assertIsDisplayed()
        onNodeWithTag("desktop_quick_search_dialog").capturePageDesign("quick-search-dark-150")
        onNodeWithTag("desktop_quick_shortcut_toggle").performClick()
        onNodeWithTag("desktop_quick_shortcut_input").assertIsFocused().performKeyInput { pressKey(Key.Escape) }
        assertFalse(dismissed)
        query.assertIsFocused().performTextInput("example")
        query.performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.Enter) }
        assertEquals(listOf("Second"), opened)
        query.performKeyInput { pressKey(Key.Escape) }
        assertTrue(dismissed)
        assertEquals(1, opened.size)
    }

    @Test fun trayRestoresLockedWindowAndSearchesOnlyAfterUnlock() {
        assumeTrue(com.sun.jna.Platform.isWindows() && SystemTray.isSupported())
        val directory = Files.createTempDirectory("monica-quick-search-").toFile()
        directory.resolve("global-fill-shortcut.txt").writeText("Ctrl+Alt+Shift+F23")
        directory.resolve("quick-search-shortcut.txt").writeText("Ctrl+Alt+Shift+F24")
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking {
            vault.create("synthetic-master")
            vault.saveUiPreferences(vault.getUiPreferences().copy(quickSetupCompleted = true))
            vault.upsert(VaultEntry("test", "Synthetic search", "user", "secret"))
            vault.lock()
        }
        val frame = Frame("Synthetic quick search")
        val original = SystemTray.getSystemTray().trayIcons.toSet()
        val preferences = DesktopWorkspacePreferences(directory.resolve("ui.properties"))
        val restorer = DesktopMainWindowRestorer(frame, {}, {})
        lateinit var app: VaultAppState
        val controller = DesktopGlobalFillController(frame, preferences, directory, { app }, restorer::restore, {})
        try {
            runDesktopComposeUiTest(width = 1000, height = 760) {
                setContent {
                    val scope = rememberCoroutineScope()
                    app = remember { VaultAppState(vault, scope, System::currentTimeMillis).apply { desktopWorkspace.enabled = true } }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        if (app.isUnlocked) controller.QuickSearchHost(app)
                    } }
                }
                waitForIdle()
                EventQueue.invokeAndWait {
                    frame.setSize(320, 200)
                    frame.isVisible = true
                    frame.extendedState = Frame.ICONIFIED
                    frame.isVisible = false
                    controller.start()
                    val tray = SystemTray.getSystemTray().trayIcons.single { it !in original }
                    val search = tray.popupMenu.getItem(2)
                    search.actionListeners.forEach { it.actionPerformed(ActionEvent(search, ActionEvent.ACTION_PERFORMED, "search")) }
                }
                EventQueue.invokeAndWait {
                    assertTrue(frame.isVisible)
                    assertEquals(0, frame.extendedState and Frame.ICONIFIED)
                }
                onNodeWithTag("desktop_quick_query").assertDoesNotExist()
                runOnIdle { app.unlock("synthetic-master") }
                waitUntil(timeoutMillis = 15_000) { app.providers.searchComplete }
                onNodeWithText("Read only", substring = true).assertDoesNotExist()
                onNodeWithTag("desktop_quick_search_dialog").capturePageDesign("quick-search-light")
                onNodeWithTag("desktop_quick_query").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
                waitUntil(timeoutMillis = 10_000) { app.requestedPasswordDetailId == "test" }
                runOnIdle { app.desktopWorkspace.track("draft", true); controller.showQuickSearch() }
                EventQueue.invokeAndWait { }
                waitForIdle()
                assertTrue(app.desktopWorkspace.hasUnsavedChanges)
                assertFalse(app.providers.searchVisible)
                runOnIdle { app.lock() }
            }
        } finally {
            controller.close()
            restorer.close()
            preferences.close()
            EventQueue.invokeAndWait { frame.dispose() }
            vault.close()
        }
    }
}
