package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.desktop.DesktopCommandHost
import com.monicapass.kmp.ui.platform.*
import kotlinx.coroutines.*
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class KeePassSteamCopyInteractionTest {
    @Test fun actualTwoWayDialogsPreserveSourceAndHideTokenSecrets() {
        KeePassSteamFixture().use { f -> render(f) {
            onNodeWithTag("keepass-more").performClick()
            onNodeWithTag("keepass-copy-steam-in").performClick()
            waitUntil(timeoutMillis = 10_000) { f.state.localSteamSources != null && !f.state.busy }
            onNodeWithTag("keepass-copy-confirm").assertIsNotEnabled()
            onNodeWithText("synthetic-identity-secret").assertDoesNotExist()
            onNodeWithText("AQIDBAUGBwgJCgsMDQ4PEBESExQ=").assertDoesNotExist()
            onNodeWithTag("keepass-copy-source-${f.local.id}").performScrollTo().performClick()
            save(onNode(isRoot() and hasAnyDescendant(hasTestTag("keepass-copy-confirm"))).captureToImage(), "copy-in-en-normal")
            onNodeWithTag("keepass-copy-confirm").performClick()
            waitUntil(timeoutMillis = 15_000) { !f.state.busy && f.state.keepassWorkspace!!.entries.size == 1 }
            assertNull(f.state.problem); assertEquals(1, f.source.writes)
            assertEquals(f.local, runBlocking { f.vault.getSecureItems().single() })
            onNodeWithText("Steam sample").performClick()
            waitUntil(timeoutMillis = 10_000) { f.state.keepassDetail != null && !f.state.busy }
            onNodeWithTag("keepass-copy-steam-out").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { f.state.nativeSteamCopy != null && !f.state.busy }
            val before = Files.readAllBytes(f.path)
            onNodeWithText("synthetic-identity-secret").assertDoesNotExist()
            save(onNode(isRoot() and hasAnyDescendant(hasTestTag("keepass-copy-confirm"))).captureToImage(), "copy-out-en-normal")
            onNodeWithTag("keepass-copy-confirm").performClick()
            waitUntil(timeoutMillis = 15_000) { !f.state.busy && f.state.nativeSteamCopy == null }
            assertNull(f.state.problem); assertTrue(f.state.message)
            assertContentEquals(before, Files.readAllBytes(f.path))
            val item = runBlocking { f.vault.getSecureItems().single() }
            assertEquals(f.local.id, item.id); assertTrue(item.authenticator!!.steamRawJson.contains("9007199254740993"))
        } }
    }
    @Test fun fiveLanguageLargeFontDialogsKeepSelectionAndConfirmationReachable() {
        for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            KeePassSteamFixture().use { f ->
                f.state.chooseLocalSteam(); f.settle()
                render(f, language, large = true, dark = true) {
                    onNodeWithTag("keepass-copy-source-${f.local.id}").performScrollTo().performClick()
                    onNodeWithTag("keepass-copy-confirm").assertIsEnabled().assertIsDisplayed()
                    onNodeWithText("synthetic-identity-secret").assertDoesNotExist()
                    save(onNode(isRoot() and hasAnyDescendant(hasTestTag("keepass-copy-confirm"))).captureToImage(), "copy-in-${language.name.lowercase()}-large-dark")
                    runOnIdle { f.state.closeSteamCopy() }
                    onNodeWithTag("keepass-copy-confirm").assertDoesNotExist()
                    assertEquals(0, f.source.writes)
                    runOnIdle { f.copyIn(); f.reviewOut() }
                    waitUntil(timeoutMillis = 15_000) { !f.state.busy && f.state.nativeSteamCopy != null }
                    onNodeWithTag("keepass-copy-confirm").assertIsEnabled().assertIsDisplayed()
                    save(onNode(isRoot() and hasAnyDescendant(hasTestTag("keepass-copy-confirm"))).captureToImage(), "copy-out-${language.name.lowercase()}-large-dark")
                    runOnIdle { f.state.closeSteamCopy() }
                    onNodeWithTag("keepass-copy-confirm").assertDoesNotExist()
                }
            }
        }
    }
    @Test fun windowFocusLossDismissesReviewAndRevokesLateCopy() {
        KeePassSteamFixture().use { f ->
            val focused = mutableStateOf(true)
            render(f, focused = focused) {
                onNodeWithTag("keepass-more").performClick()
                onNodeWithTag("keepass-copy-steam-in").performClick()
                waitUntil(timeoutMillis = 10_000) { f.state.localSteamSources != null && !f.state.busy }
                onNodeWithTag("keepass-copy-source-${f.local.id}").performScrollTo().performClick()
                f.source.reading = CompletableDeferred(); f.source.release = CompletableDeferred()
                onNodeWithTag("keepass-copy-confirm").performClick()
                waitUntil(timeoutMillis = 10_000) { f.source.reading!!.isCompleted }
                runOnIdle { focused.value = false }
                waitUntil(timeoutMillis = 10_000) { f.state.localSteamSources == null }
                onNodeWithTag("keepass-copy-confirm").assertDoesNotExist()
                f.source.release!!.complete(Unit)
                waitUntil(timeoutMillis = 10_000) { !f.state.busy }
                assertEquals(0, f.source.writes); assertFalse(f.state.message)
                assertTrue(f.state.keepassWorkspace!!.entries.isEmpty())
            }
        }
    }
    @Test fun ambiguousNativeMarkerHasNoCopyActionInActualDetail() {
        KeePassSteamFixture().use { f ->
            f.copyIn(); val saved = f.state.connections.localKeePass.single()
            f.injectXml { it.replace("<Entry>", "<Entry><String><Key>Monica.Type</Key><Value>steam_mafile_pending_v1</Value></String>") }
            f.state.home(); f.state.openSavedKeePass(saved, "native-master"); f.settle(); f.select()
            render(f) {
                onNodeWithTag("keepass-copy-steam-out").assertDoesNotExist()
                runOnIdle { f.state.reviewNativeSteam() }
                onNodeWithTag("keepass-copy-confirm").assertDoesNotExist()
                assertEquals(1, f.source.writes)
            }
        }
    }
    private fun render(f: KeePassSteamFixture, language: VaultLanguage = VaultLanguage.ENGLISH,
        large: Boolean = false, dark: Boolean = false, focused: State<Boolean>? = null, block: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(width = 1280, height = 900) {
            setContent {
                val platformWindow = LocalWindowInfo.current
                val window = remember(platformWindow, focused) { object : WindowInfo by platformWindow { override val isWindowFocused get() = focused?.value ?: true } }
                CompositionLocalProvider(LocalDensity provides Density(1f, if (large) 1.5f else 1f),
                    LocalDesktopWorkspace provides f.app.desktopWorkspace, LocalWindowInfo provides window, LocalAppResumed provides true) {
                    MonicaResourceProvider(language) { MonicaTheme(if (dark) VaultThemeMode.DARK else VaultThemeMode.LIGHT) {
                        DesktopCommandHost(true, Modifier.fillMaxSize()) { ProviderWorkspaceScreen(f.app) }
                    } }
                }
            }
            block()
        }
    private fun save(bitmap: ImageBitmap, name: String) {
        val pixels = bitmap.toPixelMap(); val output = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) output.setRGB(x, y, pixels[x,y].toArgb())
        val directory = File(System.getProperty("monica.kmp.uiEvidenceDir"), "keepass-steam-copy").apply { mkdirs() }
        ImageIO.write(output, "png", File(directory, "$name.png"))
    }
}
