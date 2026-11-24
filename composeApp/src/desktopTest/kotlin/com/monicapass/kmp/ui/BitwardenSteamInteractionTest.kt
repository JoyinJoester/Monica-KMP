package com.monicapass.kmp.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.providers.ProviderWorkspaceScreen
import com.monicapass.kmp.ui.secondary.SteamVaultScreen
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class BitwardenSteamInteractionTest {
    @Test fun sourceScopeGuardAndChangedSourceWorkInFiveLargeDarkLocales() {
        for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            BitwardenSteamAppFixture().use { f ->
                f.open()
                runDesktopComposeUiTest(width = 1280, height = 1000) {
                    setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                        MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.DARK) { SteamVaultScreen(f.app) } }
                    } }
                    onNodeWithTag("steam_bitwarden_source_scope").assertExists()
                    onNodeWithTag("steam_native_refresh_session").assertDoesNotExist()
                    onNodeWithTag("steam_native_login").assertDoesNotExist()
                    capture(onNode(isRoot()).captureToImage(), "${language.name.lowercase()}-source")
                    onNodeWithTag("steam_online_menu").performClick(); onNodeWithTag("steam_section_code").performClick()
                    val id = f.app.steamOnlineAccounts.single().id
                    waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("steam_native_guard_card_$id").fetchSemanticsNodes().size == 1 }
                    capture(onNode(isRoot()).captureToImage(), "${language.name.lowercase()}-guard")
                    f.backend.document += "remote-changed"
                    onNodeWithTag("steam_native_guard_card_$id").performClick()
                    waitUntil(timeoutMillis = 15_000) { !f.app.steamNativeSourceCurrent }
                    onNodeWithTag("steam_native_guard_card_$id").assertDoesNotExist()
                    onNodeWithTag("steam_native_source_card").assertIsDisplayed()
                    onNodeWithTag("steam_native_reload").assertIsEnabled()
                    onNodeWithTag("steam_native_guard_status").assertDoesNotExist()
                    capture(onNode(isRoot()).captureToImage(), "${language.name.lowercase()}-changed")
                }
            }
        }
    }
    @Test fun providerDetailShowsSteamEntryAndSourceMenuUsesBitwardenTag() {
        BitwardenSteamAppFixture().use { f ->
            f.state.selectBitwarden("steam")
            runDesktopComposeUiTest(width = 1280, height = 1000) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { ProviderWorkspaceScreen(f.app) } } }
                onNodeWithTag("bitwarden-steam-online-source").performScrollTo().assertIsDisplayed().performClick()
                waitUntil(timeoutMillis = 15_000) { f.app.steamNativeSourceCurrent && !f.app.steamNetworkBusy }
                assertEquals(1, f.app.steamOnlineAccounts.size)
            }
            runDesktopComposeUiTest(width = 1100, height = 900) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { SteamVaultScreen(f.app) } } }
                onNodeWithTag("steam_source_menu").performClick()
                onNodeWithTag("steam_native_source_bitwarden").assertExists()
            }
        }
    }
    private fun capture(image: ImageBitmap, name: String) {
        val root = File(System.getProperty("monica.kmp.uiEvidenceDir"), "steam-bitwarden-source").apply { mkdirs() }
        val pixels = image.toPixelMap(); val output = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until image.height) for (x in 0 until image.width) output.setRGB(x, y, pixels[x,y].toArgb())
        ImageIO.write(output, "png", File(root, "$name.png"))
    }
}
