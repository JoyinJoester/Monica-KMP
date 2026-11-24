package com.monicapass.kmp.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.ui.providers.ProviderWorkspaceScreen
import com.monicapass.kmp.ui.secondary.SteamVaultScreen
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class SteamReplacementRecoveryInteractionTest {
    @Test fun actualProtectedRecoveryEntryClearsEachPasswordAndCancelRevokesContinuation() = runBlocking {
        ReplacementFixture().use { f ->
            f.vault.create(ReplacementFixture.MASTER); f.server.protect(); f.service.restoreCached(f.account, f.server.snapshot())
            f.server.loseUpload = true
            val failure = assertFailsWith<BitwardenVaultException> { f.replaceProtected(f.server.password) }
            f.cold(failure.account!!)
            val record = f.journal.record(); val key = "bitwarden:${f.account.providerIdentity()}"
            val saved = SavedBitwardenConnection(failure.account!!, f.server.snapshot())
            f.vault.saveProviderConnections(ProviderConnections(bitwarden = listOf(saved), pendingWrites = setOf(key),
                pendingBitwardenSteamReplacements = mapOf(key to record)), f.vault.sessionGeneration, expected = f.vault.getProviderConnections())
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val app = VaultAppState(f.vault, scope, System::currentTimeMillis, bitwardenVaultService = f.service,
                backupPayloadStore = JvmBackupPayloadStore(File(f.root, "payloads")))
            val state = app.providers
            try {
                app.desktopWorkspace.enabled = true; app.unlock(ReplacementFixture.MASTER)
                withTimeout(20_000) { while (!app.isUnlocked || app.isBusy) delay(5) }
                state.show(); state.openBitwarden(saved)
                withTimeout(20_000) { while (state.busy) delay(5) }
                runDesktopComposeUiTest(width = 1280, height = 1000) {
                    setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) { ProviderWorkspaceScreen(app) } } }
                    onNodeWithTag("steam_session_recovery_open").performMouseInput { click() }
                    waitUntil(timeoutMillis = 10_000) { state.steamReplacementRecoveryReview != null && !state.busy }
                    onNodeWithTag("steam_session_recovery_reconcile").performMouseInput { click() }
                    onNodeWithTag("provider-protected-password").assertExists()
                    onAllNodesWithText("Confirm to view").assertCountEquals(0)
                    captureRecovery("english-protected-password", "provider-protected-password")
                    val before = f.server.requests.size
                    onNodeWithTag("provider-protected-password").performTextInput(f.server.password)
                    onNodeWithTag("provider-protected-submit").performMouseInput { click(button = MouseButton.Secondary) }
                    runOnIdle { assertEquals(before, f.server.requests.size) }
                    onNodeWithTag("provider-protected-submit").performMouseInput { click() }
                    waitUntil(timeoutMillis = 10_000) { state.steamReplacementRecoveryReview?.canContinue == true && !state.busy }
                    onNodeWithTag("provider-protected-password").assertDoesNotExist()
                    onNodeWithTag("steam_session_recovery_continue").performScrollTo().performMouseInput { click() }
                    assertEquals("", onNodeWithTag("provider-protected-password").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
                    onNodeWithTag("provider-protected-password").performTextInput(f.server.password)
                    onNode(isRoot() and hasAnyDescendant(hasTestTag("provider-protected-password"))).performKeyInput { pressKey(Key.Escape) }
                    waitUntil(timeoutMillis = 10_000) { state.steamReplacementRecoveryReview == null }
                    assertEquals(0, f.server.deletes)
                    onNodeWithTag("steam_session_recovery_open").performMouseInput { click() }
                    waitUntil(timeoutMillis = 10_000) { state.steamReplacementRecoveryReview != null && !state.busy }
                    onNodeWithTag("steam_session_recovery_continue").performScrollTo().assertIsNotEnabled()
                    onNodeWithTag("steam_session_recovery_reconcile").performMouseInput { click() }
                    assertEquals("", onNodeWithTag("provider-protected-password").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
                    onNodeWithTag("provider-protected-password").performTextInput(f.server.password)
                    onNodeWithTag("provider-protected-submit").performMouseInput { click() }
                    waitUntil(timeoutMillis = 10_000) { state.steamReplacementRecoveryReview?.canContinue == true && !state.busy }
                    onNodeWithTag("steam_session_recovery_continue").performScrollTo().performMouseInput { click() }
                    assertEquals("", onNodeWithTag("provider-protected-password").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
                    onNodeWithTag("provider-protected-password").performTextInput(f.server.password)
                    onNodeWithTag("provider-protected-submit").performMouseInput { click() }
                    waitUntil(timeoutMillis = 20_000) { state.steamReplacementRecoveryReview == null && !state.busy }
                    assertFalse(state.writeFrozen); assertEquals(1, f.server.allocations); assertEquals(1, f.server.uploads); assertEquals(1, f.server.deletes)
                    onNodeWithTag("provider-protected-password").assertDoesNotExist()
                }
            } finally { app.lock(); scope.cancel() }
        }
    }

    @Test fun actualSteamReceiptEntryWorksWithoutNativeSourceInFiveLargeDarkLocales() {
        for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            SteamSessionWriteFixture().use { f ->
                f.interruptUpload(); assertNull(f.app.steamNativeSource)
                runDesktopComposeUiTest(width = 1280, height = 1000) {
                    setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                        MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.DARK) { SteamVaultScreen(f.app) } }
                    } }
                    onNodeWithTag("steam_session_recovery_open").assertIsDisplayed().performMouseInput { click() }
                    waitUntil(timeoutMillis = 10_000) { f.state.steamReplacementRecoveryReview != null && !f.state.busy }
                    onNodeWithTag("steam_session_recovery_dialog").assertExists()
                    onNodeWithTag("steam_session_recovery_continue").assertDoesNotExist()
                    captureRecovery(language.name.lowercase() + "-pending")
                    val before = f.server.requests.size
                    onNodeWithTag("steam_session_recovery_reconcile").performMouseInput { click(button = MouseButton.Secondary) }
                    runOnIdle { assertEquals(before, f.server.requests.size) }
                    onNodeWithTag("steam_session_recovery_reconcile").performMouseInput { click() }
                    waitUntil(timeoutMillis = 10_000) { f.state.steamReplacementRecoveryReview?.canContinue == true && !f.state.busy }
                    onNodeWithTag("steam_session_recovery_continue").performScrollTo().assertIsDisplayed().assertIsEnabled()
                    captureRecovery(language.name.lowercase() + "-ready")
                    assertEquals(0, f.server.deletes); assertTrue(f.state.writeFrozen)
                    onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_session_recovery_dialog"))).performKeyInput { pressKey(Key.Escape) }
                    waitUntil(timeoutMillis = 10_000) { f.state.steamReplacementRecoveryReview == null }
                    onNodeWithTag("steam_session_recovery_open").performMouseInput { click() }
                    waitUntil(timeoutMillis = 10_000) { f.state.steamReplacementRecoveryReview != null && !f.state.busy }
                    onNodeWithTag("steam_session_recovery_continue").performScrollTo().assertIsNotEnabled()
                    onNodeWithTag("steam_session_recovery_close").performMouseInput { click() }
                    assertEquals(0, f.server.deletes)
                }
            }
        }
    }

    @Test fun actualProviderEntryRightClickRefusalAndFocusedTabEnterContinueExactlyOnce() {
        SteamSessionWriteFixture().use { f ->
            f.interruptUpload()
            runDesktopComposeUiTest(width = 1280, height = 1000) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { ProviderWorkspaceScreen(f.app) } } }
                onNodeWithTag("steam_session_recovery_open").assertIsDisplayed().performMouseInput { click() }
                waitUntil(timeoutMillis = 10_000) { f.state.steamReplacementRecoveryReview != null && !f.state.busy }
                onNodeWithTag("steam_session_recovery_reconcile").performMouseInput { click() }
                waitUntil(timeoutMillis = 10_000) { f.state.steamReplacementRecoveryReview?.canContinue == true && !f.state.busy }
                onNodeWithTag("steam_session_recovery_continue").performScrollTo().performMouseInput { click(button = MouseButton.Secondary) }
                runOnIdle { assertEquals(0, f.server.deletes) }
                repeat(12) {
                    if (!onNodeWithTag("steam_session_recovery_continue").fetchSemanticsNode().config.getOrElse(SemanticsProperties.Focused) { false })
                        onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_session_recovery_dialog"))).performKeyInput { pressKey(Key.Tab) }
                }
                onNodeWithTag("steam_session_recovery_continue").assertIsFocused()
                onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_session_recovery_dialog"))).performKeyInput { pressKey(Key.Enter) }
                waitUntil(timeoutMillis = 20_000) { !f.state.busy && f.state.steamReplacementRecoveryReview == null }
                onNodeWithTag("steam_session_recovery_dialog").assertDoesNotExist()
                onNodeWithTag("steam_session_recovery_open").assertDoesNotExist()
                assertEquals(1, f.server.deletes); assertFalse(f.state.writeFrozen)
            }
        }
    }

    @Test fun closingBusyRecoveryPreservesEncryptedReceiptAndUnknownDeleteHasNoContinueAction() {
        for (unknownDelete in listOf(false, true)) SteamSessionWriteFixture().use { f ->
            if (unknownDelete) {
                f.server.rejectDelete = true; f.app.confirmNativeSteamSession(f.review()); settleNativeSteam(f.app)
                f.app.selectSteamNativeSource(null)
            } else f.interruptUpload()
            runDesktopComposeUiTest(width = 1280, height = 1000) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) { SteamVaultScreen(f.app) } } }
                onNodeWithTag("steam_session_recovery_open").performMouseInput { click() }
                waitUntil(timeoutMillis = 10_000) { f.state.steamReplacementRecoveryReview != null && !f.state.busy }
                onNodeWithTag("steam_session_recovery_continue").assertDoesNotExist()
                if (unknownDelete) {
                    onNodeWithTag("steam_session_recovery_reconcile").performMouseInput { click() }
                    waitUntil(timeoutMillis = 10_000) { !f.state.busy && f.state.problem != null }
                    onNodeWithTag("steam_session_recovery_unresolved").assertExists()
                    onNodeWithTag("steam_session_recovery_continue").assertDoesNotExist()
                    captureRecovery("english-unresolved")
                    assertEquals(1, f.server.deletes)
                } else {
                    f.blockedMethod = "GET"
                    val before = runBlocking { f.vault.getProviderConnections() }
                    onNodeWithTag("steam_session_recovery_reconcile").performMouseInput { click() }
                    waitUntil(timeoutMillis = 10_000) { f.started.isCompleted }
                    onNodeWithTag("steam_session_recovery_close").performMouseInput { click() }
                    f.release.complete(Unit)
                    waitUntil(timeoutMillis = 10_000) { !f.state.busy && !f.state.steamReplacementRecoveryBusy }
                    assertEquals(before, runBlocking { f.vault.getProviderConnections() }); assertEquals(0, f.server.deletes)
                }
                assertTrue(f.state.writeFrozen)
            }
        }
    }

    private fun ComposeUiTest.captureRecovery(name: String, tag: String = "steam_session_recovery_dialog") {
        val bitmap = onNode(isRoot() and hasAnyDescendant(hasTestTag(tag))).captureToImage()
        val pixels = bitmap.toPixelMap(); val buffered = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) buffered.setRGB(x, y, pixels[x,y].toArgb())
        val folder = File(System.getProperty("monica.kmp.uiEvidenceDir", "../docs/design/20261119-complete-pc/native"), "steam-session-recovery").apply { mkdirs() }
        ImageIO.write(buffered, "png", File(folder, "$name.png"))
    }
}
