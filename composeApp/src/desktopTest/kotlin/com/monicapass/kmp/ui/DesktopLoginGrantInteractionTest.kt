package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.settings.DesktopSourceSettings
import java.io.File
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopLoginGrantInteractionTest {
    @Test fun selectingReadManagementAndRevokeProducesSeparateScopedSessions() {
        MigrationInteractionFixture().use { f ->
            lateinit var bridge: DesktopLoginBridge
            runDesktopComposeUiTest(width = 960, height = 720) {
                setContent {
                    val state = f.rememberState()
                    bridge = remember(state) { DesktopLoginBridge(File(f.directory,"sessions"),{state},{}) }
                    LaunchedEffect(state.isInitialized) {
                        if (state.isInitialized && !state.vaultExists) state.createVault("synthetic-ui-master","synthetic-ui-master")
                    }
                    DisposableEffect(bridge) { onDispose { bridge.close() } }
                    CompositionLocalProvider(LocalLoginBridge provides bridge) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) {
                          MonicaTheme(VaultThemeMode.LIGHT) {
                            Column {
                                val binary = File(f.directory,"monica-desktop-access.exe")
                                DesktopSourceSettings(binary)
                                DesktopSourceSettings(binary, management = true)
                            }
                          }
                        }
                    }
                }
                waitUntil(timeoutMillis = 20000) { onAllNodesWithText("Allow title search (AI)").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithText("Allow title search (AI)").performClick()
                val read = runOnIdle { assertNotNull(bridge.grant).also { assertFalse(it.manage); assertTrue(it.file.isFile) } }
                onNodeWithText("mcpServers",substring = true).assertExists()
                onNodeWithText("Codex").performClick()
                onNodeWithText("[mcp_servers.monica-desktop]", substring = true).assertExists()
                onNodeWithText("mcpServers", substring = true).assertDoesNotExist()
                onNodeWithText("VS Code").performClick()
                onNodeWithText("\"servers\":", substring = true).assertExists()
                onNodeWithText("Claude Code / Cursor").performClick()
                runOnIdle { assertSame(read, bridge.grant) }
                onRoot().capturePageDesign("desktop-source-read-grant")
                onNodeWithText("Allow opening and renaming").performClick()
                onNodeWithText("Codex").assertDoesNotExist()
                runOnIdle {
                    val edit = assertNotNull(bridge.grant)
                    assertTrue(edit.manage && edit.file.isFile); assertNotEquals(read.file, edit.file); assertFalse(read.file.exists())
                }
                onNodeWithText("Revoke access").performClick()
                runOnIdle { assertNull(bridge.grant) }
                onNodeWithText("mcpServers",substring = true).assertDoesNotExist()
            }
        }
    }
}
