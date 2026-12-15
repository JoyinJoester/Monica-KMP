package com.monicapass.kmp.ui

import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.platform.DesktopMainWindowRestorer
import com.monicapass.kmp.platform.DesktopMonicaIcon
import com.monicapass.kmp.platform.DesktopSensitiveClipboard
import com.monicapass.kmp.platform.DesktopWorkspaceInstance
import com.monicapass.kmp.platform.configureDesktopRenderingDefaults
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.vault.*
import java.awt.datatransfer.Clipboard
import java.awt.Component
import java.io.File
import javax.swing.JFileChooser
import javax.swing.JPanel
import kotlinx.coroutines.*

/** Explicit synthetic-only walkthrough host. No user vault, OS clipboard or platform credentials. */
object UserExperienceNativeProbe {
    @JvmStatic fun main(args: Array<String>) {
        require(args.size == 1)
        val directory = File(args.single()).canonicalFile
        require(directory.name == "walkthrough-fixture" && directory.parentFile.isDirectory)
        val instance = DesktopWorkspaceInstance.acquire(directory)
        if (instance == null) {
            check(DesktopWorkspaceInstance.requestShow(directory, timeoutMillis = 15_000))
            return
        }
        instance.use {
            configureDesktopRenderingDefaults()
            runPreview(directory)
        }
    }

    private fun runPreview(directory: File) {
        val service = SecureVaultService(JvmFileVaultStorage(File(directory, "vault.mkv")), JvmVaultCrypto(),
            JvmFileAttachmentBlobStorage(File(directory, "attachments")), workerContext = Dispatchers.IO)
        // A shared preview must never offer to import a real vault or key file.
        val files = DesktopExchangeFileGateway(JPanel()) {
            object : JFileChooser() {
                override fun showDialog(parent: Component?, approveButtonText: String?) = CANCEL_OPTION
            }
        }
        val mdbx = DesktopMdbxWorkspaceGateway(files, DesktopMdbxJournalAccess(service))
        runBlocking {
            if (!service.hasVault()) {
                check(service.create(PASSWORD) is VaultCreateResult.Success)
                service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 3, quickSetupCompleted = true,
                    language = "zh", screenshotProtectionEnabled = false,
                    destinationOrder = listOf("PASSWORDS", "AUTHENTICATOR", "PASSKEY", "NOTES", "GENERATOR", "SEND", "WALLET")))
                service.saveEntry(VaultEntry("walkthrough-mail", "体验测试邮箱", "demo@example.invalid", "Synthetic-Only-42!",
                    website = "https://example.invalid", notes = "仅用于界面体验的合成记录"), System.currentTimeMillis())
                val saved = SavedMdbxConnection(File(directory, "体验测试.mdbx").path, "体验测试.mdbx")
                val native = mdbx.session(saved.location)
                try {
                    var revision = native.open(PASSWORD, null, create = true, glitter = false)
                    var result = native.write(revision, MdbxChange.Folder(title = "工作账号"))
                    result.operation?.let { native.acknowledgeOperation(it) }
                    val folders = native.folders()
                    revision = folders.revision
                    result = native.write(revision, MdbxChange.Entry(folder = folders.items.single().id, type = "login",
                        title = "原生邮箱", payload = MdbxLoginPayload.encode(null,
                            MdbxLoginDraft("原生邮箱", "native@example.invalid", "  Native-Synthetic-42!  ", "https://example.invalid", "合成 MDBX 记录"))))
                    result.operation?.let { native.acknowledgeOperation(it) }
                    val old = service.getProviderConnections()
                    service.saveProviderConnections(old.copy(localMdbx = listOf(saved)), service.sessionGeneration, old)
                } finally { native.lock() }
                service.lock()
            }
        }
        val clipboard = DesktopSensitiveClipboard(Clipboard("monica-user-experience-synthetic"))
        application(exitProcessOnExit = false) {
            val windowState = rememberWindowState(width = 1180.dp, height = 800.dp)
            var state by remember { mutableStateOf<VaultAppState?>(null) }
            fun enterPreview() {
                state?.takeIf { it.isInitialized && !it.initializationFailed && !it.isUnlocked }?.unlock(PASSWORD)
            }
            Window(onCloseRequest = { state?.requestDesktopClose(::exitApplication) ?: exitApplication() },
                title = "Monica KMP · 体验测试（合成数据）",
                state = windowState) {
                DisposableEffect(window) {
                    window.iconImages = DesktopMonicaIcon.sizes
                    val restorer = DesktopMainWindowRestorer(window, protectWindow = {}) {
                        windowState.isMinimized = false
                        enterPreview()
                        println("Remote preview activation received.")
                    }
                    val listener = DesktopWorkspaceInstance.listenForShow(directory, restorer::restore)
                    onDispose { listener.close(); restorer.close() }
                }
                App(service, files, UnavailableRemoteTransportFactory, System::currentTimeMillis,
                    sensitiveClipboard = clipboard, desktopWorkspaceEnabled = true,
                    localKeePassGateway = remember { DesktopLocalKeePassGateway(files) }, mdbxGateway = mdbx,
                    onStateReady = { state = it })
                LaunchedEffect(state?.isInitialized) { enterPreview() }
                LaunchedEffect(state?.isUnlocked) {
                    if (state?.isUnlocked == true) println("Synthetic preview ready.")
                }
            }
        }
        clipboard.close()
        service.close()
    }

    private const val PASSWORD = "Walkthrough-Synthetic-Only-2026!"
}
