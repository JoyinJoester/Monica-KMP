package com.monicapass.kmp

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import monica_kmp.composeapp.generated.resources.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultAppearance
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.exchange.ExchangeFileGateway
import com.monicapass.kmp.sync.RemoteTransportFactory
import com.monicapass.kmp.platform.AppLifecycleLock
import com.monicapass.kmp.platform.NoOpAppLifecycleLock
import com.monicapass.kmp.platform.BiometricAuthenticator
import com.monicapass.kmp.platform.SecureSecretStore
import com.monicapass.kmp.platform.UnavailableBiometricAuthenticator
import com.monicapass.kmp.platform.UnavailableSecureSecretStore
import com.monicapass.kmp.platform.ShareInbox
import com.monicapass.kmp.platform.NoOpSensitiveClipboard
import com.monicapass.kmp.platform.SensitiveClipboard
import com.monicapass.kmp.platform.ConfiguredSensitiveClipboard
import com.monicapass.kmp.platform.QrScanner
import com.monicapass.kmp.platform.UnavailableQrScanner
import com.monicapass.kmp.platform.PhotoCaptureGateway
import com.monicapass.kmp.platform.ExternalAttachmentGateway
import com.monicapass.kmp.platform.UnavailableExternalAttachmentGateway
import com.monicapass.kmp.ui.platform.LocalExternalAttachmentGateway
import com.monicapass.kmp.platform.UnavailablePhotoCaptureGateway
import com.monicapass.kmp.platform.PresentationDiscovery
import com.monicapass.kmp.platform.UnavailablePresentationDiscovery
import com.monicapass.kmp.platform.ScheduledBackupController
import com.monicapass.kmp.platform.UnavailableScheduledBackupController
import com.monicapass.kmp.platform.SshKeyGenerator
import com.monicapass.kmp.platform.UnavailableSshKeyGenerator
import com.monicapass.kmp.platform.BrowserBridgeCapability
import com.monicapass.kmp.platform.UpdateDelivery
import com.monicapass.kmp.platform.UnavailableUpdateDelivery
import kotlinx.coroutines.flow.collect
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.ui.screens.VaultAccessScreen
import com.monicapass.kmp.ui.screens.VaultStartupErrorScreen
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.steam.SteamCommunityService
import com.monicapass.kmp.steam.SteamAuthenticationService
import com.monicapass.kmp.steam.UnavailableSteamCommunityService
import com.monicapass.kmp.steam.UnavailableSteamAuthenticationService
import com.monicapass.kmp.send.BitwardenSendService
import com.monicapass.kmp.send.UnavailableBitwardenSendService

@Composable
fun App(
    vaultService: SecureVaultService,
    fileGateway: ExchangeFileGateway,
    remoteTransportFactory: RemoteTransportFactory,
    nowEpochMillis: () -> Long,
    lifecycleLock: AppLifecycleLock = NoOpAppLifecycleLock,
    biometricAuthenticator: BiometricAuthenticator = UnavailableBiometricAuthenticator,
    secureSecretStore: SecureSecretStore = UnavailableSecureSecretStore,
    shareInbox: ShareInbox? = null,
    sensitiveClipboard: SensitiveClipboard = NoOpSensitiveClipboard,
    privacyShieldVisible: Boolean = false,
    retainMdbxSelectionOnPause: Boolean = false,
    appResumed: Boolean = true,
    qrScanner: QrScanner = UnavailableQrScanner,
    photoCaptureGateway: PhotoCaptureGateway = UnavailablePhotoCaptureGateway,
    externalAttachmentGateway: ExternalAttachmentGateway = UnavailableExternalAttachmentGateway,
    presentationDiscovery: PresentationDiscovery = UnavailablePresentationDiscovery,
    scheduledBackupController: ScheduledBackupController = UnavailableScheduledBackupController,
    sshKeyGenerator: SshKeyGenerator = UnavailableSshKeyGenerator,
    browserBridgeCapability: BrowserBridgeCapability = BrowserBridgeCapability(),
    steamCommunityService: SteamCommunityService = UnavailableSteamCommunityService,
    steamAuthenticationService: SteamAuthenticationService = UnavailableSteamAuthenticationService,
    steamAccountSecurityService: com.monicapass.kmp.steam.SteamAccountSecurityService = com.monicapass.kmp.steam.UnavailableSteamAccountSecurityService,
    bitwardenSendService: BitwardenSendService = UnavailableBitwardenSendService,
    sendReceiverFactory: com.monicapass.kmp.send.receiver.SendReceiverFactory = com.monicapass.kmp.send.receiver.UnavailableSendReceiverFactory,
    updateDelivery: UpdateDelivery = UnavailableUpdateDelivery,
    initialDestination: VaultDestination = VaultDestination.PASSWORDS,
    screenCaptureProtection: (Boolean) -> Unit = {},
    desktopWorkspaceEnabled: Boolean = false,
    onStateReady: (VaultAppState?) -> Unit = {},
    initialAppearance: VaultAppearance = VaultAppearance(),
    onAppearanceChanged: (VaultAppearance) -> Unit = {},
    onThemeSurfaceChanged: (surfaceArgb: Int, textArgb: Int, dark: Boolean) -> Unit = { _, _, _ -> },
    localKeePassGateway: com.monicapass.kmp.providers.LocalKeePassGateway = com.monicapass.kmp.providers.UnavailableLocalKeePassGateway,
    backupPayloadStore: com.monicapass.kmp.providers.backup.BackupPayloadStore = com.monicapass.kmp.providers.backup.UnavailableBackupPayloadStore,
    bitwardenVaultService: com.monicapass.kmp.providers.bitwarden.BitwardenVaultService = com.monicapass.kmp.providers.bitwarden.UnavailableBitwardenVaultService,
    mdbxGateway: com.monicapass.kmp.providers.mdbx.MdbxWorkspaceGateway = com.monicapass.kmp.providers.mdbx.UnavailableMdbxWorkspaceGateway,
    cloudGateway: com.monicapass.kmp.providers.cloud.CloudGateway = com.monicapass.kmp.providers.cloud.UnavailableCloudGateway,
    desktopRequestHost: @Composable () -> Unit = {},
    desktopSearchHost: @Composable (VaultAppState) -> Unit = {},
    folderBackupGateway: com.monicapass.kmp.providers.backup.FolderBackupGateway = com.monicapass.kmp.providers.backup.NoFolderBackupGateway,
) {
    val scope = rememberCoroutineScope()
    val clipboard = androidx.compose.runtime.rememberUpdatedState(sensitiveClipboard)
    val state = remember(vaultService, scope) {
        VaultAppState(
            vault = vaultService,
            clearSensitiveClipboard = { clipboard.value.clearOwned() },
            scope = scope,
            startupProbeContext = kotlinx.coroutines.Dispatchers.Default,
            nowEpochMillis = nowEpochMillis,
            fileGateway = fileGateway,
            remoteTransportFactory = remoteTransportFactory,
            biometricAuthenticator = biometricAuthenticator,
            secureSecretStore = secureSecretStore,
            qrScanner = qrScanner,
            photoCaptureGateway = photoCaptureGateway,
            presentationDiscovery = presentationDiscovery,
            scheduledBackupController = scheduledBackupController,
            sshKeyGenerator = sshKeyGenerator,
            browserBridgeCapability = browserBridgeCapability,
            steamCommunityService = steamCommunityService,
            steamAuthenticationService = steamAuthenticationService,
            steamAccountSecurityService = steamAccountSecurityService,
            bitwardenSendService = bitwardenSendService,
            sendReceiverFactory = sendReceiverFactory,
            updateDelivery = updateDelivery,
            navigationPolicy = if (desktopWorkspaceEnabled) com.monicapass.kmp.presentation.DesktopNavigationPolicy else com.monicapass.kmp.presentation.LocalNavigationPolicy,
            initialAppearance = initialAppearance,
            localKeePassGateway = localKeePassGateway,
            backupPayloadStore = backupPayloadStore,
            folderBackupGateway = folderBackupGateway,
            bitwardenVaultService = bitwardenVaultService,
            mdbxGateway = mdbxGateway,
            cloudGateway = cloudGateway,
        )
    }
    val session = state.desktopSessionVersion
    val configuredClipboard = remember(sensitiveClipboard, state, session) {
        ConfiguredSensitiveClipboard(sensitiveClipboard, sessionCurrent = {
            state.isUnlocked && vaultService.isUnlocked && session == state.desktopSessionVersion
        }) { state.clipboardClearSeconds * 1_000L }
    }
    if (state.isUnlocked && state.steamForeground && appResumed &&
        !privacyShieldVisible && !state.nearbyDialogOpen) {
        LaunchedEffect(state, session) {
            com.monicapass.kmp.nearby.nearbySync()?.let { state.automaticNearby(it) }
        }
    }
    state.desktopWorkspace.enabled = desktopWorkspaceEnabled
    state.desktopWorkspace.suspending = desktopWorkspaceEnabled && privacyShieldVisible && state.isUnlocked
    LaunchedEffect(state.isUnlocked, state.desktopSessionVersion, appResumed, privacyShieldVisible) {
        if (state.isUnlocked && (desktopWorkspaceEnabled || appResumed) &&
            (state.providers.automaticBackups.available || state.providers.folderBackups.available)) {
            while (true) {
                state.providers.automaticBackups.tick()
                if (!privacyShieldVisible && appResumed) state.providers.folderBackups.tick()
                kotlinx.coroutines.delay(30_000)
            }
        }
    }
    DisposableEffect(state) {
        onStateReady(state)
        onDispose { state.providers.lock(); state.desktopSecurityTool.close(); state.desktopWorkspace.clear(); onStateReady(null) }
    }
    SideEffect { externalAttachmentGateway.updateSession(state.isUnlocked && vaultService.isUnlocked, appResumed && !privacyShieldVisible) }
    SideEffect { state.updateSendForeground(appResumed && !privacyShieldVisible); state.updateSteamForeground(appResumed && !privacyShieldVisible) }
    SideEffect { state.providers.mdbx.updateForeground(appResumed && !privacyShieldVisible,
        retainOwnedSelection = retainMdbxSelectionOnPause && !privacyShieldVisible) }
    SideEffect { state.providers.cloud.updateFocused(appResumed && !privacyShieldVisible) }
    DisposableEffect(externalAttachmentGateway) {
        onDispose { externalAttachmentGateway.close() }
    }

    LaunchedEffect(state) {
        state.initialize()
        state.selectDestination(initialDestination)
    }
    LaunchedEffect(state.autoLockSeconds, state.isUnlocked) {
        lifecycleLock.updateGracePeriodMillis(state.autoLockSeconds * 1_000L)
    }
    LaunchedEffect(state.screenshotProtectionEnabled, state.isUnlocked) {
        screenCaptureProtection(!state.isUnlocked || state.screenshotProtectionEnabled)
    }
    LaunchedEffect(state, shareInbox) {
        shareInbox?.inputs?.collect(state::receiveShareInput)
    }
    DisposableEffect(sensitiveClipboard) {
        onDispose { sensitiveClipboard.close() }
    }
    // A system lock can arrive while the user is still entering a password or recovery answers.
    val authenticationRevision = remember(state) { mutableLongStateOf(0L) }
    DisposableEffect(vaultService) {
        lifecycleLock.attach {
            // Windows can notify both sleep and session loss for one transition.
            if (desktopWorkspaceEnabled) authenticationRevision.longValue++
            if (state.isUnlocked || state.isBusy || vaultService.isUnlocked) state.lock()
        }
        onDispose {
            lifecycleLock.detach()
            vaultService.close()
        }
    }

    val baseDensity = androidx.compose.ui.platform.LocalDensity.current
    val appDensity = remember(baseDensity, state.interfaceScalePercent) {
        androidx.compose.ui.unit.Density(baseDensity.density * state.interfaceScalePercent / 100f, baseDensity.fontScale)
    }
    CompositionLocalProvider(
        com.monicapass.kmp.ui.desktop.LocalDesktopMotionEnabled provides !state.reduceAnimations,
        LocalSensitiveClipboard provides configuredClipboard,
        LocalExternalAttachmentGateway provides externalAttachmentGateway,
        com.monicapass.kmp.ui.platform.LocalAppResumed provides (appResumed && !privacyShieldVisible),
        com.monicapass.kmp.ui.platform.LocalRetainMdbxSelection provides (retainMdbxSelectionOnPause && !privacyShieldVisible),
        androidx.compose.ui.platform.LocalDensity provides appDensity,
        com.monicapass.kmp.ui.platform.LocalDesktopWorkspace provides
            state.desktopWorkspace.takeIf { desktopWorkspaceEnabled },
    ) {
        MonicaResourceProvider(state.language) {
            // Read in composition so palette-only changes also refresh the next cold start.
            val appearance = state.appearance
            if (state.isUnlocked) {
                LaunchedEffect(appearance) { onAppearanceChanged(appearance) }
            }
            MonicaTheme(appearance.themeMode, appearance.colorScheme, appearance.customColorSeeds,
                appearance.oledPureBlackEnabled, reduceAnimations = state.reduceAnimations) {
                val colors = androidx.compose.material3.MaterialTheme.colorScheme
                SideEffect {
                    onThemeSurfaceChanged(colors.surface.toArgb(), colors.onSurface.toArgb(), colors.surface.luminance() < 0.5f)
                }
                if (desktopWorkspaceEnabled && state.isUnlocked && !privacyShieldVisible) desktopRequestHost()
                if (desktopWorkspaceEnabled) com.monicapass.kmp.ui.settings.DesktopSecurityToolHost(state, appResumed && !privacyShieldVisible)
                com.monicapass.kmp.ui.desktop.DesktopCommandHost(enabled = state.isUnlocked && appResumed && !privacyShieldVisible) {
                com.monicapass.kmp.ui.desktop.RegisterDesktopCommand(com.monicapass.kmp.ui.desktop.DesktopCommand.LOCK, state.isUnlocked) { state.lock() }
                com.monicapass.kmp.ui.desktop.DesktopShortcutHelpHost(enabled = state.isUnlocked && appResumed && !privacyShieldVisible) {
                com.monicapass.kmp.ui.ModalWorkspace { backdrop ->
                if (desktopWorkspaceEnabled && state.isUnlocked && appResumed && !privacyShieldVisible) desktopSearchHost(state)
                Surface(modifier = Modifier.fillMaxSize().then(backdrop)) {
                    when {
                        privacyShieldVisible && state.isUnlocked -> Box(Modifier.fillMaxSize())
                        !state.isInitialized -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                com.monicapass.kmp.ui.components.MonicaLoadingIndicator()
                            }
                        }
                        state.initializationFailed -> VaultStartupErrorScreen(state::initialize)
                        state.isUnlocked && state.isQuickSetupVisible -> com.monicapass.kmp.ui.settings.PlatformQuickSetup(state)
                        state.isUnlocked -> com.monicapass.kmp.ui.desktop.DesktopWorkspaceStatusHost(state) {
                            if (state.providers.visible && !state.settingsConnectionsOpen) {
                                com.monicapass.kmp.ui.providers.ProviderWorkspaceScreen(state)
                            } else PasswordVaultScreen(state)
                        }
                        else -> key(session, authenticationRevision.longValue) {
                            com.monicapass.kmp.ui.screens.VaultAuthenticationFlow(state)
                        }
                    }
                }
                }
                if (desktopWorkspaceEnabled && state.isUnlocked && !privacyShieldVisible && state.desktopWorkspace.leaveConfirmationVisible) {
                    com.monicapass.kmp.ui.platform.DesktopLeaveConfirmation(state.desktopWorkspace)
                }
                if (desktopWorkspaceEnabled && !privacyShieldVisible && state.desktopCloseBlocked) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { state.desktopCloseBlocked = false },
                        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
                        title = { androidx.compose.material3.Text(org.jetbrains.compose.resources.stringResource(monica_kmp.composeapp.generated.resources.Res.string.desktop_close_blocked_title)) },
                        text = { androidx.compose.material3.Text(org.jetbrains.compose.resources.stringResource(monica_kmp.composeapp.generated.resources.Res.string.desktop_close_blocked_message)) },
                        confirmButton = { androidx.compose.material3.TextButton(onClick = { state.desktopCloseBlocked = false }) {
                            androidx.compose.material3.Text(org.jetbrains.compose.resources.stringResource(monica_kmp.composeapp.generated.resources.Res.string.cancel))
                        } },
                    )
                }
                if (desktopWorkspaceEnabled && state.exchangeBusy && state.isUnlocked && !privacyShieldVisible) {
                    androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth())
                }
                if (state.isUnlocked && !privacyShieldVisible) {
                    com.monicapass.kmp.ui.settings.ImportDialogs(state)
                    com.monicapass.kmp.platform.PlatformScannerHost(qrScanner)
                }
                }
                }
            }
        }
    }
}
