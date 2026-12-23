package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.providers.SavedWebDavConnection
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.providers.webdav.DavReply
import com.monicapass.kmp.providers.webdav.LoopbackDav
import com.monicapass.kmp.providers.webdav.WebDavAccount
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.desktop.DesktopCommandHost
import com.monicapass.kmp.ui.platform.LocalAppResumed
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.swing.JPanel
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MdbxDesktopLayoutInteractionTest {
    @Test fun wideSelectionReplacesDetailRemasksSecretsAndKeyboardBackReturnsToList() = workspace(compact = false)

    @Test fun compactLargeTextBackKeepsFolderAndFocusLossRemovesDetail() = workspace(compact = true)

    @Test fun remoteReviewChecksBoundAccountAndPathWhileEditingThenDisappearsOnLock() {
        LoopbackDav().use { workspace(compact = false, dav = it) }
    }

    private fun workspace(compact: Boolean, dav: LoopbackDav? = null) {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking { vault.create("synthetic-local-master") }
        val root = Files.createTempDirectory("mdbx-desktop-layout-")
        val binding = MdbxSyncBinding("original", "vaults/synthetic-original.mdbx", automatic = false)
        val connection = SavedMdbxConnection(root.resolve("layout.mdbx").toString(), "Synthetic workspace", remoteSync = binding)
        if (!compact) runBlocking {
            val other = SavedWebDavConnection("other", "Other server", WebDavAccount("https://example.invalid/dav", "user", "fixture"))
            val bound = dav?.let {
                SavedWebDavConnection(binding.webDavId, "Original server", WebDavAccount(it.endpoint, "user", "fixture", allowInsecureHttp = true))
            }
            val before = vault.getProviderConnections()
            vault.saveProviderConnections(before.copy(webDav = listOfNotNull(other, bound)), vault.sessionGeneration, before)
        }
        val gateway = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        var state: MdbxWorkspaceState? = null
        var focused by mutableStateOf(true)
        try {
            runDesktopComposeUiTest(width = if (compact) 720 else 1100, height = 900) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val current = remember { MdbxWorkspaceState(vault, scope, gateway) }
                    SideEffect { state = current }
                    LaunchedEffect(Unit) { current.connect(connection, "synthetic-native-master", null, true, false) {} }
                    val base = LocalWindowInfo.current
                    val window = remember(base) { object : WindowInfo by base { override val isWindowFocused get() = focused } }
                    CompositionLocalProvider(
                        LocalAppResumed provides focused,
                        LocalWindowInfo provides window,
                        LocalDensity provides Density(1f, if (compact) 1.5f else 1f),
                    ) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) {
                            MonicaTheme(themeMode = if (compact) VaultThemeMode.DARK else VaultThemeMode.LIGHT) {
                                DesktopCommandHost(modifier = Modifier.fillMaxSize().testTag("mdbx-layout-test-host")) { MdbxWorkspaceScreen(current) }
                            }
                        }
                    }
                }
                waitUntil(timeoutMillis = 20_000) { state?.unlocked == true && !state!!.busy }
                onNodeWithTag("mdbx-search").assertWidthIsAtLeast(180.dp)
                onNodeWithTag("native-workspace-tools").assertDoesNotExist()
                onNodeWithTag("mdbx-complete-backup").assertDoesNotExist()
                onNodeWithTag("mdbx-remote-config").assertDoesNotExist()
                onNodeWithTag("mdbx-more").performClick()
                if (compact) onNodeWithTag("mdbx-lock").performScrollTo().assertIsDisplayed()
                onNodeWithTag("mdbx-complete-backup").performScrollTo().assertIsDisplayed()
                onNodeWithTag("mdbx-remote-config").performScrollTo().assertIsDisplayed().performClick()
                onNode(isDialog()).assertIsDisplayed()
                val check = onNodeWithTag("mdbx-sync-recheck")
                if (dav != null) {
                    onNodeWithText("Other server").performClick()
                    onNodeWithTag("mdbx-remote-path").performTextReplacement("elsewhere/edited.mdbx")
                    dav.responder = { DavReply(401) }
                    check.performScrollTo().assertIsEnabled().performClick()
                    waitUntil(timeoutMillis = 10_000) { !state!!.busy && state!!.remoteStatus == MdbxSyncStatus.AUTH_REQUIRED }
                    onNodeWithText(binding.path).performScrollTo().assertIsDisplayed()
                    onNode(hasText("Authentication failed.", substring = true) and hasAnyAncestor(isDialog())).performScrollTo().assertIsDisplayed()
                    capture("sync-review-auth", onNode(isDialog()))
                    dav.responder = null
                    check.performScrollTo().assertIsEnabled().performClick()
                    waitUntil(timeoutMillis = 10_000) { !state!!.busy && state!!.remoteStatus == MdbxSyncStatus.LOCAL_SAVED }
                    onNode(hasText("Saved locally", substring = true) and hasAnyAncestor(isDialog())).performScrollTo().assertIsDisplayed()
                    assertEquals(binding, state!!.connection?.remoteSync)
                    assertEquals(listOf("PROPFIND", "PROPFIND"), dav.requests.map { it.method })
                    assertTrue(dav.requests.all { it.rawPath == "/dav/vaults/" })
                    runOnIdle { focused = false }
                    waitUntil(timeoutMillis = 10_000) { !state!!.unlocked }
                    check.assertDoesNotExist()
                    onNodeWithText(binding.path).assertDoesNotExist()
                    return@runDesktopComposeUiTest
                }
                check.performScrollTo().assertIsNotEnabled()
                if (compact) {
                    capture("sync-review-missing-account-compact", onNode(isDialog()))
                    onNodeWithTag("mdbx-remote-confirm").assertDoesNotExist()
                } else {
                    onNodeWithTag("mdbx-remote-confirm").assertIsNotEnabled()
                    onNodeWithText("Other server").performScrollTo().performClick()
                    onNodeWithTag("mdbx-remote-path").performTextReplacement("vaults/edited.mdbx")
                    onNodeWithTag("mdbx-remote-confirm").assertIsEnabled()
                }
                onNodeWithTag("mdbx-remote-disconnect").performScrollTo().performClick()
                onNodeWithText(binding.path).performScrollTo().assertIsDisplayed()
                onNodeWithText("vaults/edited.mdbx").assertDoesNotExist()
                onNodeWithText("Other server").assertDoesNotExist()
                capture(if (compact) "disconnect-compact" else "disconnect-wide", onNode(isDialog()))
                onNodeWithText("Cancel").performClick()
                assertEquals(binding, state!!.connection?.remoteSync)
                onNodeWithTag("mdbx-remote-disconnect").performScrollTo().performClick()
                onNodeWithTag("mdbx-remote-disconnect-confirm").assertIsEnabled().performClick()
                waitUntil(timeoutMillis = 10_000) { !state!!.busy && state!!.connection?.remoteSync == null }
                assertTrue(state!!.unlocked)
                onNode(isDialog()).assertDoesNotExist()
                onNodeWithTag("mdbx-status-sync").assertDoesNotExist()
                onNodeWithTag("mdbx-more").performClick()
                onNodeWithTag("mdbx-remote-now").assertDoesNotExist()
                onNodeWithTag("mdbx-remote-config").performScrollTo().performClick()
                onNodeWithTag("mdbx-remote-disconnect").assertDoesNotExist()
                onNodeWithText("Cancel").performClick()
                onNode(isDialog()).assertDoesNotExist()
                onNodeWithTag("mdbx-more").performClick()
                onNodeWithTag("mdbx-snapshots-open").assertIsDisplayed()
                onNodeWithTag("mdbx-history-open").assertIsDisplayed().performClick()
                waitUntil(timeoutMillis = 10_000) { state!!.history != null && !state!!.busy }
                onNodeWithTag("mdbx-history").assertIsDisplayed()
                runOnIdle { state!!.closeHistory() }
                onNodeWithTag("mdbx-token-collection").performClick()
                waitUntil(timeoutMillis = 10_000) { state!!.tokenCollection && !state!!.busy }
                onNodeWithTag("mdbx-trash-toggle").performClick()
                waitUntil(timeoutMillis = 10_000) { !state!!.tokenCollection && state!!.trash && !state!!.busy }
                onNodeWithTag("mdbx-view-all").performClick()
                waitUntil(timeoutMillis = 10_000) { !state!!.trash && !state!!.busy }
                runOnIdle { state!!.saveFolder("Work") {} }
                waitUntil(timeoutMillis = 20_000) { state!!.folders.size == 1 && !state!!.busy }
                runOnIdle { state!!.select(state!!.folders.single()) }
                waitUntil(timeoutMillis = 20_000) { state!!.folder != null && !state!!.busy }
                val folder = state!!.folder!!.id
                for (name in listOf("First account", "Second account")) {
                    runOnIdle { state!!.saveLogin(MdbxLoginDraft(name, "user@example.test", "secret-$name"), null) {} }
                    waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.items.any { it.title == name } }
                }
                onNode(hasText("First account") and hasClickAction()).performClick()
                waitUntil(timeoutMillis = 20_000) { state!!.detail?.item?.title == "First account" && !state!!.busy }
                onNode(isDialog()).assertDoesNotExist()
                onNodeWithTag("mdbx-detail-edit").assertIsDisplayed().assertIsEnabled()
                onNodeWithText("secret-First account").assertDoesNotExist()
                val saved = "An encrypted recovery copy was saved before this change."
                if (compact) {
                    onAllNodesWithText("First account").assertCountEquals(1)
                    onNodeWithTag("mdbx-status-bar").assertDoesNotExist()
                    onNodeWithText(saved).assertDoesNotExist()
                } else {
                    val host = onNodeWithTag("mdbx-layout-test-host").getUnclippedBoundsInRoot()
                    val bar = onNodeWithTag("mdbx-status-bar").getUnclippedBoundsInRoot()
                    val notice = onNodeWithTag("mdbx-status-message", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
                    assertEquals(host.bottom, bar.bottom)
                    assertTrue(notice.top >= bar.top && notice.bottom <= bar.bottom)
                    onAllNodesWithText(saved, useUnmergedTree = true).assertCountEquals(1)
                }
                capture(if (compact) "compact-large-detail" else "wide-detail")
                onNodeWithTag("mdbx-detail-reveal").performScrollTo().performClick()
                onNodeWithText("secret-First account").assertIsDisplayed()

                if (compact) {
                    onNodeWithTag("mdbx-search").assertDoesNotExist()
                    onNodeWithTag("mdbx-back").performClick()
                    waitUntil(timeoutMillis = 10_000) { state!!.detail == null }
                    assertEquals(folder, state!!.folder?.id)
                    onNodeWithTag("mdbx-search").assertIsDisplayed()
                } else {
                    onNodeWithTag("mdbx-search").assertIsDisplayed()
                    onNode(hasText("Second account") and hasClickAction()).performClick()
                    waitUntil(timeoutMillis = 10_000) { state!!.detail?.item?.title == "Second account" && !state!!.busy }
                    onNodeWithText("secret-First account").assertDoesNotExist()
                    onNodeWithText("secret-Second account").assertDoesNotExist()
                    onNodeWithTag("mdbx-layout-test-host").performKeyInput { withKeyDown(Key.AltLeft) { pressKey(Key.DirectionLeft) } }
                    waitUntil(timeoutMillis = 10_000) { state!!.detail == null }
                    assertEquals(folder, state!!.folder?.id)
                }
                onNode(hasText("First account") and hasClickAction()).performClick()
                waitUntil(timeoutMillis = 10_000) { state!!.detail != null && !state!!.busy }
                onNodeWithText("secret-First account").assertDoesNotExist()
                runOnIdle { focused = false }
                waitUntil(timeoutMillis = 10_000) { !state!!.unlocked }
                assertNull(state!!.detail)
                onNodeWithTag("mdbx-status-bar").assertDoesNotExist()
                onNodeWithTag("mdbx-detail-edit").assertDoesNotExist()
                onNodeWithText("secret-First account").assertDoesNotExist()
            }
        } finally {
            state?.lock(true)
            vault.close()
        }
    }

    private fun ComposeUiTest.capture(name: String, node: SemanticsNodeInteraction = onNodeWithTag("mdbx-layout-test-host")) {
        val pixels = node.captureToImage().toPixelMap()
        val image = BufferedImage(pixels.width, pixels.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) image.setRGB(x, y, pixels[x, y].toArgb())
        val directory = File(requireNotNull(System.getProperty("monica.kmp.uiEvidenceDir")), "mdbx-desktop").apply { mkdirs() }
        ImageIO.write(image, "png", File(directory, "$name.png"))
    }
}
