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
import com.monicapass.kmp.steam.*
import com.monicapass.kmp.ui.secondary.SteamVaultScreen
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class NativeSteamIdentityInteractionTest {
    @Test fun actualCodeOnlyDetailLoginReviewCancelAndSaveWorkInFiveLargeDarkLocales() {
        for (language in listOf(VaultLanguage.ENGLISH,VaultLanguage.CHINESE,VaultLanguage.JAPANESE,VaultLanguage.RUSSIAN,VaultLanguage.VIETNAMESE)) {
            var calls=0
            val auth=object:SteamAuthenticationService by identityAuthentication {
                override suspend fun beginCredentialLogin(accountName:String,password:String):SteamCredentialLoginResult {
                    assertEquals("synthetic",accountName); assertEquals(" password ",password); calls++
                    return identityAuthentication.beginCredentialLogin(accountName,password)
                }
            }
            val raw=missingNativeSteamRaw.replace("\"identity_secret\":\"synthetic-identity\",", "")
            KeePassSteamFixture(auth,rawData=raw).use { f ->
                prepareNativeSteam(f); val before=Files.readAllBytes(f.path); val local=runBlocking { f.vault.getSecureItems() }
                runDesktopComposeUiTest(width=1280,height=1000) {
                    setContent { CompositionLocalProvider(LocalDensity provides Density(1f,1.5f)) {
                        MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.DARK) { SteamVaultScreen(f.app) } }
                    } }
                    onNodeWithTag("steam_online_menu").performClick(); onNodeWithTag("steam_section_code").performClick()
                    waitUntil(timeoutMillis=15_000) { onAllNodesWithTag("steam_native_guard_card_${f.app.steamOnlineAccounts.single().id}").fetchSemanticsNodes().size==1 }
                    onNodeWithTag("steam_native_guard_card_${f.app.steamOnlineAccounts.single().id}").performClick()
                    waitUntil(timeoutMillis=15_000) { onAllNodesWithTag("steam_native_complete_identity").fetchSemanticsNodes().size==1 }
                    capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_native_guard_detail"))).captureToImage(),"${language.name.lowercase()}-prompt")
                    repeat(2) { attempt ->
                        onNodeWithTag("steam_native_complete_identity").performScrollTo().performClick()
                        onNodeWithTag("steam_login_account").assertTextContains("synthetic")
                        onNodeWithTag("steam_authentication_cancel").assertExists()
                        onNodeWithTag("steam_login_password").performScrollTo().performTextInput(" password ")
                        if(attempt==0) capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_login_password"))).captureToImage(),"${language.name.lowercase()}-login")
                        onNodeWithTag("steam_login_submit").assertIsDisplayed().performClick()
                        waitUntil(timeoutMillis=15_000) { f.app.steamNativeIdentityReview!=null && !f.app.steamAuthBusy }
                        onNodeWithTag("steam_native_identity_review").assertExists()
                        onNodeWithTag("steam_login_password").assertDoesNotExist()
                        onNodeWithText("76561198000000001").assertExists()
                        assertContentEquals(before,Files.readAllBytes(f.path)); assertEquals(1,f.source.writes)
                        if(attempt==0) {
                            capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_native_identity_review"))).captureToImage(),"${language.name.lowercase()}-review")
                            onNodeWithTag("steam_native_identity_cancel").performClick()
                            waitUntil(timeoutMillis=10_000) { onAllNodesWithTag("steam_native_identity_review").fetchSemanticsNodes().isEmpty() }
                            assertNull(f.app.steamNativeIdentityReview); assertEquals(1,f.source.writes)
                        } else {
                            val afterWriteRead = kotlinx.coroutines.CompletableDeferred<Unit>()
                            val finishRead = kotlinx.coroutines.CompletableDeferred<Unit>()
                            f.source.afterWrite = { f.source.reading = afterWriteRead; f.source.release = finishRead }
                            onNodeWithTag("steam_native_identity_confirm").performClick()
                            waitUntil(timeoutMillis=15_000) { afterWriteRead.isCompleted }
                            runOnIdle { assertFalse(f.app.steamNativeSourceCurrent); assertTrue(f.app.steamAuthBusy) }
                            onNodeWithTag("steam_native_guard_code", useUnmergedTree=true).assertDoesNotExist()
                            onNodeWithTag("steam_login_password").assertDoesNotExist()
                            onNodeWithTag("steam_authentication_success").assertDoesNotExist()
                            finishRead.complete(Unit)
                            waitUntil(timeoutMillis=15_000) { f.app.steamAuthMessage!=null && !f.app.steamAuthBusy }
                            onNodeWithTag("steam_authentication_success").assertExists()
                            assertEquals(f.app.steamAuthTargetItemId, f.app.steamCompletedNativeIdentityId)
                            onNodeWithTag("steam_authentication_cancel").assertDoesNotExist()
                            capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_authentication_success"))).captureToImage(),"${language.name.lowercase()}-done")
                            val saved = Files.readAllBytes(f.path)
                            onNodeWithTag("steam_authentication_done").performClick()
                            waitUntil(timeoutMillis=10_000) { onAllNodesWithTag("steam_authentication_success").fetchSemanticsNodes().isEmpty() }
                            assertNull(f.app.steamCompletedNativeIdentityId)
                            assertContentEquals(saved, Files.readAllBytes(f.path))
                            assertEquals(2, f.source.writes)
                        }
                    }
                }
                assertEquals(2,calls); assertEquals(2,f.source.writes)
                assertEquals(local,runBlocking { f.vault.getSecureItems() })
                assertEquals("",f.app.steamSession(f.app.steamOnlineAccounts.single().id)!!.identitySecret)
            }
        }
    }
    private fun capture(bitmap:ImageBitmap,name:String) {
        val pixels=bitmap.toPixelMap(); val output=BufferedImage(bitmap.width,bitmap.height,BufferedImage.TYPE_INT_ARGB)
        for(y in 0 until bitmap.height) for(x in 0 until bitmap.width) output.setRGB(x,y,pixels[x,y].toArgb())
        val directory=File(System.getProperty("monica.kmp.uiEvidenceDir"),"steam-native-identity").apply { mkdirs() }
        ImageIO.write(output,"png",File(directory,"$name.png"))
    }
}
