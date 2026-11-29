package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.platform.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.nio.file.Files
import javax.swing.JPanel
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MdbxPickerInteractionTest {
    @Test fun actualScreenRetainsPasswordAndEditorUntilOwnedPickerResumes() {
        val root = Files.createTempDirectory("mdbx-screen-picker-")
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking { vault.create("synthetic-local-password") }
        val key = CompletableDeferred<ByteArray?>()
        val attachment = CompletableDeferred<MdbxUpload?>()
        val native = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val gateway = object : MdbxWorkspaceGateway by native {
            override suspend fun choose(create: Boolean) = SavedMdbxConnection(root.resolve("vault.mdbx").toString(), "synthetic")
            override suspend fun chooseKey() = key.await()
            override suspend fun chooseAttachment() = attachment.await()
        }
        var state: MdbxWorkspaceState? = null
        var focused by mutableStateOf(true)
        try { runDesktopComposeUiTest(width = 1100, height = 1000) {
            setContent {
                val scope = rememberCoroutineScope()
                val current = remember { MdbxWorkspaceState(vault, scope, gateway) }
                SideEffect { state = current }; LaunchedEffect(Unit) { current.show() }
                CompositionLocalProvider(LocalAppResumed provides focused, LocalRetainMdbxSelection provides true) {
                    MonicaResourceProvider(VaultLanguage.CHINESE) {
                        MonicaTheme(themeMode = VaultThemeMode.LIGHT) { MdbxWorkspaceScreen(current) }
                    }
                }
            }
            waitUntil(timeoutMillis = 20_000) { state != null && !state!!.busy }
            onNodeWithTag("mdbx-create").performClick()
            onNodeWithTag("mdbx-unlock-password").performTextInput("synthetic-native-password")
            onNodeWithTag("mdbx-key-select").performClick()
            waitUntil(timeoutMillis = 5_000) { state!!.selectionPending }
            runOnIdle { focused = false }
            onNodeWithTag("mdbx-unlock-password").assertExists()
            runOnIdle { key.complete(null) }
            waitForIdle()
            assertTrue(state!!.selectionPending)
            runOnIdle { focused = true }
            waitUntil(timeoutMillis = 5_000) { !state!!.busy }
            onNodeWithTag("mdbx-connect-confirm").assertIsEnabled().performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.unlocked && !state!!.busy }
            assertNull(state!!.problem)
            onNodeWithText("新建文件夹").performClick()
            onNodeWithTag("mdbx-folder-name").performTextInput("synthetic")
            onNodeWithTag("mdbx-folder-save").performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.folders.size == 1 && !state!!.busy }
            onNode(hasText("synthetic") and hasClickAction()).performClick()
            waitUntil(timeoutMillis = 10_000) { state!!.folder != null && !state!!.busy }
            onNodeWithText("新建项目").performClick()
            onNodeWithTag("mdbx-entry-title").performTextInput("draft retained")
            onNodeWithTag("mdbx-add-attachment").performScrollTo().performClick()
            waitUntil(timeoutMillis = 5_000) { state!!.selectionPending }
            runOnIdle { focused = false }
            onNodeWithTag("mdbx-entry-title").assertTextContains("draft retained")
            runOnIdle { attachment.complete(MdbxUpload("synthetic.txt", "text/plain", byteArrayOf(1, 2, 3))) }
            waitForIdle()
            assertTrue(state!!.unlocked); assertTrue(state!!.selectionPending)
            runOnIdle { focused = true }
            waitUntil(timeoutMillis = 5_000) { !state!!.busy }
            onNodeWithTag("mdbx-entry-title").assertTextContains("draft retained")
            onNodeWithText("synthetic.txt").assertExists()
            onNodeWithTag("mdbx-entry-save").performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.items.size == 1 && !state!!.busy }
            assertEquals("draft retained", state!!.items.single().title)
            runOnIdle { focused = false }
            waitUntil(timeoutMillis = 5_000) { !state!!.unlocked }
            onNodeWithTag("mdbx-entry-title").assertDoesNotExist()
        } } finally { state?.lock(); vault.close() }
    }
}
