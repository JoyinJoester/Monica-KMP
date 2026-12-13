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
                onNodeWithTag("ai-duration-5").assertIsSelected()
                onRoot().capturePageDesign("desktop-source-before-grant")
                onNodeWithTag("ai-duration-1").performClick().assertIsSelected()
                onNodeWithText("Codex").performClick()
                onNodeWithTag("ai-all-titles").assertIsSelected()
                onNodeWithTag("ai-prefix-only").performClick()
                onNodeWithText("Allow title search (AI)").assertIsNotEnabled()
                onNodeWithTag("ai-prefix-input").performTextReplacement("   ")
                onNodeWithText("Allow title search (AI)").assertIsNotEnabled()
                val prefix = onNodeWithTag("ai-prefix-input")
                prefix.performTextReplacement("Team/")
                prefix.performTextReplacement("Team/" + "x".repeat(124))
                onNodeWithText("Allow title search (AI)").assertIsNotEnabled()
                prefix.performTextReplacement("Team/")
                onRoot().capturePageDesign("desktop-source-prefix")
                runOnIdle { assertNull(bridge.grant) }
                onNodeWithText("Allow title search (AI)").performClick()
                val read = runOnIdle { assertNotNull(bridge.grant).also { assertFalse(it.manage); assertTrue(it.file.isFile) } }
                runOnIdle { assertTrue(read.remainingSeconds() in 1..60L) }
                onNodeWithTag("ai-active-scope").assertTextContains("Team/", substring = true)
                onNodeWithTag("ai-prefix-input").assertDoesNotExist()
                assertEquals("Team/", read.titlePrefix)
                onNodeWithTag("ai-requests-left").assertTextEquals("Requests left: 128")
                onNodeWithTag("ai-duration-1").assertDoesNotExist()
                onNodeWithText("[mcp_servers.monica-desktop]", substring = true).assertExists()
                onNodeWithText("mcpServers", substring = true).assertDoesNotExist()
                onNodeWithText("VS Code").performClick()
                onNodeWithText("\"servers\":", substring = true).assertExists()
                onNodeWithText("Claude Code / Cursor").performClick()
                runOnIdle { assertSame(read, bridge.grant) }
                onRoot().capturePageDesign("desktop-source-read-grant")
                onNodeWithText("Allow opening and renaming").performClick()
                onNodeWithTag("ai-requests-left").assertDoesNotExist()
                onNodeWithText("mcpServers", substring = true).assertDoesNotExist()
                runOnIdle {
                    val edit = assertNotNull(bridge.grant)
                    assertNull(edit.titlePrefix)
                    assertTrue(edit.manage && edit.file.isFile); assertNotEquals(read.file, edit.file); assertFalse(read.file.exists())
                }
                onNodeWithText("Revoke access").performClick()
                runOnIdle { assertNull(bridge.grant) }
                onNodeWithText("mcpServers",substring = true).assertDoesNotExist()
            }
        }
    }
}
