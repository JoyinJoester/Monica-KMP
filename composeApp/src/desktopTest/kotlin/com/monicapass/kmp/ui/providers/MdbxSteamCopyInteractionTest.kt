package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.exchange.SteamMaFileParser
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.providers.DesktopMdbxWorkspaceGateway
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import java.nio.file.Files
import javax.swing.JPanel
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MdbxSteamCopyInteractionTest {
    @Test fun explicitCopyDialogsRetainSourceAndReturnAccountToLocalVault() {
        val local = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        val source = runBlocking {
            local.create("local-master")
            val raw = """{"steamid":"76561198000000001","account_name":"synthetic","monica_display_name":"测试账号","shared_secret":"AQIDBAUGBwgJCgsMDQ4PEBESExQ=","vendor":9007199254740993}"""
            local.upsertLocalSteamImport(SteamMaFileParser.parse(raw.encodeToByteArray(), "test.maFile"), emptyList(), local.sessionGeneration, 1)
        }
        val root = Files.createTempDirectory("mdbx-steam-ui-")
        val connection = SavedMdbxConnection(root.resolve("source.mdbx").toString(), "Synthetic")
        val gateway = com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        var state: MdbxWorkspaceState? = null
        var localChanged = 0
        try { runDesktopComposeUiTest(width = 1100, height = 900) {
            setContent {
                val scope = rememberCoroutineScope()
                val current = remember { MdbxWorkspaceState(local, scope, gateway, onLocalChanged = { localChanged++ }) }
                SideEffect { state = current }
                LaunchedEffect(Unit) { current.connect(connection, "native-master", null, true, false) {} }
                CompositionLocalProvider(com.monicapass.kmp.ui.platform.LocalAppResumed provides true) {
                    MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) { MdbxWorkspaceScreen(current) } }
                }
            }
            waitUntil(timeoutMillis = 20_000) { state?.unlocked == true && !state!!.busy }
            runOnIdle { state!!.saveFolder("Steam") {} }
            waitUntil(timeoutMillis = 20_000) { state!!.folders.isNotEmpty() && !state!!.busy }
            runOnIdle { state!!.select(state!!.folders.single()) }
            waitUntil(timeoutMillis = 10_000) { state!!.folder != null && !state!!.busy }
            onNodeWithTag("mdbx-more").performClick()
            onNodeWithTag("mdbx-copy-steam-in").performClick()
            waitUntil(timeoutMillis = 10_000) { state!!.localSteamSources != null && !state!!.busy }
            onNodeWithTag("mdbx-copy-confirm").assertIsNotEnabled()
            onNodeWithTag("mdbx-copy-source-${source.id}").performClick()
            onNodeWithTag("mdbx-copy-confirm").performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.items.size == 1 && !state!!.busy }
            assertNull(state!!.problem)
            assertEquals(source, runBlocking { local.getSecureItems().single() })
            onNodeWithText("测试账号").performClick()
            waitUntil(timeoutMillis = 10_000) { state!!.detail != null && !state!!.busy }
            onNodeWithTag("mdbx-copy-steam-out").performScrollTo().performClick()
            onNodeWithTag("mdbx-copy-confirm").performClick()
            waitUntil(timeoutMillis = 20_000) { localChanged == 1 && !state!!.busy }
            assertNull(state!!.problem); assertEquals(1, state!!.items.size)
            val returned = runBlocking { local.getSecureItems().single() }
            assertEquals(source.id, returned.id)
            assertTrue(returned.authenticator!!.steamRawJson.contains("9007199254740993"))
        } } finally { state?.lock(true); local.close() }
    }
}
