package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.steam.*
import com.monicapass.kmp.ui.platform.*
import com.monicapass.kmp.ui.providers.ProviderWorkspaceScreen
import com.monicapass.kmp.ui.providers.MdbxWorkspaceScreen
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.providers.DesktopMdbxWorkspaceGateway
import com.monicapass.kmp.providers.mdbx.SavedMdbxConnection
import com.monicapass.kmp.ui.secondary.SteamDesktopDestination
import com.monicapass.kmp.ui.secondary.SteamVaultScreen
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import javax.swing.JPanel
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class SteamNativeSourceInteractionTest {
    @Test fun nativeSourceCardFollowsAsyncAccountPublicationAcrossOneHundredMounts() {
        KeePassSteamFixture(auth,community,nativeSteamRaw).use { f ->
            prepareNativeSteam(f)
            val original=f.app.steamNativeSource!!
            f.app.clearSteamNativeSource()
            runDesktopComposeUiTest(width=1280,height=1000) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { SteamVaultScreen(f.app) } } }
                repeat(100) { iteration ->
                    val started=CompletableDeferred<Unit>(); val release=CompletableDeferred<Unit>()
                    val delayed=object:NativeSteamSource by original {
                        override suspend fun accounts():List<NativeSteamAccount> {
                            started.complete(Unit); release.await(); return original.accounts()
                        }
                    }
                    runOnIdle { f.app.selectSteamNativeSource(delayed) }
                    waitUntil(timeoutMillis=10_000) { started.isCompleted }
                    if (iteration%2==1) waitForIdle()
                    release.complete(Unit)
                    waitUntil(timeoutMillis=10_000) { f.app.steamOnlineAccounts.size==1 && !f.app.steamNetworkBusy }
                    waitUntil(timeoutMillis=15_000) { onAllNodesWithTag("steam_native_refresh_session").fetchSemanticsNodes().size==1 }
                    onNodeWithTag("steam_native_refresh_session").assertIsEnabled()
                }
            }
            assertEquals(1,f.source.writes)
        }
    }
    @Test fun switchingFromLocalCodeToNativeSourceShowsOnlineSection() {
        KeePassSteamFixture(auth, community, nativeSteamRaw).use { f ->
            prepareNativeSteam(f); f.app.clearSteamNativeSource()
            runDesktopComposeUiTest(width = 1280, height = 1000) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { SteamVaultScreen(f.app) } } }
                onNodeWithTag("steam_online_menu").performClick()
                onNodeWithText("Code").performClick()
                onNodeWithTag("steam_online_refresh").assertDoesNotExist()
                runOnIdle { f.app.selectSteamNativeSource(f.state.nativeSteamSource()) }
                waitUntil(timeoutMillis = 15_000) { f.app.steamOnlineAccounts.size == 1 && !f.app.steamNetworkBusy }
                onNodeWithTag("steam_native_source_card").assertExists()
                onNodeWithTag("steam_online_refresh").assertIsDisplayed().assertIsEnabled()
                assertEquals(f.local, runBlocking { f.vault.getSecureItems().single() })
            }
        }
    }
    @Test fun actualMdbxDetailRetainsNativeSessionForSteamAndReleasesOnLeaveOrBackground() {
        for (background in List(16) { it % 2 == 1 }) {
            val gateway = com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
            KeePassSteamFixture(auth, community, nativeSteamRaw, mdbxGateway = gateway).use { f ->
                f.app.unlock("local-master")
                runBlocking { withTimeout(20_000) { while (!f.app.isUnlocked) delay(5) } }
                f.state.hide()
                val state = f.state.mdbx
                val path = f.root.resolve("synthetic.mdbx").toString()
                fun settle() = runBlocking { withTimeout(20_000) { while (state.busy) delay(5) } }
                state.show(); settle()
                state.connect(SavedMdbxConnection(path, "Synthetic MDBX"), "native-master", null, true, false) {}; settle()
                state.saveFolder("Steam") {}; settle()
                state.select(state.folders.single()); settle()
                state.chooseLocalSteam(); settle(); state.copyLocalSteam(f.local); settle()
                assertNull(state.problem); val originalId = state.items.single().id
                runDesktopComposeUiTest(width = 1280, height = 1000) {
                    setContent { CompositionLocalProvider(LocalAppResumed provides true, LocalDesktopWorkspace provides f.app.desktopWorkspace) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                            if (state.visible) MdbxWorkspaceScreen(state, app = f.app) else SteamDesktopDestination(f.app)
                        } }
                    } }
                    onNodeWithText(f.local.title).performClick()
                    waitUntil(timeoutMillis = 15_000) { state.detail != null && !state.busy }
                    onNodeWithTag("mdbx-steam-online-source").performScrollTo().performClick()
                    waitUntil(timeoutMillis = 15_000) { f.app.steamOnlineAccounts.size == 1 && !f.app.steamNetworkBusy }
                    assertFalse(state.visible); assertTrue(state.unlocked)
                    onNodeWithTag("steam_native_source_card").assertExists()
                    waitUntil(timeoutMillis = 15_000) {
                        onAllNodesWithTag("steam_native_refresh_session").fetchSemanticsNodes().size == 1
                    }
                    onNodeWithTag("steam_native_refresh_session").assertIsEnabled().performScrollTo().performClick()
                    waitUntil(timeoutMillis = 15_000) { f.app.steamAuthMessage != null && !f.app.steamAuthBusy }
                    assertEquals("ui-updated-token", f.app.steamSession(f.app.steamOnlineAccounts.single().id)?.accessToken)
                    assertEquals(f.local, runBlocking { f.vault.getSecureItems().single() }); assertNotNull(state.recoveryPath)
                    capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_native_source_card"))).captureToImage(), "mdbx-normal-light")
                    if (background) runOnIdle { f.app.updateSteamForeground(false) }
                    else onNodeWithTag("steam_online_back").performClick()
                    waitUntil(timeoutMillis = 10_000) { !state.unlocked && f.app.steamNativeSource == null }
                    assertTrue(f.app.steamOnlineAccounts.none { it.id.startsWith("native-steam:") })
                    assertNull(f.app.steamAuthMessage)
                }
                val cold = gateway.session(path)
                try { runBlocking {
                    val revision = cold.open("native-master", null, false, false)
                    val saved = cold.exportItem(originalId, revision)
                    assertEquals("ui-updated-token", com.monicapass.kmp.providers.mdbx.MdbxSteamPayload.decode(saved).accessToken)
                    assertEquals(f.local.title, saved.item.title)
                } } finally { cold.lock() }
            }
        }
    }
    @Test fun ownWriteRevisionDoesNotCancelInFlightSessionRefresh() {
        KeePassSteamFixture(auth, community, nativeSteamRaw).use { f ->
            prepareNativeSteam(f)
            val reading = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
            f.source.afterWrite = { f.source.reading = reading; f.source.release = release }
            runDesktopComposeUiTest(width = 1280, height = 1000) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { SteamVaultScreen(f.app) } } }
                onNodeWithTag("steam_native_refresh_session").performScrollTo().performClick()
                waitUntil(timeoutMillis = 15_000) { reading.isCompleted }
                waitForIdle()
                release.complete(Unit)
                waitUntil(timeoutMillis = 15_000) { !f.app.steamAuthBusy }
                assertNotNull(f.app.steamAuthMessage, "Saved source was not republished: issue=${f.app.steamAuthIssue};error=${f.app.steamAuthError};current=${f.app.steamNativeSourceCurrent};writes=${f.source.writes}")
                assertEquals("ui-updated-token", f.app.steamSession(f.app.steamOnlineAccounts.single().id)?.accessToken)
            }
        }
    }
    private val community = object : SteamCommunityService by UnavailableSteamCommunityService {
        override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long) = emptyList<SteamConfirmation>()
    }
    private val auth = object : SteamAuthenticationService by UnavailableSteamAuthenticationService {
        override suspend fun refreshSession(steamId: String, refreshToken: String) = SteamAuthenticatedSession(steamId, "synthetic", "ui-updated-token")
        override suspend fun beginCredentialLogin(accountName: String, password: String): SteamCredentialLoginResult {
            assertEquals("synthetic", accountName); assertEquals("synthetic-steam-password", password)
            return SteamCredentialLoginResult.Ready(SteamAuthenticatedSession("76561198000000001", accountName, "ui-login-token"))
        }
    }
    @Test fun actualKeePassDetailOpensNativeSteamAndRefreshWritesOnlyOriginalSource() {
        KeePassSteamFixture(auth, community, nativeSteamRaw).use { f ->
            prepareNativeSteam(f); f.app.clearSteamNativeSource(); f.select()
            runDesktopComposeUiTest(width = 1280, height = 1000) {
                setContent { CompositionLocalProvider(LocalDesktopWorkspace provides f.app.desktopWorkspace, LocalAppResumed provides true) {
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        if (f.state.visible) ProviderWorkspaceScreen(f.app)
                        else SteamDesktopDestination(f.app)
                    } }
                } }
                onNodeWithTag("keepass-steam-online-source").performScrollTo().performClick()
                waitUntil(timeoutMillis = 15_000) { f.app.steamOnlineAccounts.size == 1 && !f.app.steamNetworkBusy }
                onNodeWithTag("steam_native_source_card").assertExists()
                onNodeWithTag("steam_native_refresh_session").performScrollTo().performClick()
                waitUntil(timeoutMillis = 15_000) { f.app.steamAuthMessage != null && !f.app.steamAuthBusy }
                assertEquals(2, f.source.writes); assertEquals(f.local, runBlocking { f.vault.getSecureItems().single() })
                capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_native_source_card"))).captureToImage(), "normal-light")
                onNodeWithText("ui-updated-token", substring = true).assertDoesNotExist()
            }
        }
    }
    @Test fun nativeSourceCardsAndLoginDialogWorkInFiveLocalesWithLargeDarkText() {
        for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            KeePassSteamFixture(auth, community, nativeSteamRaw).use { f ->
                prepareNativeSteam(f)
                runDesktopComposeUiTest(width = 1280, height = 1000) {
                    setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f), LocalAppResumed provides true,
                        LocalDesktopWorkspace provides f.app.desktopWorkspace) {
                        MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.DARK) { SteamVaultScreen(f.app, Modifier.fillMaxSize()) } }
                    } }
                    onNodeWithTag("steam_native_refresh_session").performScrollTo().assertIsDisplayed().assertIsEnabled()
                    capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_native_source_card"))).captureToImage(), "${language.name.lowercase()}-large-dark")
                    onNodeWithTag("steam_native_login").performScrollTo().performClick()
                    onNodeWithTag("steam_login_password").performScrollTo().performTextInput("synthetic-steam-password")
                    capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_login_submit"))).captureToImage(), "${language.name.lowercase()}-login-large-dark")
                    onNodeWithTag("steam_login_submit").assertIsDisplayed().performClick()
                    waitUntil(timeoutMillis = 15_000) { f.app.steamAuthMessage != null && !f.app.steamAuthBusy }
                    assertEquals(2, f.source.writes); assertEquals(f.local, runBlocking { f.vault.getSecureItems().single() })
                    assertEquals("ui-login-token", f.app.steamSession(f.app.steamOnlineAccounts.single().id)!!.accessToken)
                }
            }
        }
    }
    private fun capture(bitmap: ImageBitmap, name: String) {
        val pixels = bitmap.toPixelMap(); val output = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) output.setRGB(x,y,pixels[x,y].toArgb())
        val directory = File(System.getProperty("monica.kmp.uiEvidenceDir"), "steam-native-source").apply { mkdirs() }
        ImageIO.write(output, "png", File(directory, "$name.png"))
    }
}
