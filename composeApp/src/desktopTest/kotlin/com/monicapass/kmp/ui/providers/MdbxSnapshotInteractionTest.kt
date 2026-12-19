package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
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
import java.io.File
import java.util.Locale
import javax.swing.JPanel
import javax.imageio.ImageIO
import java.awt.image.BufferedImage
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MdbxSnapshotInteractionTest {
    @Test fun nativeSnapshotCreateReviewCancelRestoreAndBackgroundAreReachable() {
        val root = Files.createTempDirectory("mdbx-snapshot-ui-")
        val local = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking { local.create("local-master") }
        val gateway = com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val connection = SavedMdbxConnection(root.resolve("fixture.mdbx").toString(), "Synthetic")
        var state: MdbxWorkspaceState? = null
        var focused by mutableStateOf(true)
        try { runDesktopComposeUiTest(width = 1120, height = 900) {
            setContent {
                val scope = rememberCoroutineScope()
                val current = remember { MdbxWorkspaceState(local, scope, gateway) }; SideEffect { state = current }
                LaunchedEffect(Unit) { current.connect(connection, "native-master", null, true, false) {} }
                CompositionLocalProvider(com.monicapass.kmp.ui.platform.LocalAppResumed provides focused) {
                    MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) { MdbxWorkspaceScreen(current) } }
                }
            }
            waitUntil(timeoutMillis = 20_000) { state?.unlocked == true && !state!!.busy }
            runOnIdle { state!!.saveFolder("工作") {} }
            waitUntil(timeoutMillis = 20_000) { state!!.folders.isNotEmpty() && !state!!.busy }
            runOnIdle { state!!.select(state!!.folders.single()) }
            waitUntil(timeoutMillis = 10_000) { state!!.folder != null && !state!!.busy }
            runOnIdle { state!!.saveLogin(MdbxLoginDraft("修改前", password = "original"), null) {} }
            waitUntil(timeoutMillis = 20_000) { state!!.items.size == 1 && !state!!.busy }
            val item = state!!.items.single()
            onNodeWithTag("mdbx-more").performClick()
            onNodeWithTag("mdbx-snapshots-open").performClick()
            waitUntil(timeoutMillis = 10_000) { state!!.snapshots != null && !state!!.busy }
            onNodeWithTag("mdbx-snapshot-new").performClick()
            onNodeWithTag("mdbx-snapshot-name").performTextInput("编辑前备份")
            onNodeWithTag("mdbx-snapshot-confirm").performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.snapshots?.size == 1 && !state!!.busy }
            val snapshot = state!!.snapshots!!.single()
            onNodeWithTag("mdbx-snapshots-back").performClick()
            runOnIdle { state!!.reveal(item) }
            waitUntil(timeoutMillis = 10_000) { state!!.detail != null && !state!!.busy }
            runOnIdle { state!!.saveLogin(MdbxLoginDraft("修改后", password = "changed"), state!!.detail) {} }
            waitUntil(timeoutMillis = 20_000) { state!!.items.single().title == "修改后" && !state!!.busy }
            onNodeWithTag("mdbx-more").performClick()
            onNodeWithTag("mdbx-snapshots-open").performClick()
            waitUntil(timeoutMillis = 10_000) { state!!.snapshots != null && !state!!.busy }
            onNodeWithTag("mdbx-snapshot-${snapshot.id}").performClick()
            waitUntil(timeoutMillis = 10_000) { state!!.snapshotPreview != null && !state!!.busy }
            onNodeWithTag("mdbx-snapshot-current").assertIsDisplayed()
            onNodeWithTag("mdbx-snapshot-saved").assertIsDisplayed()
            val folderId = state!!.folders.single().id
            onNodeWithTag("mdbx-snapshot-current-node-$folderId").performClick()
            onNodeWithTag("mdbx-snapshot-saved-node-$folderId").performClick()
            onNodeWithTag("mdbx-snapshot-current-node-${item.id}").assertTextContains("修改后")
            onNodeWithTag("mdbx-snapshot-saved-node-${item.id}").assertTextContains("修改前")
            capture("mdbx-snapshot-compare-zh")
            onNodeWithTag("mdbx-snapshot-restore").performClick()
            onNode(hasText("取消") and hasAnyAncestor(isDialog())).performClick()
            assertEquals("修改后", state!!.items.single().title)
            onNodeWithTag("mdbx-snapshot-restore").performClick()
            onNodeWithTag("mdbx-snapshot-confirm").performClick()
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.snapshotPreview == null }
            assertNull(state!!.problem); assertNotNull(state!!.recoveryPath)
            onNodeWithTag("mdbx-snapshots-back").performClick()
            runOnIdle { state!!.select(state!!.folders.single()) }
            waitUntil(timeoutMillis = 10_000) { state!!.items.size == 1 && !state!!.busy }
            assertEquals("修改前", state!!.items.single().title)
            onNodeWithTag("mdbx-more").performClick()
            onNodeWithTag("mdbx-snapshots-open").performClick()
            waitUntil(timeoutMillis = 10_000) { state!!.snapshots != null && !state!!.busy }
            onNodeWithTag("mdbx-snapshot-${snapshot.id}").performClick()
            waitUntil(timeoutMillis = 10_000) { state!!.snapshotPreview != null && !state!!.busy }
            runOnIdle { focused = false }
            waitUntil(timeoutMillis = 10_000) { !state!!.unlocked }
            assertNull(state!!.snapshots); assertNull(state!!.snapshotPreview)
            onNodeWithTag("mdbx-snapshot-saved").assertDoesNotExist()
        } } finally { state?.lock(true); local.close() }
    }

    private fun ComposeUiTest.capture(name: String) {
        val pixels = onRoot().captureToImage().toPixelMap()
        val result = BufferedImage(pixels.width, pixels.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) result.setRGB(x, y, pixels[x, y].toArgb())
        val target = File(requireNotNull(System.getProperty("monica.kmp.uiEvidenceDir")), "$name.png")
        target.parentFile.mkdirs(); ImageIO.write(result, "png", target)
    }
}
