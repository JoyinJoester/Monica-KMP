package com.monicapass.kmp.nearby

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.password.NearbyDialog
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class NearbyDialogInteractionTest {
    @Test fun twoWaySyncRequiresConfirmationAndOnlyAppliesSelectedChanges() {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val peer = NearbyPeer("a", "b", "Test Desktop", "id", "synthetic", "127.0.0.1")
        val local = listOf(VaultEntry("a", "Site A", "user", "first"), VaultEntry("b", "Site B", "user", "second"))
        runBlocking {
            vault.create("test-vault")
            local.forEach { vault.upsert(it) }
            vault.saveNearbyPeer(vault.sessionGeneration, null, peer)
        }
        var calls = 0
        val sync = object : NearbySync {
            override suspend fun transfer(mode: NearbyMode, snapshot: NearbySnapshot, invitation: String,
                showCode: suspend (String) -> Unit, savePeer: suspend (NearbyPeer) -> Unit,
                receive: suspend (NearbyReceived) -> Unit) {
                assertEquals(NearbyMode.BOTH, mode)
                calls++
                if (calls == 1) throw java.io.IOException("interrupted transfer")
                savePeer(peer.copy(journal = "updated"))
                val remote = local.map { it.copy(id = "nearby-" + it.id, password = "remote-secret") }
                receive(NearbyReceived(remote, 0, local.associate { "nearby-" + it.id to it.id }))
            }
        }
        try {
            runDesktopComposeUiTest(width = 760, height = 640) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { VaultAppState(vault, scope, { 50L }) }
                    MonicaResourceProvider(VaultLanguage.CHINESE) {
                        MonicaTheme(themeMode = VaultThemeMode.LIGHT) { NearbyDialog(state, sync) {} }
                    }
                }
                fun awaitLabel(label: String) = waitUntil(timeoutMillis = 10000) {
                    onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
                }
                awaitLabel("双向同步")
                onNodeWithText("双向同步").performClick()
                assertEquals(0, calls)
                onNodeWithText("双向同步 · 2").performClick()
                awaitLabel("重试")
                onNodeWithText("重试").performScrollTo().performClick()
                assertEquals(1, calls)
                onNodeWithText("双向同步 · 2").performClick()
                awaitLabel("Site A")
                onNodeWithText("remote-secret", substring = true).assertDoesNotExist()
                onNodeWithText("确认合入本机 · 0").assertIsNotEnabled()
                onNodeWithText("Site A").performClick()
                onNodeWithText("确认合入本机 · 1").assertIsEnabled().performClick()
                awaitLabel("同步已完成")
                assertEquals(2, calls)
                val saved = runBlocking { vault.getAll().associateBy { it.id } }
                assertEquals("remote-secret", saved.getValue("a").password)
                assertEquals("second", saved.getValue("b").password)
            }
        } finally { vault.close() }
    }
}
