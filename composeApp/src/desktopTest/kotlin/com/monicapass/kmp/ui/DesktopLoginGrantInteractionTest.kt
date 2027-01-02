package com.monicapass.kmp.ui

import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.settings.DesktopSourceSettings
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import java.io.File
import java.util.concurrent.CompletableFuture
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopLoginGrantInteractionTest {
    @Test fun mcpFromSettingsDisplaysOnlyTheSelectedLoginInTheDetailPane() {
        MigrationInteractionFixture().use { f ->
            runBlocking {
                f.service.create("synthetic-ui-master")
                f.service.upsert(VaultEntry("other-id", "Other Login", "fixture-private-other", "fixture-private-value"))
                f.service.upsert(VaultEntry("agent-id", "Team/Review Login", "fixture-private-agent", "fixture-private-value"))
                f.service.lock()
            }
            runDesktopComposeUiTest(width = 1280, height = 920) {
                lateinit var state: VaultAppState
                setContent {
                    state = f.rememberState()
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock("synthetic-ui-master") }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) {
                        MonicaTheme(VaultThemeMode.LIGHT) { if (state.isUnlocked) PasswordVaultScreen(state) }
                    }
                }
                waitUntil(timeoutMillis = 20_000) { state.isUnlocked && state.entries.size == 2 }
                runOnIdle { state.select("other-id"); state.selectDestination(VaultDestination.SETTINGS) }
                onNodeWithTag("password_detail_list").assertDoesNotExist()
                DesktopLoginBridge(File(f.directory, "sessions"), { state }, {}).use { bridge ->
                    val file = runOnIdle {
                        bridge.enable(bridge.choices().single { it.kind == "local" }, false, titlePrefix = "Team/")
                        assertNotNull(bridge.grant).file
                    }
                    val call = CompletableFuture.runAsync { verifyDesktopMcp(packagedProxyForTest(), file) }
                    waitUntil(timeoutMillis = 20_000) { call.isDone }
                    call.join()
                    val detail = hasAnyAncestor(hasTestTag("password_detail_list"))
                    onNode(hasText("Team/Review Login") and detail).assertIsDisplayed()
                    onNode(hasText("Other Login") and detail).assertDoesNotExist()
                    runOnIdle { assertNull(state.requestedPasswordDetailId) }
                    onRoot().capturePageDesign("desktop-mcp-open-detail")
                }
            }
        }
    }

    @Test fun selectingReadManagementAndRevokeProducesSeparateScopedSessions() {
        MigrationInteractionFixture().use { f ->
            lateinit var bridge: DesktopLoginBridge
            runDesktopComposeUiTest(width = 960, height = 720) {
                var width by mutableStateOf(960.dp)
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
                            Column(Modifier.width(width)) {
                                val binary = File(f.directory,"monica-desktop-access.exe")
                                DesktopSourceSettings(binary)
                                DesktopSourceSettings(binary, management = true)
                            }
                          }
                        }
                    }
                }
                waitUntil(timeoutMillis = 20000) { onAllNodesWithText("Allow AI to search and open").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("ai-duration-5").assertIsSelected()
                onRoot().capturePageDesign("desktop-source-before-grant")
                onNodeWithTag("ai-duration-1").performClick().assertIsSelected()
                onNodeWithText("Claude Code / Cursor").performClick()
                onNodeWithText("Codex").performClick()
                runOnIdle { width = 380.dp }
                onNodeWithText("Codex").assertIsDisplayed()
                onNodeWithTag("ai-duration-1").assertIsSelected()
                onRoot().capturePageDesign("desktop-source-narrow")
                runOnIdle { width = 960.dp }
                onNodeWithTag("ai-all-titles").assertIsSelected()
                onNodeWithTag("ai-prefix-only").performClick()
                onNodeWithText("Allow AI to search and open").assertIsNotEnabled()
                onNodeWithTag("ai-prefix-input").performTextReplacement("   ")
                onNodeWithText("Allow AI to search and open").assertIsNotEnabled()
                val prefix = onNodeWithTag("ai-prefix-input")
                prefix.performTextReplacement("Team/")
                prefix.performTextReplacement("Team/" + "x".repeat(124))
                onNodeWithText("Allow AI to search and open").assertIsNotEnabled()
                prefix.performTextReplacement("Team/")
                onRoot().capturePageDesign("desktop-source-prefix")
                runOnIdle { assertNull(bridge.grant) }
                onNodeWithText("Allow AI to search and open").performClick()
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
