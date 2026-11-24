package com.monicapass.kmp.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.secondary.SteamVaultScreen
import com.monicapass.kmp.ui.providers.ProviderWorkspaceScreen
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class ProtectedSteamOnlineInteractionTest {
    @Test fun remainingTimeFollowsTheGrantedDeadlineWhileThePageStaysOpen() {
        ProtectedSteamOnlineFixture().use { f ->
            runDesktopComposeUiTest(width=1280,height=1000) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { SteamVaultScreen(f.app) } } }
                onNodeWithText("Temporary online access · 120 seconds remaining").assertExists()
                runOnIdle { f.now += 1_500 }
                mainClock.advanceTimeBy(1_100)
                waitUntil(timeoutMillis=3_000) { onAllNodesWithText("Temporary online access · 119 seconds remaining").fetchSemanticsNodes().size==1 }
                onNodeWithText("Temporary online access · 119 seconds remaining").assertExists()
                capture(onNode(isRoot()).captureToImage(),"english-countdown")
                runOnIdle { f.now += 118_500 }
                mainClock.advanceTimeBy(1_100)
                waitUntil(timeoutMillis=3_000) { f.app.steamNativeSource==null }
                onNodeWithTag("steam_protected_online_end").assertDoesNotExist()
            }
        }
    }
    @Test fun actualProviderEntryUsesEmptyIndependentPasswordAndFiveLargeDarkWriteReviews() {
        for(language in listOf(VaultLanguage.ENGLISH,VaultLanguage.CHINESE,VaultLanguage.JAPANESE,VaultLanguage.RUSSIAN,VaultLanguage.VIETNAMESE)) {
            ProtectedSteamOnlineFixture(open=false).use { f ->
                runDesktopComposeUiTest(width=1280,height=1000) {
                    setContent { CompositionLocalProvider(LocalDensity provides Density(1f,1.5f)) {
                        MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.DARK) {
                            if(f.state.visible) ProviderWorkspaceScreen(f.app) else SteamVaultScreen(f.app)
                        } }
                    } }
                    onNodeWithTag("bitwarden-steam-protected-online").performScrollTo().performMouseInput { click() }
                    onNodeWithTag("steam_protected_online_confirm").assertIsNotEnabled()
                    onNodeWithTag("steam_protected_online_password").assertExists()
                    capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_protected_online_review"))).captureToImage(),"${language.name.lowercase()}-read")
                    onNodeWithTag("steam_protected_online_password").performTextInput(f.server.password)
                    onNodeWithTag("steam_protected_online_confirm").performMouseInput { click(button=MouseButton.Secondary) }
                    runOnIdle { assertNull(f.app.steamNativeSource); assertFalse(f.app.protectedSteamOnlineBusy) }
                    onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_protected_online_review"))).performKeyInput { pressKey(Key.Escape) }
                    waitUntil(timeoutMillis=10_000){f.app.protectedSteamOnlineReview==null}
                    onNodeWithTag("bitwarden-steam-protected-online").performScrollTo().performMouseInput { click() }
                    assertEquals("",onNodeWithTag("steam_protected_online_password").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
                    onNodeWithTag("steam_protected_online_password").performTextInput(f.server.password)
                    onNodeWithTag("steam_protected_online_password").performKeyInput { pressKey(Key.Enter) }
                    waitUntil(timeoutMillis=20_000){f.app.steamNativeSourceCurrent && f.app.steamOnlineAccounts.size==1 && !f.app.steamNetworkBusy}
                    // Account loading runs outside the Compose test clock; its state can
                    // finish before the destination's lazy card has entered the UI tree.
                    waitUntil(timeoutMillis=10_000) { onAllNodesWithTag("steam_native_refresh_session").fetchSemanticsNodes().size==1 }
                    val grantedSource = requireNotNull(f.app.steamNativeSource)
                    val originalDeadline = grantedSource.expiresAtEpochMillis
                    onNodeWithTag("steam_native_reload").performScrollTo().performMouseInput { click(button=MouseButton.Secondary) }
                    runOnIdle { assertSame(grantedSource,f.app.steamNativeSource); assertFalse(f.app.steamNetworkBusy) }
                    f.blockedMethod="GET"
                    onNodeWithTag("steam_native_reload").performMouseInput { click() }
                    waitUntil(timeoutMillis=10_000){f.started.isCompleted}
                    waitForIdle()
                    onNodeWithTag("steam_native_reload").assertIsNotEnabled()
                    onNodeWithTag("steam_native_refresh_session").assertIsNotEnabled()
                    onNodeWithText("Loading confirmations").assertDoesNotExist()
                    onNodeWithTag("steam_native_checking", useUnmergedTree=true).assertIsDisplayed()
                    capture(onNode(isRoot()).captureToImage(),"${language.name.lowercase()}-reload-busy")
                    f.release.complete(Unit)
                    waitUntil(timeoutMillis=15_000){!f.app.steamNetworkBusy}
                    runOnIdle { assertSame(grantedSource,f.app.steamNativeSource); assertEquals(originalDeadline,grantedSource.expiresAtEpochMillis) }
                    f.blockedMethod=null
                    onNodeWithTag("steam_native_checking", useUnmergedTree=true).assertDoesNotExist()
                    onNodeWithTag("steam_native_refresh_session").performScrollTo().assertIsDisplayed().assertIsEnabled().performMouseInput { click() }
                    waitUntil(timeoutMillis=15_000){f.app.steamNativeSessionReview!=null && !f.app.steamAuthBusy}
                    onNodeWithTag("steam_session_password").assertIsDisplayed()
                    onNodeWithTag("steam_session_confirm").assertIsNotEnabled()
                    capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_session_review"))).captureToImage(),"${language.name.lowercase()}-write")
                    onNodeWithTag("steam_session_summary").performMouseInput { moveTo(center); scroll(900f) }
                    waitForIdle()
                    onNodeWithTag("steam_session_password").assertIsDisplayed()
                    capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_session_review"))).captureToImage(),"${language.name.lowercase()}-write-scrolled")
                    onNodeWithTag("steam_session_password").performTextInput(f.server.password)
                    onNodeWithTag("steam_session_confirm").performMouseInput { click(button=MouseButton.Secondary) }
                    runOnIdle { assertEquals(0,f.server.allocations) }
                    onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_session_review"))).performKeyInput { pressKey(Key.Escape) }
                    waitUntil(timeoutMillis=10_000){f.app.steamNativeSessionReview==null}
                    onNodeWithTag("steam_native_refresh_session").performScrollTo().performMouseInput { click() }
                    waitUntil(timeoutMillis=15_000){f.app.steamNativeSessionReview!=null && !f.app.steamAuthBusy}
                    assertEquals("",onNodeWithTag("steam_session_password").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
                    onNodeWithTag("steam_session_password").performTextInput(f.server.password)
                    onNodeWithTag("steam_session_password").performKeyInput { pressKey(Key.Enter) }
                    waitUntil(timeoutMillis=20_000){!f.app.steamAuthBusy && !f.state.busy && f.server.deletes==1}
                    assertNull(f.app.steamAuthError); assertEquals(1,f.server.allocations); assertEquals(1,f.server.uploads); assertEquals(1,f.server.deletes)
                }
            }
        }
    }
    @Test fun mouseEndsTemporaryAccessAndBusyEscapeDiscardsLateSource() {
        ProtectedSteamOnlineFixture(open=false).use { f ->
            runDesktopComposeUiTest(width=1280,height=1000) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                    if(f.state.visible) ProviderWorkspaceScreen(f.app) else SteamVaultScreen(f.app)
                } } }
                onNodeWithTag("bitwarden-steam-protected-online").performScrollTo().performMouseInput { click() }
                f.blockedMethod="GET"
                onNodeWithTag("steam_protected_online_password").performTextInput(f.server.password)
                onNodeWithTag("steam_protected_online_confirm").performMouseInput { click() }
                waitUntil(timeoutMillis=10_000){f.started.isCompleted}
                onNodeWithTag("steam_protected_online_cancel").assertIsEnabled().performMouseInput { click() }
                f.release.complete(Unit)
                waitUntil(timeoutMillis=15_000){!f.state.busy && !f.app.protectedSteamOnlineBusy}
                assertNull(f.app.steamNativeSource)
                f.blockedMethod=null
                onNodeWithTag("bitwarden-steam-protected-online").performScrollTo().performMouseInput { click() }
                onNodeWithTag("steam_protected_online_password").performTextInput(f.server.password)
                onNodeWithTag("steam_protected_online_confirm").performMouseInput { click() }
                waitUntil(timeoutMillis=20_000){f.app.steamNativeSourceCurrent && f.app.steamOnlineAccounts.size==1 && !f.app.steamNetworkBusy}
                val source=f.app.steamNativeSource!!
                onNodeWithTag("steam_protected_online_end").performScrollTo().performMouseInput { click(button=MouseButton.Secondary) }
                runOnIdle { assertTrue(source.current) }
                capture(onNode(isRoot()).captureToImage(),"english-access")
                onNodeWithTag("steam_protected_online_end").performMouseInput { click() }
                waitUntil(timeoutMillis=10_000){f.app.steamNativeSource==null}
                assertFalse(source.current); assertEquals(0,f.server.allocations)
            }
        }
    }
    private fun capture(image:ImageBitmap,name:String) {
        val root=File(System.getProperty("monica.kmp.uiEvidenceDir"),"steam-protected-online").apply{mkdirs()}
        val pixels=image.toPixelMap();val output=BufferedImage(image.width,image.height,BufferedImage.TYPE_INT_ARGB)
        for(y in 0 until image.height)for(x in 0 until image.width)output.setRGB(x,y,pixels[x,y].toArgb())
        ImageIO.write(output,"png",File(root,"$name.png"))
    }
}
