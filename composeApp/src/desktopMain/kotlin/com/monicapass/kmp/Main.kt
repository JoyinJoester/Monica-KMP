package com.monicapass.kmp

import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.ai_waiting
import monica_kmp.composeapp.generated.resources.desktop_ai_connections
import org.jetbrains.compose.resources.stringResource
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.monicapass.kmp.vault.JvmFileVaultStorage
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.JvmFileAttachmentBlobStorage
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.platform.DesktopAppLifecycleLock
import com.monicapass.kmp.platform.DesktopAppFocusObserver
import com.monicapass.kmp.platform.DesktopSensitiveClipboard
import com.monicapass.kmp.platform.revokeSessionResource
import com.monicapass.kmp.platform.DesktopExternalAttachmentGateway
import com.monicapass.kmp.platform.desktopSecureSecretStore
import com.monicapass.kmp.platform.desktopAppDirectory
import com.monicapass.kmp.platform.WindowsHelloAuthenticator
import com.monicapass.kmp.platform.JvmSshKeyGenerator
import com.monicapass.kmp.platform.NativeMessagingOrigins
import com.monicapass.kmp.platform.setPlatformScreenCaptureProtection
import com.monicapass.kmp.platform.DesktopLaunchRequest
import com.monicapass.kmp.platform.encodeDesktopWindowsDiagnostics
import com.monicapass.kmp.platform.runDesktopWindowsDiagnostics
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.platform.JvmUpdateDelivery
import com.monicapass.kmp.platform.DesktopWorkspaceInstance
import com.monicapass.kmp.platform.DesktopShowGate
import com.monicapass.kmp.platform.acquireDesktopWorkspace
import com.monicapass.kmp.platform.handOffLockedTray
import com.monicapass.kmp.platform.packagedWindowsTray
import com.monicapass.kmp.platform.DesktopWorkspacePreferences
import com.monicapass.kmp.platform.DesktopWindowPreferencesObserver
import com.monicapass.kmp.platform.desktopUsableScreens
import com.monicapass.kmp.presentation.VaultAppState
import androidx.compose.ui.window.WindowPlacement
import javax.swing.JOptionPane
import com.monicapass.kmp.platform.DesktopGlobalFillController
import com.monicapass.kmp.platform.ObserveDesktopGlobalFillSession
import com.monicapass.kmp.exchange.DesktopFileDropTarget
import com.monicapass.kmp.exchange.readDesktopDroppedFile
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.platform.DesktopMonicaIcon
import com.monicapass.kmp.platform.applyDesktopWindowAppearance
import com.monicapass.kmp.platform.configureDesktopRenderingDefaults

fun main(args: Array<String>) {
    configureDesktopRenderingDefaults()
    val browserOrigin = args.firstOrNull { it.startsWith("chrome-extension://") }
    if (browserOrigin != null) {
        kotlin.system.exitProcess(com.monicapass.kmp.browser.BrowserNativeHost(com.monicapass.kmp.browser.KmpBrowserExtensionIdentity.allowedOrigins)
            .run(System.`in`, System.out, browserOrigin))
    }
    if ("--diagnose-windows" in args) {
        println(encodeDesktopWindowsDiagnostics(runDesktopWindowsDiagnostics()))
        return
    }
    val nativeOrigin = args.firstOrNull(NativeMessagingOrigins.ALLOWED::contains)
    if ("--native-messaging" in args || nativeOrigin != null) {
        System.err.println("Browser native messaging is not supported in this local-only Monica KMP build.")
        kotlin.system.exitProcess(2)
    }
    val directory = defaultAppDirectory()
    val launchRequest = DesktopLaunchRequest.parse(args)
    val instance = runCatching { acquireDesktopWorkspace(directory, launchRequest == DesktopLaunchRequest.Startup) }.getOrElse {
        JOptionPane.showMessageDialog(null, "Monica could not open its application directory.", "Monica KMP", JOptionPane.ERROR_MESSAGE)
        return
    }
    if (instance == null) {
        if (launchRequest == DesktopLaunchRequest.Startup) return
        if (DesktopWorkspaceInstance.requestShow(directory)) return
        JOptionPane.showMessageDialog(null,
            if (java.util.Locale.getDefault().language == "zh") "此保险库已有 Monica 窗口在使用。请返回已有窗口。" else "This vault is already open in another Monica window. Return to that window.",
            "Monica KMP", JOptionPane.INFORMATION_MESSAGE)
        return
    }
    instance.use {
        DesktopWorkspacePreferences(File(directory, "desktop-ui.properties")).use { preferences ->
            runDesktopApplication(launchRequest, preferences)
        }
    }
}

private fun runDesktopApplication(launchRequest: DesktopLaunchRequest, preferences: DesktopWorkspacePreferences) = application {
    val initialDestination = when (launchRequest) {
        is DesktopLaunchRequest.OpenProtocol -> if (launchRequest.uri.startsWith("monica-kmp://settings", ignoreCase = true)) {
            VaultDestination.SETTINGS
        } else {
            VaultDestination.PASSWORDS
        }
        DesktopLaunchRequest.Normal, DesktopLaunchRequest.Startup -> VaultDestination.PASSWORDS
    }
    val vaultService = remember {
        SecureVaultService(
            storage = JvmFileVaultStorage(defaultVaultFile()),
            crypto = JvmVaultCrypto(),
            attachmentStorage = JvmFileAttachmentBlobStorage(defaultAttachmentDirectory()),
            workerContext = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1),
        )
    }
    val externalAttachmentGateway = remember { DesktopExternalAttachmentGateway(File(defaultAppDirectory(), "cache")) }
    val remoteTransportFactory = UnavailableRemoteTransportFactory
    val restoredBounds = remember { preferences.windowBounds(desktopUsableScreens()) }
    val initialAppearance = remember { preferences.appearance() }
    var appState by remember { mutableStateOf<VaultAppState?>(null) }
    var mainVisible by remember { mutableStateOf(true) }
    var globalController by remember { mutableStateOf<DesktopGlobalFillController?>(null) }
    val showGate = remember { DesktopShowGate() }
    val windowState = rememberWindowState(
        position = restoredBounds?.let { WindowPosition(it.x.dp, it.y.dp) } ?: WindowPosition(Alignment.Center),
        width = restoredBounds?.width?.dp ?: 1180.dp,
        height = restoredBounds?.height?.dp ?: 760.dp,
        placement = if (restoredBounds?.maximized == true) WindowPlacement.Maximized else WindowPlacement.Floating,
    )
    val unlocked = appState?.isUnlocked == true
    val hidden = !mainVisible || windowState.isMinimized
    var openedSinceTrim by remember { mutableStateOf(false) }
    LaunchedEffect(hidden, unlocked) {
        if (unlocked) openedSinceTrim = true
        // A visible lock also releases the vault. Debounce rapid unlocks and window switches.
        if (hidden || (!unlocked && openedSinceTrim)) {
            delay(3_000)
            withContext(Dispatchers.Default) { System.gc() }
            if (!unlocked) openedSinceTrim = false
        }
    }
    if (!mainVisible) {
        LaunchedEffect(appState, appState?.desktopSessionVersion, appState?.isInitialized, appState?.isBusy) {
            val state = appState ?: return@LaunchedEffect
            val launcher = packagedWindowsTray() ?: return@LaunchedEffect
            val generation = vaultService.sessionGeneration
            fun idle() = !mainVisible && appState === state && state.isInitialized && !state.isBusy &&
                !state.isUnlocked && !vaultService.isUnlocked && vaultService.sessionGeneration == generation
            if (!idle()) return@LaunchedEffect
            delay(30_000)
            if (!idle() || !vaultService.isLockCleanupComplete()) return@LaunchedEffect
            val settings = globalController?.lockedTraySettings() ?: return@LaunchedEffect
            handOffLockedTray(launcher, defaultAppDirectory(), settings, showGate,
                stillIdle = { idle() && globalController?.lockedTraySettings() == settings },
                exit = ::exitApplication)
        }
    }
    Window(
        onCloseRequest = {
            val close = { if (globalController?.isTrayAvailable == true) mainVisible = false else exitApplication() }
            appState?.requestDesktopClose(close) ?: close()
        },
        title = "Monica KMP",
        state = windowState,
        visible = mainVisible,
    ) {
        val mainRestorer = remember(window) {
            com.monicapass.kmp.platform.DesktopMainWindowRestorer(window,
                protectWindow = {
                    setPlatformScreenCaptureProtection(window,
                        appState?.let { !it.isUnlocked || it.screenshotProtectionEnabled } ?: true)
                },
                onShowRequested = { mainVisible = true; windowState.isMinimized = false })
        }
        DisposableEffect(mainRestorer) {
            val listener = runCatching { DesktopWorkspaceInstance.listenForShow(defaultAppDirectory(), showGate, mainRestorer::restore) }.getOrNull()
            onDispose { listener?.close(); mainRestorer.close() }
        }
        DisposableEffect(window) {
            window.iconImages = DesktopMonicaIcon.sizes
            onDispose { }
        }
        fun openMain() {
            mainRestorer.restore()
        }
        val fileGateway = remember(window) { DesktopExchangeFileGateway(window, preferences) }
        val extensions = remember(fileGateway) {
            com.monicapass.kmp.extensions.DesktopExtensions(defaultAppDirectory(), fileGateway)
        }
        val fillController = remember(window, extensions) {
            DesktopGlobalFillController(window, preferences, defaultAppDirectory(), { appState },
                onOpenMain = ::openMain, extensions = extensions,
                onExit = { openMain(); appState?.requestDesktopClose(::exitApplication) ?: exitApplication() })
        }
        val loginBridge = remember(window) {
            com.monicapass.kmp.platform.DesktopLoginBridge(File(defaultAppDirectory(),"cli-sessions"), { appState }, ::openMain, preferences,
                com.monicapass.kmp.platform.DesktopCredentialGateway.executable()?.let { com.monicapass.kmp.platform.AgentClientSetup(it) })
        }
        val proxy = remember(window) { com.monicapass.kmp.platform.DesktopCredentialGateway.executable()?.let {
            com.monicapass.kmp.platform.DesktopProxyManager(it, File(defaultAppDirectory(), "cli-proxy")) { appState?.isUnlocked == true }
        } }
        val commandOwner = remember(window) {
            com.monicapass.kmp.platform.DesktopCommandOwner(File(defaultAppDirectory(),"cli-runtime")) { appState }
        }
        val clientAccess = remember(window) { com.monicapass.kmp.platform.DesktopCredentialGateway.executable()?.let {
            com.monicapass.kmp.platform.DesktopClientAccess(it,File(defaultAppDirectory(),"client-access"),{appState},commandOwner)
        } }
        DisposableEffect(clientAccess) { onDispose { clientAccess?.close() } }
        DisposableEffect(commandOwner) { onDispose { commandOwner.close(); clientAccess?.close() } }
        androidx.compose.runtime.LaunchedEffect(appState?.isUnlocked, appState?.desktopSessionVersion) {
            clientAccess?.close()
            commandOwner.close()
            loginBridge.agents.close()
            if (appState?.isUnlocked == true) {
                runCatching { commandOwner.start() }
                loginBridge.agents.restore()
            }
        }
        DisposableEffect(proxy) { onDispose { proxy?.invalidate() } }
        DisposableEffect(loginBridge) { onDispose { loginBridge.close() } }
        androidx.compose.runtime.LaunchedEffect(loginBridge.agents.enabled) {
            while (loginBridge.agents.enabled) {
                loginBridge.agents.prune()
                kotlinx.coroutines.delay(1000)
            }
        }
        androidx.compose.runtime.LaunchedEffect(loginBridge.grant) {
            val grant = loginBridge.grant ?: return@LaunchedEffect
            while (grant.live() && grant.source.sameSession()) kotlinx.coroutines.delay(1_000)
            if (loginBridge.grant === grant) loginBridge.revokeManual()
        }
        val browserController = remember(window) {
            com.monicapass.kmp.browser.DesktopBrowserCredentials(window, vaultService, { appState }, ::openMain,
                handoff = loginBridge.agents.browser)
        }
        DisposableEffect(browserController) {
            browserController?.start()
            onDispose { browserController?.close() }
        }
        DisposableEffect(fillController) {
            globalController = fillController
            fillController.start()
            onDispose { fillController.close(); globalController = null }
        }
        ObserveDesktopGlobalFillSession(appState, fillController::updateSession)
        val lifecycleLock = remember(window) { DesktopAppLifecycleLock(window) }
        val sensitiveClipboard = remember(window) { DesktopSensitiveClipboard() }
        var privacyShieldVisible by remember(window) { mutableStateOf(!window.isFocused) }
        DisposableEffect(window) {
            val observer = DesktopAppFocusObserver(window) { focused ->
                privacyShieldVisible = !focused
                if (!focused) {
                    fillController.revokeQuickSearch()
                    fillController.rememberExternalTarget()
                }
            }
            observer.attach()
            onDispose { observer.close() }
        }
        DisposableEffect(window, preferences) {
            val observer = DesktopWindowPreferencesObserver(window, preferences, restoredBounds)
            observer.attach()
            onDispose { observer.close() }
        }
        DisposableEffect(window) {
            val drop = DesktopFileDropTarget(window.contentPane,
                canAccept = { !privacyShieldVisible && !windowState.isMinimized && appState?.canReceiveDesktopDrop == true },
                onFiles = { files ->
                    val file = files.single()
                    appState?.receiveDesktopDrop(file.name) {
                        readDesktopDroppedFile(file, listOf(ExchangeFileType("CSV", listOf("csv")), ExchangeFileType("JSON", listOf("json")))).bytes
                    } == true
                })
            drop.attach()
            onDispose { drop.close() }
        }
        val helloAuthenticator = remember(window) {
            if (com.sun.jna.Platform.isWindows()) WindowsHelloAuthenticator(ownerWindow = {
                if (window.isDisplayable) com.sun.jna.Native.getWindowID(window) else null
            }) else com.monicapass.kmp.platform.UnavailableBiometricAuthenticator
        }
        DisposableEffect(helloAuthenticator) { onDispose { (helloAuthenticator as? AutoCloseable)?.close() } }
        androidx.compose.runtime.CompositionLocalProvider(com.monicapass.kmp.ui.desktop.LocalDesktopToolOwner provides window,
            com.monicapass.kmp.ui.LocalExtensions provides extensions,
            com.monicapass.kmp.ui.password.LocalApiKeyLauncher provides { uri -> com.monicapass.kmp.platform.launchApiKeyImport(uri) },
            com.monicapass.kmp.ui.settings.LocalPointerMenuController provides fillController,
            com.monicapass.kmp.platform.LocalProxyManager provides proxy,
            com.monicapass.kmp.platform.LocalCommandOwner provides commandOwner,
            com.monicapass.kmp.platform.LocalClientAccess provides clientAccess,
            com.monicapass.kmp.platform.LocalLoginBridge provides loginBridge,
            com.monicapass.kmp.ui.settings.LocalRegisteredFillShortcut provides fillController.registeredShortcut) {
        val shield = privacyShieldVisible || windowState.isMinimized || !mainVisible
        App(
            vaultService,
            fileGateway,
            remoteTransportFactory,
            nowEpochMillis = System::currentTimeMillis,
            lifecycleLock = lifecycleLock,
            qrScanner = remember(fileGateway) { com.monicapass.kmp.platform.DesktopQrScanner(fileGateway) },
            biometricAuthenticator = helloAuthenticator,
            secureSecretStore = remember { desktopSecureSecretStore() },
            sensitiveClipboard = sensitiveClipboard,
            externalAttachmentGateway = externalAttachmentGateway,
            localKeePassGateway = remember(fileGateway) { com.monicapass.kmp.providers.DesktopLocalKeePassGateway(fileGateway) },
            mdbxGateway = remember(fileGateway, vaultService) { com.monicapass.kmp.providers.DesktopMdbxWorkspaceGateway(fileGateway,
                com.monicapass.kmp.providers.DesktopMdbxJournalAccess(vaultService)) },
            cloudGateway = remember(vaultService) { com.monicapass.kmp.providers.cloud.DesktopCloudGateway.fromEnvironment(vaultService) },
            backupPayloadStore = remember { com.monicapass.kmp.providers.JvmBackupPayloadStore(File(defaultAppDirectory(), "pending-backups")) },
            folderBackupGateway = remember(fileGateway) {
                com.monicapass.kmp.providers.backup.DesktopFolderBackupGateway(defaultAppDirectory(), fileGateway::chooseFolder)
            },
            bitwardenVaultService = remember { com.monicapass.kmp.providers.bitwarden.JvmBitwardenVaultService() },
            steamAccountSecurityService = remember { com.monicapass.kmp.steam.JvmSteamAccountSecurityService() },
            steamCommunityService = remember { com.monicapass.kmp.steam.JvmSteamCommunityService() },
            steamAuthenticationService = remember { com.monicapass.kmp.steam.JvmSteamAuthenticationService() },
            bitwardenSendService = remember { com.monicapass.kmp.send.JvmBitwardenSendService() },
            sendReceiverFactory = remember(fileGateway) {
                com.monicapass.kmp.send.receiver.DesktopSendReceiverFactory(fileGateway, File(defaultAppDirectory(), "send-receiver-staging"))
            },
            desktopSearchHost = { fillController.QuickSearchHost(it) },
            desktopRequestHost = {
                com.monicapass.kmp.ui.settings.AgentRequestHost(loginBridge)
                loginBridge.agents.pending?.let { prompt ->
                    val message = stringResource(Res.string.desktop_ai_connections) + " · " + stringResource(Res.string.ai_waiting)
                    LaunchedEffect(prompt) {
                        kotlinx.coroutines.delay(600)
                        if (!window.isFocused && loginBridge.agents.pending === prompt) fillController.notifyAgentApproval(message)
                    }
                }
            },
            privacyShieldVisible = shield,
            appResumed = !shield,
            sshKeyGenerator = remember { JvmSshKeyGenerator() },
            initialDestination = initialDestination,
            screenCaptureProtection = { enabled ->
                setPlatformScreenCaptureProtection(window, enabled)
            },
            updateDelivery = remember { JvmUpdateDelivery() },
            desktopWorkspaceEnabled = true,
            initialAppearance = initialAppearance,
            onAppearanceChanged = preferences::rememberAppearance,
            onThemeSurfaceChanged = { surface, text, dark -> applyDesktopWindowAppearance(window, surface, text, dark) },
            onStateReady = {
                appState?.desktopSessionInvalidation = null
                appState = it
                it?.desktopSessionInvalidation = {
                    revokeSessionResource { com.monicapass.kmp.platform.WindowsPickerSession.cancel(window) }
                    revokeSessionResource { externalAttachmentGateway.updateSession(unlocked = false, resumed = false) }
                    revokeSessionResource { fillController.updateSession(false, Long.MIN_VALUE) }
                    revokeSessionResource { fillController.revokeQuickSearch() }
                    revokeSessionResource { browserController.revokeSession() }
                    revokeSessionResource { loginBridge.close() }
                    revokeSessionResource { proxy?.invalidate() }
                    revokeSessionResource { commandOwner.close() }
                    revokeSessionResource { clientAccess?.close() }
                }
            },
        )
        }
    }
}

private fun defaultVaultFile(): File {
    return File(defaultAppDirectory(), "vault.mkv")
}

private fun defaultAttachmentDirectory(): File = File(defaultAppDirectory(), "attachments")

private fun defaultAppDirectory(): File {
    return desktopAppDirectory()
}
