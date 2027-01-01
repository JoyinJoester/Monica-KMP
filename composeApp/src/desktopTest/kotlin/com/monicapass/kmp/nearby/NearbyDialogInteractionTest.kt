package com.monicapass.kmp.nearby

import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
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
import java.util.Locale
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class NearbyDialogInteractionTest {
    @Test fun rtcKeepsLeadingZeroesAndHidesUnconfirmedDigitsOnBackground() {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        var confirmed = false
        val sync = object : NearbySync {
            override suspend fun webRtc(session: RtcSession) {
                confirmed = session.ui.verify("012345")
            }
            override suspend fun transfer(mode: NearbyMode, snapshot: NearbySnapshot, invitation: String,
                showCode: suspend (String) -> Unit, savePeer: suspend (NearbyPeer) -> Unit,
                receive: suspend (NearbyReceived) -> Unit): Boolean = fail("Unexpected LAN request")
        }
        val locale = Locale.getDefault()
        try {
            runDesktopComposeUiTest(width = 810, height = 780) {
                lateinit var state: VaultAppState
                setContent {
                    val scope = rememberCoroutineScope()
                    state = remember { VaultAppState(vault, scope, { 50L }) }
                    if (state.isUnlocked) MonicaResourceProvider(VaultLanguage.CHINESE) {
                        MonicaTheme(themeMode = VaultThemeMode.LIGHT) { NearbyDialog(state, sync, startRtc = true) {} }
                    }
                }
                runOnIdle { state.initialize() }
                waitForIdle()
                runOnIdle { state.createVault("test-vault", "test-vault") }
                fun awaitLabel(label: String) = waitUntil(timeoutMillis = 10000) {
                    onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
                }
                awaitLabel("手动")
                onNodeWithText("WebDAV").performClick()
                onNodeWithText("WSS").performClick()
                onNodeWithText("手动").performClick()
                System.getProperty("monica.kmp.uiEvidenceDir")?.let { base ->
                    val image = onNode(isDialog()).captureToImage()
                    val pixels = image.toPixelMap()
                    val output = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
                    for (y in 0 until image.height) for (x in 0 until image.width) output.setRGB(x, y, pixels[x, y].toArgb())
                    ImageIO.write(output, "png", File(File(base).apply { mkdirs() }, "rtc.png"))
                }
                onNodeWithText("连接另一台设备").performClick()
                awaitLabel("012 345")
                onNodeWithText("数字一致").assertIsEnabled()
                runOnIdle { state.updateSteamForeground(false) }
                onNodeWithText("012 345").assertDoesNotExist()
                assertFalse(confirmed)
            }
        } finally {
            Locale.setDefault(locale)
            vault.close()
        }
    }

    @Test fun automaticSyncAppliesOrdinaryChangesButLeavesTrashForReview() = runTest {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val state = VaultAppState(vault, backgroundScope, { 50L })
        state.initialize()
        testScheduler.runCurrent()
        state.createVault("test-vault", "test-vault")
        testScheduler.runCurrent()
        assertTrue(state.isUnlocked)
        val generation = vault.sessionGeneration
        val peer = NearbyPeer("a", "b", "Desktop", "id", "synthetic", "127.0.0.1", automatic = true)
        vault.saveNearbyPeer(generation, null, peer)
        val site = VaultEntry("nearby-1", "First", "user", "old")
        val other = site.copy(id = "nearby-2", title = "Second")
        vault.receiveNearby(generation, peer, NearbyReceived(listOf(site, other), 0))
        var calls = 0
        val sync = object : NearbySync {
            override suspend fun transfer(mode: NearbyMode, snapshot: NearbySnapshot, invitation: String,
                showCode: suspend (String) -> Unit, savePeer: suspend (NearbyPeer) -> Unit,
                receive: suspend (NearbyReceived) -> Unit): Boolean {
                assertEquals(NearbyMode.BOTH, mode)
                assertTrue(snapshot.outgoing(mode).isEmpty())
                calls++
                receive(NearbyReceived(listOf(site.copy(password = "new"),
                    other.copy(isDeleted = true, deletedAtEpochMillis = 40)), 0))
                return true
            }
        }
        val job = backgroundScope.launch { state.automaticNearby(sync) }
        testScheduler.runCurrent()
        assertEquals(1, calls)
        assertEquals("new", vault.getAll().single { it.id == site.id }.password)
        val change = vault.nearbySnapshot(generation).changes.single()
        assertFalse(change.local.isDeleted)
        assertTrue(change.remote.isDeleted)
        state.lock()
        testScheduler.advanceTimeBy(61_000)
        assertTrue(job.isCompleted)
        assertEquals(1, calls)
        vault.close()
    }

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
                receive: suspend (NearbyReceived) -> Unit): Boolean {
                assertEquals(NearbyMode.BOTH, mode)
                calls++
                if (calls == 1) throw java.io.IOException("interrupted transfer")
                savePeer(peer.copy(journal = "updated"))
                val remote = local.map { it.copy(id = "nearby-" + it.id, password = "remote-secret") }
                receive(NearbyReceived(remote, 0, local.associate { "nearby-" + it.id to it.id }))
                return true
            }
        }
        val previousLocale = Locale.getDefault()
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
        } finally {
            Locale.setDefault(previousLocale)
            vault.close()
        }
    }
}
