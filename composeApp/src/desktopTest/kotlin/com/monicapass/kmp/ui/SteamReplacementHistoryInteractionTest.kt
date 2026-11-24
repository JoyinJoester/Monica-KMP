package com.monicapass.kmp.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.ui.providers.ProviderWorkspaceScreen
import com.monicapass.kmp.ui.secondary.SteamVaultScreen
import kotlinx.coroutines.*
import java.io.File
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class SteamReplacementHistoryInteractionTest {
    @Test fun actualHistoryEntryReviewCancelAndSingleRestoreWorkInFiveLargeDarkLocales() {
        for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            SteamSessionWriteFixture(missingNativeSteamRaw).use { f ->
                val first = f.completedHistory()
                runDesktopComposeUiTest(width = 1280, height = 1000) {
                    setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                        MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.DARK) { SteamVaultScreen(f.app) } }
                    } }
                    onNodeWithTag("steam_history_open").assertIsDisplayed().performMouseInput { click() }
                    waitUntil(timeoutMillis = 10_000) { f.state.steamReplacementHistoryVisible && !f.state.busy }
                    onNodeWithTag("steam_history_dialog").assertExists()
                    onNodeWithTag("steam_history_select_${first.id}").performScrollTo().performMouseInput { click() }
                    onNodeWithTag("steam_history_restore").assertIsEnabled()
                    val root = onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_history_review")))
                    val pixels = root.captureToImage().toPixelMap()
                    val bitmap = BufferedImage(pixels.width, pixels.height, BufferedImage.TYPE_INT_ARGB)
                    for (y in 0 until pixels.height) for (x in 0 until pixels.width) bitmap.setRGB(x, y, pixels[x, y].toArgb())
                    val output = File("C:/Users/joyins/Desktop/Monica-all/Monica-KMP/docs/design/20261119-complete-pc/native/steam-history")
                    output.mkdirs(); ImageIO.write(bitmap, "png", File(output, "${language.name.lowercase()}-review-large-dark.png"))
                    val before = f.server.requests.toList()
                    onNodeWithTag("steam_history_restore").performMouseInput { click(button = MouseButton.Secondary) }
                    runOnIdle { assertEquals(before, f.server.requests) }
                    root.performKeyInput { pressKey(Key.Escape) }
                    onNodeWithTag("steam_history_review").assertDoesNotExist()
                    onNodeWithTag("steam_history_dialog").assertExists()
                    onNodeWithTag("steam_history_select_${first.id}").performScrollTo().performMouseInput { click() }
                    onNodeWithTag("steam_history_close").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
                    onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_history_review"))).performKeyInput {
                        keyDown(Key.ShiftLeft); pressKey(Key.Tab); keyUp(Key.ShiftLeft); pressKey(Key.Enter)
                    }
                    waitUntil(timeoutMillis = 20_000) { !f.state.busy && !f.state.steamReplacementHistoryVisible }
                    assertNull(f.state.problem); assertEquals(2, f.server.allocations); assertEquals(2, f.server.uploads); assertEquals(2, f.server.deletes)
                    assertEquals(missingNativeSteamRaw, f.server.decryptPayload("new2"))
                }
            }
        }
    }

    @Test fun actualProviderProtectedHistoryRequiresFreshPasswordAndEscapeDiscardsIt() = runBlocking {
        ReplacementFixture(missingNativeSteamRaw).use { f ->
            f.vault.create(ReplacementFixture.MASTER); f.server.protect(); f.service.restoreCached(f.account, f.server.snapshot())
            val first = f.replaceProtected(f.server.password)
            val key = "bitwarden:${f.account.providerIdentity()}"
            val saved = SavedBitwardenConnection(first.view.account, first.view.snapshot)
            f.vault.saveProviderConnections(ProviderConnections(bitwarden = listOf(saved),
                bitwardenSteamReplacementHistory = mapOf(key to listOf(first.record))), f.vault.sessionGeneration, expected = f.vault.getProviderConnections())
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val app = VaultAppState(f.vault, scope, System::currentTimeMillis, bitwardenVaultService = f.service,
                backupPayloadStore = JvmBackupPayloadStore(File(f.root, "payloads")))
            try {
                app.desktopWorkspace.enabled = true; app.unlock(ReplacementFixture.MASTER)
                withTimeout(20_000) { while (!app.isUnlocked || app.isBusy) delay(5) }
                val state = app.providers; state.show(); state.openBitwarden(saved)
                withTimeout(20_000) { while (state.busy) delay(5) }
                runDesktopComposeUiTest(width = 1280, height = 1000) {
                    setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) { ProviderWorkspaceScreen(app) } } }
                    onNodeWithTag("steam_history_open").assertIsDisplayed().performMouseInput { click() }
                    waitUntil(timeoutMillis = 10_000) { state.steamReplacementHistoryVisible && !state.busy }
                    onNodeWithTag("steam_history_select_${first.record.id}").performScrollTo().performMouseInput { click() }
                    onNodeWithTag("steam_history_restore").performMouseInput { click() }
                    onAllNodesWithText("Confirm to view").assertCountEquals(0)
                    val before = f.server.requests.toList()
                    onNodeWithTag("provider-protected-password").performTextInput(f.server.password)
                    onNode(isRoot() and hasAnyDescendant(hasTestTag("provider-protected-password"))).performKeyInput { pressKey(Key.Escape) }
                    onNodeWithTag("steam_history_dialog").assertExists(); assertEquals(before, f.server.requests)
                    onNodeWithTag("steam_history_select_${first.record.id}").performScrollTo().performMouseInput { click() }
                    onNodeWithTag("steam_history_restore").performMouseInput { click() }
                    assertEquals("", onNodeWithTag("provider-protected-password").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
                    onNodeWithTag("provider-protected-password").performTextInput(f.server.password)
                    onNodeWithTag("provider-protected-submit").performMouseInput { click(button = MouseButton.Secondary) }
                    runOnIdle { assertEquals(before, f.server.requests) }
                    onNodeWithTag("provider-protected-submit").performMouseInput { click() }
                    waitUntil(timeoutMillis = 20_000) { !state.busy && !state.steamReplacementHistoryVisible }
                    assertNull(state.problem); assertEquals(2, f.server.deletes); assertEquals(missingNativeSteamRaw, f.server.decryptPayload("new2"))
                    onNodeWithTag("provider-protected-password").assertDoesNotExist()
                    assertNull(state.protectedSteamGuard)
                }
            } finally { app.lock(); scope.cancel() }
        }
    }
}
