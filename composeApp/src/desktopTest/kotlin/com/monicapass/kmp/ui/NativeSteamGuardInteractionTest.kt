package com.monicapass.kmp.ui

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.platform.DesktopSensitiveClipboard
import com.monicapass.kmp.ui.platform.*
import com.monicapass.kmp.ui.secondary.SteamVaultScreen
import com.monicapass.kmp.ui.secondary.formatSteamCode
import com.monicapass.kmp.providers.DesktopMdbxWorkspaceGateway
import com.monicapass.kmp.providers.mdbx.SavedMdbxConnection
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import javax.swing.JPanel
import kotlinx.coroutines.runBlocking
import java.awt.datatransfer.*
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class NativeSteamGuardInteractionTest {
    @Test fun actualNativeGuardListAndReadonlyDetailWorkInFiveLargeDarkLocales() {
        for (language in listOf(VaultLanguage.ENGLISH,VaultLanguage.CHINESE,VaultLanguage.JAPANESE,VaultLanguage.RUSSIAN,VaultLanguage.VIETNAMESE)) {
            val nextLabel=when(language) {
                VaultLanguage.CHINESE->"下一组"
                VaultLanguage.JAPANESE->"次のコード"
                VaultLanguage.RUSSIAN->"Следующий код"
                VaultLanguage.VIETNAMESE->"Mã tiếp theo"
                else->"Next"
            }
            KeePassSteamFixture(rawData=nativeSteamRaw).use { f ->
                prepareNativeSteam(f)
                f.app.updateUiCustomizationPreferences(f.app.uiCustomizationPreferences.copy(authenticatorCardHideCodeByDefault=true))
                val before=Files.readAllBytes(f.path); val local=runBlocking { f.vault.getSecureItems() }
                val clipboard=Clipboard("synthetic-ui-guard"); val copy=DesktopSensitiveClipboard(clipboard)
                try {
                    runDesktopComposeUiTest(width=1280,height=1000) {
                        setContent { CompositionLocalProvider(LocalDensity provides Density(1f,1.5f),LocalAppResumed provides true,
                            LocalSensitiveClipboard provides copy,LocalDesktopWorkspace provides f.app.desktopWorkspace) {
                            MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.DARK) { SteamVaultScreen(f.app) } }
                        } }
                        onNodeWithTag("steam_online_menu").performClick(); onNodeWithTag("steam_section_code").performClick()
                        waitUntil(timeoutMillis=15_000) { onAllNodesWithTag("steam_native_guard_code",useUnmergedTree=true).fetchSemanticsNodes().size==1 }
                        onNodeWithTag("steam_native_guard_code",useUnmergedTree=true).performScrollTo().assertTextEquals("•• •••")
                        onNodeWithTag("steam_native_guard_next",useUnmergedTree=true).assertTextEquals("•• •••")
                        onNodeWithTag("steam_native_guard_next_label",useUnmergedTree=true).assertTextEquals(nextLabel)
                        val id=f.app.steamOnlineAccounts.single().id
                        capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_native_source_card"))).captureToImage(),"${language.name.lowercase()}-list-large-dark")
                        onNodeWithTag("steam_native_guard_card_$id").performClick()
                        waitUntil(timeoutMillis=15_000) { onAllNodesWithTag("steam_native_guard_detail").fetchSemanticsNodes().size==1 }
                        onNodeWithTag("steam_native_guard_code",useUnmergedTree=true).assertTextEquals("•• •••")
                        onNodeWithText("76561198000000001").assertExists(); onNodeWithText("android:synthetic").assertExists()
                        onNodeWithTag("steam_detail_export").assertDoesNotExist(); onNodeWithTag("steam_native_guard_reveal").performClick()
                        waitUntil(timeoutMillis=15_000) { f.app.nativeSteamGuard.isRevealed(id) }
                        // A 30-second boundary revokes the previous view before the next
                        // Compose frame publishes the new one. Observe both rendered values
                        // against one current snapshot rather than querying the clock twice.
                        waitUntil(timeoutMillis=15_000) {
                            val view=f.app.nativeSteamGuard.visible(System.currentTimeMillis()/1000+f.app.totpTimeOffsetSeconds)
                                .singleOrNull() ?: return@waitUntil false
                            runCatching {
                                onNodeWithTag("steam_native_guard_code",useUnmergedTree=true).assertTextEquals(formatSteamCode(view.code))
                                onNodeWithTag("steam_native_guard_next",useUnmergedTree=true).assertTextEquals(formatSteamCode(view.nextCode))
                            }.isSuccess
                        }
                        onNodeWithTag("steam_native_guard_copy").performClick()
                        waitUntil(timeoutMillis=15_000) { runCatching { (clipboard.getData(DataFlavor.stringFlavor) as String).length==5 }.getOrDefault(false) }
                        capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_native_guard_detail"))).captureToImage(),"${language.name.lowercase()}-detail-large-dark")
                        runOnIdle { f.app.updateSteamForeground(false) }
                        waitUntil(timeoutMillis=10_000) { f.app.steamNativeSource==null }
                        onNodeWithText("76561198000000001").assertDoesNotExist(); onNodeWithTag("steam_native_guard_code",useUnmergedTree=true).assertDoesNotExist()
                    }
                    assertContentEquals(before,Files.readAllBytes(f.path)); assertEquals(local,runBlocking { f.vault.getSecureItems() }); assertEquals(1,f.source.writes)
                } finally { copy.close() }
            }
        }
    }
    @Test fun normalKeePassAndMdbxKeepListBesideDetailAndBackDoesNotLoseSource() {
        for (mdbx in listOf(false,true)) {
            val gateway=com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
            KeePassSteamFixture(rawData=nativeSteamRaw,mdbxGateway=gateway).use { f ->
                prepareNativeSteam(f)
                var nativePath=f.path
                if (mdbx) {
                    f.app.clearSteamNativeSource()
                    val state=f.state.mdbx; val path=f.root.resolve("guard-ui.mdbx")
                    fun settle()=runBlocking { withTimeout(20_000) { while(state.busy) delay(5) } }
                    state.show(); settle(); state.connect(SavedMdbxConnection(path.toString(),"Synthetic MDBX"),"native-master",null,true,false) {}; settle()
                    state.saveFolder("Steam") {}; settle(); state.select(state.folders.single()); settle()
                    state.chooseLocalSteam(); settle(); state.copyLocalSteam(f.local); settle()
                    assertNull(state.problem)
                    f.app.selectSteamNativeSource(state.nativeSteamSource()); settleNativeSteam(f.app)
                    nativePath=path
                }
                val before=Files.readAllBytes(nativePath); val local=runBlocking { f.vault.getSecureItems() }
                val clipboard=Clipboard("guard-wide"); val copy=DesktopSensitiveClipboard(clipboard)
                try {
                    runDesktopComposeUiTest(width=1280,height=1000) {
                        setContent { CompositionLocalProvider(LocalSensitiveClipboard provides copy) {
                            MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { SteamVaultScreen(f.app) } }
                        } }
                        onNodeWithTag("steam_online_menu").performClick(); onNodeWithTag("steam_section_code").performClick()
                        waitUntil(timeoutMillis=15_000) { onAllNodesWithTag("steam_native_guard_code",useUnmergedTree=true).fetchSemanticsNodes().size==1 }
                        val id=f.app.steamOnlineAccounts.single().id
                        onNodeWithTag("steam_native_guard_list_pane").assertExists(); onNodeWithTag("steam_native_guard_detail").assertDoesNotExist()
                        onNodeWithTag("steam_native_guard_card_$id").performClick()
                        waitUntil(timeoutMillis=15_000) { onAllNodesWithTag("steam_native_guard_code",useUnmergedTree=true).fetchSemanticsNodes().size==2 }
                        onNodeWithTag("steam_native_guard_progress").assertExists()
                        val detail=hasAnyAncestor(hasTestTag("steam_native_guard_detail"))
                        onNode(hasTestTag("steam_native_guard_copy") and detail).performClick()
                        waitUntil(timeoutMillis=15_000) { runCatching { (clipboard.getData(DataFlavor.stringFlavor) as String).length==5 }.getOrDefault(false) }
                        onNode(hasContentDescription("Copied to clipboard") and detail).assertExists()
                        onNodeWithTag("steam_detail_export").assertDoesNotExist()
                        capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_native_guard_list_pane"))).captureToImage(),"${if(mdbx) "mdbx" else "keepass"}-wide-normal-light")
                        onNodeWithTag("steam_native_guard_back").performClick()
                        waitUntil(timeoutMillis=10_000) { onAllNodesWithTag("steam_native_guard_detail").fetchSemanticsNodes().isEmpty() }
                        assertTrue(f.app.steamNativeSourceCurrent)
                        onNodeWithTag("steam_native_guard_code",useUnmergedTree=true).assertExists()
                        runOnIdle { f.app.updateUiCustomizationPreferences(f.app.uiCustomizationPreferences.copy(
                            validatorUnifiedProgressBar="DISABLED",validatorSmoothProgress=false,
                            validatorProgressBarStyle=com.monicapass.kmp.domain.UiCustomizationPreferences.PROGRESS_STYLE_WAVE)) }
                        onNode(hasTestTag("steam_native_guard_progress") and hasAnyAncestor(hasTestTag("steam_native_guard_card_$id")),useUnmergedTree=true).assertExists()
                    }
                    assertContentEquals(before,Files.readAllBytes(nativePath)); assertEquals(local,runBlocking { f.vault.getSecureItems() })
                } finally { copy.close() }
            }
        }
    }

    @Test fun actualCodeOnlyKeePassDetailNeverPresentsLocalPlaceholderAsSteamId() {
        val raw="""{"monica_local_steamid":"monica-missing-steamid-0123456789abcdef","account_name":"synthetic","monica_display_name":"guarddemo","shared_secret":"AQIDBAUGBwgJCgsMDQ4PEBESExQ="}"""
        KeePassSteamFixture(rawData=raw).use { f ->
            prepareNativeSteam(f); val before=Files.readAllBytes(f.path)
            runDesktopComposeUiTest(width=720,height=1000) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { SteamVaultScreen(f.app) } } }
                onNodeWithTag("steam_online_menu").performClick(); onNodeWithTag("steam_section_code").performClick()
                waitUntil(timeoutMillis=15_000) { onAllNodesWithTag("steam_native_guard_code",useUnmergedTree=true).fetchSemanticsNodes().size==1 }
                val id=f.app.steamOnlineAccounts.single().id
                onNodeWithTag("steam_native_guard_card_$id").performClick()
                waitUntil(timeoutMillis=15_000) { onAllNodesWithTag("steam_native_guard_detail").fetchSemanticsNodes().size==1 }
                onNodeWithText("monica-missing-steamid-0123456789abcdef").assertDoesNotExist()
                assertEquals("",f.app.nativeSteamGuard.visible(System.currentTimeMillis()/1000).single().steamId)
                capture(onNode(isRoot() and hasAnyDescendant(hasTestTag("steam_native_guard_detail"))).captureToImage(),"code-only-narrow-normal-light")
                onNodeWithTag("steam_native_guard_back").performClick()
                waitUntil(timeoutMillis=10_000) { onAllNodesWithTag("steam_native_guard_detail").fetchSemanticsNodes().isEmpty() }
            }
            assertContentEquals(before,Files.readAllBytes(f.path)); assertEquals(1,f.source.writes)
        }
    }
    @Test fun changedSourceCopyRemovesActualCodeNodesWithoutTouchingClipboard() {
        KeePassSteamFixture(rawData=nativeSteamRaw).use { f ->
            prepareNativeSteam(f); val before=Files.readAllBytes(f.path)
            val clipboard=Clipboard("guard-changed").apply { setContents(StringSelection("existing"),null) }; val copy=DesktopSensitiveClipboard(clipboard)
            try {
                runDesktopComposeUiTest(width=1280,height=1000) {
                    setContent { CompositionLocalProvider(LocalSensitiveClipboard provides copy) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { SteamVaultScreen(f.app) } }
                    } }
                    onNodeWithTag("steam_online_menu").performClick(); onNodeWithTag("steam_section_code").performClick()
                    waitUntil(timeoutMillis=15_000) { onAllNodesWithTag("steam_native_guard_copy").fetchSemanticsNodes().size==1 }
                    onNodeWithTag("steam_native_guard_copy").performScrollTo()
                    runOnIdle { Files.write(f.path,before.copyOf().also { it[it.lastIndex]=(it.last()+1).toByte() }) }
                    onNodeWithTag("steam_native_guard_copy").performClick()
                    waitUntil(timeoutMillis=15_000) { !f.app.steamNativeSourceCurrent }
                    onNodeWithTag("steam_native_guard_code",useUnmergedTree=true).assertDoesNotExist()
                    assertEquals("existing",clipboard.getData(DataFlavor.stringFlavor)); assertEquals(1,f.source.writes)
                }
            } finally { copy.close() }
        }
    }
    private fun capture(bitmap:ImageBitmap,name:String) {
        val pixels=bitmap.toPixelMap(); val output=BufferedImage(bitmap.width,bitmap.height,BufferedImage.TYPE_INT_ARGB)
        for(y in 0 until bitmap.height) for(x in 0 until bitmap.width) output.setRGB(x,y,pixels[x,y].toArgb())
        val directory=File(System.getProperty("monica.kmp.uiEvidenceDir"),"steam-native-guard").apply { mkdirs() }
        ImageIO.write(output,"png",File(directory,"$name.png"))
    }
}
