package com.monicapass.kmp.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.ui.providers.ProviderWorkspaceScreen
import kotlinx.coroutines.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class BitwardenProtectedSteamInteractionTest {
    @Test fun passwordAndCurrentWindowDialogsWorkWithMouseInFiveLargeDarkLocales() {
        for(language in listOf(VaultLanguage.ENGLISH,VaultLanguage.CHINESE,VaultLanguage.JAPANESE,VaultLanguage.RUSSIAN,VaultLanguage.VIETNAMESE)) {
            ProtectedSteamAppFixture().use { f ->
                runDesktopComposeUiTest(width=1280,height=1000) {
                    setContent { CompositionLocalProvider(LocalDensity provides Density(1f,1.5f)) {
                        MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.DARK) { ProviderWorkspaceScreen(f.app) } }
                    } }
                    onNodeWithTag("bitwarden-steam-protected-open").assertDoesNotExist()
                    onNodeWithTag("provider-verify-protected").performScrollTo().performMouseInput { click() }
                    onNodeWithTag("provider-protected-password").performTextInput(f.backend.password)
                    onNodeWithTag("provider-protected-submit").performMouseInput { click() }
                    waitUntil(timeoutMillis=15000){f.state.protectedDetail!=null && !f.state.busy}
                    onNodeWithTag("bitwarden-steam-protected-open").performScrollTo().performMouseInput { click() }
                    onNodeWithTag("provider-protected-submit").assertIsNotEnabled()
                    capture(onNode(isDialog()).captureToImage(),"${language.name.lowercase()}-password")
                    onNodeWithTag("provider-protected-password").performTextInput(f.backend.password)
                    onNodeWithTag("provider-protected-submit").performMouseInput { click() }
                    waitUntil(timeoutMillis=15000){onAllNodesWithTag("bitwarden-steam-protected-code").fetchSemanticsNodes().size==1}
                    onNodeWithTag("bitwarden-steam-protected-code").assertIsDisplayed()
                    capture(onNode(isDialog()).captureToImage(),"${language.name.lowercase()}-code")
                    onNodeWithTag("bitwarden-steam-protected-copy").performMouseInput { click() }
                    onNodeWithTag("bitwarden-steam-protected-code").assertDoesNotExist()
                    assertEquals("",onNodeWithTag("provider-protected-password").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text)
                    capture(onNode(isDialog()).captureToImage(),"${language.name.lowercase()}-copy-proof")
                    onNodeWithTag("provider-protected-cancel").performMouseInput { click() }
                    waitUntil(timeoutMillis=15000){f.state.protectedDetail==null}
                    assertNull(f.state.protectedSteamGuard)
                    assertTrue(f.backend.requests.all { it.method=="GET" })
                }
            }
        }
    }
    @Test fun enterExpiryAndBusyCancelNeverShowOrRestoreAnOldCode() {
        ProtectedSteamAppFixture().use { f ->
            f.reveal()
            runDesktopComposeUiTest(width=1280,height=1000) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { ProviderWorkspaceScreen(f.app) } } }
                onNodeWithTag("bitwarden-steam-protected-open").performScrollTo().performMouseInput{click()}
                onNodeWithTag("provider-protected-password").performTextInput(f.backend.password)
                onNodeWithTag("provider-protected-password").performKeyInput { pressKey(Key.Enter) }
                waitUntil(timeoutMillis=15000){f.state.protectedSteamGuard!=null}
                f.backend.now+=30000
                waitUntil(timeoutMillis=15000){onAllNodesWithTag("bitwarden-steam-protected-code").fetchSemanticsNodes().isEmpty()}
                onNodeWithTag("bitwarden-steam-protected-open").performScrollTo().performMouseInput{click()}
                f.backend.gate=CompletableDeferred()
                onNodeWithTag("provider-protected-password").performTextInput(f.backend.password)
                onNodeWithTag("provider-protected-submit").performMouseInput{click()}
                waitUntil(timeoutMillis=15000){f.backend.requests.count { it.url.startsWith("https://storage") }==2}
                onNodeWithTag("provider-protected-cancel").assertIsEnabled().performMouseInput{click()}
                f.backend.gate!!.complete(Unit)
                waitUntil(timeoutMillis=15000){!f.state.busy}
                assertNull(f.state.protectedSteamGuard); assertNull(f.state.protectedDetail)
                onNodeWithTag("bitwarden-steam-protected-code").assertDoesNotExist()
            }
        }
    }
    private fun capture(image:ImageBitmap,name:String) {
        val root=File(System.getProperty("monica.kmp.uiEvidenceDir"),"steam-protected-guard").apply{mkdirs()}
        val pixels=image.toPixelMap(); val output=BufferedImage(image.width,image.height,BufferedImage.TYPE_INT_ARGB)
        for(y in 0 until image.height)for(x in 0 until image.width)output.setRGB(x,y,pixels[x,y].toArgb())
        ImageIO.write(output,"png",File(root,"$name.png"))
    }
}
