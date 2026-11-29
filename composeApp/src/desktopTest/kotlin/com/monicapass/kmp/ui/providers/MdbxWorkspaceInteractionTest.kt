package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.nio.file.Files
import java.io.File
import java.util.Locale
import javax.swing.JPanel
import javax.imageio.ImageIO
import java.awt.image.BufferedImage
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MdbxWorkspaceInteractionTest {
    @Test fun androidStyledWorkspaceCreatesEditsRecyclesAndReopensRealNativeVault() {
        val locale = Locale.getDefault()
        val directory = Files.createTempDirectory("mdbx-pc-ui-")
        val password = "synthetic-mdbx-ui-password"
        val selection = SavedMdbxConnection(directory.resolve("Synthetic.mdbx").toString(), "Synthetic.mdbx")
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking { service.create("local-master") }
        val native = com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val gateway = object : MdbxWorkspaceGateway by native {
            override suspend fun choose(create: Boolean) = selection
            override suspend fun chooseAttachment() = MdbxUpload("说明.txt", "text/plain", "synthetic attachment text".encodeToByteArray())
        }
        var state: MdbxWorkspaceState? = null
        var focused by mutableStateOf(true)
        try { runDesktopComposeUiTest(width = 1100, height = 1000) {
            setContent {
                val scope = rememberCoroutineScope()
                val current = remember { MdbxWorkspaceState(service, scope, gateway) }
                SideEffect { state = current }; LaunchedEffect(Unit) { current.show() }
                val base = LocalWindowInfo.current
                val focus = remember(base) { object : WindowInfo by base { override val isWindowFocused get() = focused } }
                CompositionLocalProvider(LocalWindowInfo provides focus, com.monicapass.kmp.ui.platform.LocalAppResumed provides focused) {
                    MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) { MdbxWorkspaceScreen(current) } }
                }
            }
            waitUntil(timeoutMillis = 20_000) { state != null && !state!!.busy }
            onNodeWithTag("mdbx-create").performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("mdbx-unlock-password").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("mdbx-unlock-password").performTextInput(password)
            onNodeWithTag("mdbx-connect-confirm").performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.unlocked && !state!!.busy }
            assertNull(state!!.problem)
            onNodeWithText("新建文件夹").performClick()
            onNodeWithTag("mdbx-folder-name").performTextInput("工作账号")
            onNodeWithTag("mdbx-folder-save").performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.folders.size == 1 && !state!!.busy }
            onNodeWithText("工作账号").performClick()
            waitUntil(timeoutMillis = 10_000) { state!!.folder != null && !state!!.busy }
            onNodeWithText("新建项目").performClick()
            onNodeWithTag("mdbx-entry-title").performTextInput("邮件账号")
            onNodeWithTag("mdbx-entry-account").performTextInput("synthetic@example.test")
            onNodeWithTag("mdbx-entry-password").performTextInput("  preserved secret  ")
            onNodeWithTag("mdbx-add-attachment").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { !state!!.busy }
            onNodeWithText("说明.txt").assertIsDisplayed()
            capture("editor-chinese")
            onNodeWithTag("mdbx-entry-save").performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.items.size == 1 && !state!!.busy }
            assertNull(state!!.problem)
            onNodeWithText("  preserved secret  ").assertDoesNotExist()
            capture("list-chinese")
            onNodeWithText("邮件账号").performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.detail != null && !state!!.busy }
            onNodeWithText("  preserved secret  ").assertIsDisplayed()
            val attachment = state!!.detail!!.attachments.single()
            onNodeWithTag("mdbx-attachment-${attachment.id}").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("attachment_preview_text").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("attachment_preview_text").assertTextContains("synthetic attachment text")
            onNodeWithTag("attachment_preview_external").assertDoesNotExist()
            onNodeWithTag("attachment_preview_save").assertDoesNotExist()
            onNodeWithTag("attachment_preview_close").performClick()
            onNodeWithText("编辑").performClick()
            onNodeWithTag("mdbx-entry-title").performTextReplacement("更新的邮件账号")
            onNodeWithTag("mdbx-entry-save").performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.items.single().title == "更新的邮件账号" && !state!!.busy }
            val id = state!!.items.single().id
            onNodeWithTag("mdbx-trash-$id").performClick()
            onNode(hasText("删除") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.items.isEmpty() && !state!!.busy }
            onNodeWithText("回收站").performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.items.size == 1 && !state!!.busy }
            onNodeWithTag("mdbx-trash-$id").performClick()
            onNode(hasText("恢复") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.items.isEmpty() && !state!!.busy }
            runOnIdle { focused = false }
            waitUntil(timeoutMillis = 10_000) { !state!!.unlocked }
            assertNull(state!!.detail)
            runOnIdle { focused = true }
            onNodeWithTag("mdbx-saved-Synthetic.mdbx").performClick()
            onNodeWithTag("mdbx-unlock-password").performTextInput(password)
            onNodeWithTag("mdbx-connect-confirm").performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.unlocked && !state!!.busy }
            onNodeWithText("工作账号").performClick()
            waitUntil(timeoutMillis = 10_000) { state!!.items.size == 1 && !state!!.busy }
            assertEquals("更新的邮件账号", state!!.items.single().title)
            onNodeWithText("更新的邮件账号").performClick()
            waitUntil(timeoutMillis = 10_000) { state!!.detail != null && !state!!.busy }
            assertEquals(attachment.sha256, state!!.detail!!.attachments.single().sha256)
            runOnIdle { state!!.closeDetail() }
            onNodeWithTag("mdbx-history-open").performClick()
            waitUntil(timeoutMillis = 10_000) { state!!.history != null && !state!!.busy }
            assertTrue(state!!.history!!.any { commit -> commit.changes.any { it.id == attachment.id } })
            onNodeWithTag("mdbx-history").assertIsDisplayed()
            capture("history-chinese", dialog = true)
            runOnIdle { focused = false }
            waitUntil(timeoutMillis = 10_000) { !state!!.unlocked }
            assertNull(state!!.history)
            onNodeWithTag("mdbx-history").assertDoesNotExist()
            assertEquals(selection, runBlocking { service.getProviderConnections().localMdbx.single() })
            runOnIdle { state!!.hide() }
        } } finally { state?.lock(true); service.close(); Locale.setDefault(locale) }
        // Native handle retirement is asynchronous; retain task fixture until later cleanup.
    }

    @Test fun databaseTilesAndDialogsRenderAllFiveLocalesAtLargeText() {
        val locale = Locale.getDefault()
        try { for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
            runBlocking {
                vault.create("local-master")
                vault.saveProviderConnections(ProviderConnections(localMdbx = listOf(SavedMdbxConnection("synthetic", "MDBX · 工作资料库"))), vault.sessionGeneration, expected = vault.getProviderConnections())
            }
            runDesktopComposeUiTest(width = 1100, height = 1000) {
                var state: MdbxWorkspaceState? = null
                setContent {
                    val scope = rememberCoroutineScope()
                    val gateway = remember { object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway { override val available = true } }
                    val current = remember { MdbxWorkspaceState(vault, scope, gateway) }; SideEffect { state = current }
                    LaunchedEffect(Unit) { current.show() }
                    val base = LocalWindowInfo.current
                    val focus = remember(base) { object : WindowInfo by base { override val isWindowFocused = true } }
                    CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f), LocalWindowInfo provides focus) {
                        MonicaResourceProvider(language) { MonicaTheme(themeMode = VaultThemeMode.DARK) { MdbxWorkspaceScreen(current) } }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { state?.saved?.size == 1 }
                onNodeWithTag("mdbx-open").assertIsDisplayed(); onNodeWithTag("mdbx-create").assertIsDisplayed()
                capture("tiles-${language.name.lowercase()}-large")
                onNodeWithTag("mdbx-saved-MDBX · 工作资料库").performClick()
                onNodeWithTag("mdbx-unlock-password").assertIsDisplayed()
                capture("unlock-${language.name.lowercase()}-large", dialog = true)
                runOnIdle { state!!.hide() }
            }
            vault.close()
        } } finally { Locale.setDefault(locale) }
    }
    private fun ComposeUiTest.capture(name: String, dialog: Boolean = false) {
        val bitmap = (if (dialog) onNode(isDialog()) else onRoot()).captureToImage()
        val pixels = bitmap.toPixelMap()
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) image.setRGB(x,y,pixels[x,y].toArgb())
        val root = File(System.getProperty("monica.kmp.uiEvidenceDir"), "mdbx-native").apply { mkdirs() }
        ImageIO.write(image, "png", File(root, "$name.png"))
    }
}
