package com.monicapass.kmp.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.secondary.SteamVaultScreen
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class NativeSteamSessionInteractionTest {
    private val desktopBack = DesktopBackTestInput()
    @Test fun actualReviewShowsOriginalIdentityInFiveLargeDarkLocalesAndEscapeRevokesIt() {
        for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            SteamSessionWriteFixture().use { f ->
                runDesktopComposeUiTest(width = 1280, height = 1000) {
                    setContent { desktopBack.Install(); CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                        MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.DARK) { SteamVaultScreen(f.app) } }
                    } }
                    onNodeWithTag("steam_native_refresh_session").assertIsDisplayed().performMouseInput { click() }
                    waitUntil(timeoutMillis = 10_000) { f.app.steamNativeSessionReview != null && !f.app.steamAuthBusy }
                    onNodeWithTag("steam_session_review").assertExists()
                    onNodeWithText("76561198000000001").assertExists()
                    onNodeWithTag("steam_login_password").assertDoesNotExist()
                    onNodeWithTag("steam_session_confirm").assertIsDisplayed()
                    onNodeWithTag("steam_session_cancel").assertIsDisplayed()
                    val bitmap = onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_session_review"))).captureToImage()
                    val pixels = bitmap.toPixelMap(); val buffered = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
                    for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) buffered.setRGB(x, y, pixels[x,y].toArgb())
                    val folder = File(System.getProperty("monica.kmp.uiEvidenceDir", "../docs/design/20261119-complete-pc/native"), "steam-session-writeback").apply { mkdirs() }
                    ImageIO.write(buffered, "png", File(folder, "${language.name.lowercase()}-review.png"))
                    desktopBack.pressEscape(this)
                    waitUntil(timeoutMillis = 10_000) { f.app.steamNativeSessionReview == null }
                    assertEquals(0, f.server.allocations)
                }
            }
        }
    }

    @Test fun rightClickCannotConfirmAndTabEnterRunsOnlyTheFocusedReviewedAction() {
        SteamSessionWriteFixture().use { f ->
            f.blockedMethod = "DELETE"
            runDesktopComposeUiTest(width = 1280, height = 1000) {
                setContent { desktopBack.Install(); MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { SteamVaultScreen(f.app) } } }
                onNodeWithTag("steam_native_refresh_session").assertIsDisplayed().performMouseInput { click() }
                waitUntil(timeoutMillis = 10_000) { f.app.steamNativeSessionReview != null && !f.app.steamAuthBusy }
                onNodeWithTag("steam_session_confirm").performMouseInput { click(button = MouseButton.Secondary) }
                runOnIdle { assertEquals(0, f.server.allocations); assertNotNull(f.app.steamNativeSessionReview) }
                repeat(6) {
                    if (!onNodeWithTag("steam_session_confirm").fetchSemanticsNode().config.getOrElse(SemanticsProperties.Focused) { false }) {
                        onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_session_review"))).performKeyInput { pressKey(Key.Tab) }
                    }
                }
                onNodeWithTag("steam_session_confirm").assertIsFocused()
                onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_session_review"))).performKeyInput { pressKey(Key.Enter) }
                waitUntil(timeoutMillis = 20_000) { f.started.isCompleted }
                assertNull(f.app.steamNativeSessionReview); onNodeWithTag("steam_session_progress").assertExists()
                onNodeWithTag("steam_session_keep_progress").performMouseInput { click() }
                f.release.complete(Unit)
                waitUntil(timeoutMillis = 10_000) { !f.state.busy }
                assertTrue(f.state.writeFrozen); assertEquals(1, f.server.allocations)
            }
        }
    }

    @Test fun mouseConfirmEntersActualProgressAndCloseRetainsReceiptWithoutRepeatingRequests() {
        SteamSessionWriteFixture().use { f ->
            f.blockedMethod = "DELETE"
            runDesktopComposeUiTest(width = 1280, height = 1000) {
                setContent { desktopBack.Install(); MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { SteamVaultScreen(f.app) } } }
                onNodeWithTag("steam_native_refresh_session").assertIsDisplayed().performMouseInput { click() }
                waitUntil(timeoutMillis = 10_000) { f.app.steamNativeSessionReview != null && !f.app.steamAuthBusy }
                onNodeWithTag("steam_session_confirm").performMouseInput { click() }
                waitUntil(timeoutMillis = 20_000) { f.started.isCompleted }
                onNodeWithTag("steam_session_progress").assertExists()
                onNodeWithTag("steam_login_password").assertDoesNotExist()
                onNodeWithTag("steam_session_keep_progress").assertIsDisplayed().performMouseInput { click() }
                waitUntil(timeoutMillis = 10_000) { !f.app.steamNativeSessionWritePending }
                f.release.complete(Unit)
                waitUntil(timeoutMillis = 10_000) { !f.state.busy }
                assertEquals(1, f.server.allocations); assertEquals(1, f.server.uploads)
                assertTrue(f.state.writeFrozen)
                assertTrue(runBlocking { f.vault.getProviderConnections() }.pendingBitwardenSteamReplacements.isNotEmpty())
            }
        }
    }
}
