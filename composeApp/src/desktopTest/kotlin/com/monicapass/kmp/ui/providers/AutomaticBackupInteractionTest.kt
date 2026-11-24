package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.JvmBackupPayloadStore
import com.monicapass.kmp.providers.backup.*
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class AutomaticBackupInteractionTest {
    @Test fun boundsCancelAndExplicitEnableArePreservedAcrossColdOpen() = fixture { f ->
        onNodeWithTag("auto-backup-settings").performClick()
        onNodeWithTag("auto-backup-hours").performTextReplacement("0")
        onNodeWithTag("auto-backup-confirm").assertIsNotEnabled()
        onNodeWithTag("auto-backup-hours").performTextReplacement("12")
        onNodeWithTag("auto-backup-keep").performTextReplacement("31")
        onNodeWithTag("auto-backup-confirm").assertIsNotEnabled()
        onNodeWithTag("auto-backup-keep").performTextReplacement("3")
        onNodeWithText("Cancel").performClick()
        assertFalse(runBlocking { f.vault.getAutomaticBackupConfig() }.enabled)
        onNodeWithTag("auto-backup-settings").performClick()
        onNodeWithTag("auto-backup-hours").performTextReplacement("12")
        onNodeWithTag("auto-backup-keep").performTextReplacement("3")
        onNodeWithTag("auto-backup-confirm").performClick()
        waitUntil(timeoutMillis = 10_000) { f.state.config.enabled }
        onNodeWithTag("auto-backup-status").assertTextEquals("Waiting for the next backup")
        val cold = SecureVaultService(JvmFileVaultStorage(File(f.root, "vault.mkv")), JvmVaultCrypto(10_000))
        try { runBlocking { assertIs<VaultOpenResult.Success>(cold.unlock(MASTER)); val config = cold.getAutomaticBackupConfig()
            assertEquals(12, config.intervalHours); assertEquals(3, config.keepCount); assertEquals("chosen", config.directory)
        } } finally { cold.close() }
        onNodeWithTag("auto-backup-disable").performClick()
        waitUntil(timeoutMillis = 10_000) { !f.state.config.enabled }
        onNodeWithTag("auto-backup-status").assertTextEquals("Disabled")
    }

    @Test fun pendingUploadBlocksChangingDestinationButAllowsStopAndVerification() = fixture { f ->
        runOnIdle {
            runBlocking {
                f.vault.saveAutomaticBackupConfig(AutomaticBackupConfig(enabled = true, account = ACCOUNT, owner = "owner",
                    pending = PendingBackup("id", "old/backup", "0".repeat(64)), status = BackupStatus.REVIEW), f.vault.sessionGeneration)
                f.state.hydrate()
            }
        }
        onNodeWithTag("auto-backup-settings").assertIsNotEnabled()
        onNodeWithTag("auto-backup-now").assertIsEnabled()
        onNodeWithTag("auto-backup-disable").performClick()
        waitUntil(timeoutMillis = 10_000) { !f.state.config.enabled }
        assertNotNull(f.state.config.pending)
        onNodeWithTag("auto-backup-now").assertIsEnabled()
    }

    @Test fun stoppingAVerifiedScheduleShowsDisabledInsteadOfLeavingAnActiveStatus() = fixture { f ->
        runOnIdle { runBlocking {
            f.vault.saveAutomaticBackupConfig(AutomaticBackupConfig(enabled = true, account = ACCOUNT, status = BackupStatus.COMPLETE), f.vault.sessionGeneration)
            f.state.hydrate()
        } }
        onNodeWithTag("auto-backup-disable").performClick()
        waitUntil(timeoutMillis = 10_000) { !f.state.config.enabled }
        onNodeWithTag("auto-backup-status").assertTextEquals("Disabled")
    }

    private fun fixture(block: ComposeUiTest.(Fixture) -> Unit) {
        val root = Files.createTempDirectory("monica-auto-backup-ui-").toFile()
        val vault = SecureVaultService(JvmFileVaultStorage(File(root, "vault.mkv")), JvmVaultCrypto(10_000), workerContext = Dispatchers.IO)
        try {
            runBlocking { vault.create(MASTER) }
            runDesktopComposeUiTest(width = 680, height = 820) {
                val f = Fixture(root, vault)
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { AutomaticBackupState(vault,
                        AutomaticBackupService(vault, JvmBackupPayloadStore(File(root, "pending")), System::currentTimeMillis), scope) }
                    f.state = state
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        Surface(Modifier.fillMaxSize()) { AutomaticBackupPanel(state, ACCOUNT, WebDavPath("chosen"), true) }
                    } }
                }
                onNodeWithTag("auto-backup-panel").assertExists()
                block(f)
            }
        } finally { vault.close(); check(root.name.startsWith("monica-auto-backup-ui-")); root.deleteRecursively() }
    }
    private class Fixture(val root: File, val vault: SecureVaultService) { lateinit var state: AutomaticBackupState }
    companion object { const val MASTER = "Synthetic UI master"; val ACCOUNT = WebDavAccount("https://synthetic.invalid", "u", "p") }
}
