package com.monicapass.kmp

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.monicapass.kmp.presentation.VaultAppState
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
    qrScanner: QrScanner = UnavailableQrScanner,
    presentationDiscovery: PresentationDiscovery = UnavailablePresentationDiscovery,
    scheduledBackupController: ScheduledBackupController = UnavailableScheduledBackupController,
    sshKeyGenerator: SshKeyGenerator = UnavailableSshKeyGenerator,
    browserBridgeCapability: BrowserBridgeCapability = BrowserBridgeCapability(),
    steamCommunityService: SteamCommunityService = UnavailableSteamCommunityService,
    steamAuthenticationService: SteamAuthenticationService = UnavailableSteamAuthenticationService,
    bitwardenSendService: BitwardenSendService = UnavailableBitwardenSendService,
    updateDelivery: UpdateDelivery = UnavailableUpdateDelivery,
    initialDestination: VaultDestination = VaultDestination.VAULT_V2,
    screenCaptureProtection: (Boolean) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val state = remember(vaultService, scope) {
        VaultAppState(
            vault = vaultService,
            scope = scope,
            nowEpochMillis = nowEpochMillis,
            fileGateway = fileGateway,
            remoteTransportFactory = remoteTransportFactory,
            biometricAuthenticator = biometricAuthenticator,
            secureSecretStore = secureSecretStore,
            qrScanner = qrScanner,
            presentationDiscovery = presentationDiscovery,
            scheduledBackupController = scheduledBackupController,
            sshKeyGenerator = sshKeyGenerator,
            browserBridgeCapability = browserBridgeCapability,
            steamCommunityService = steamCommunityService,
            steamAuthenticationService = steamAuthenticationService,
            bitwardenSendService = bitwardenSendService,
        )
    }
    val configuredClipboard = remember(sensitiveClipboard, state) {
        ConfiguredSensitiveClipboard(sensitiveClipboard) { state.clipboardClearSeconds * 1_000L }
    }

    LaunchedEffect(state) {
        state.initialize()
        state.selectDestination(initialDestination)
    }
    LaunchedEffect(state.autoLockSeconds) {
        lifecycleLock.updateGracePeriodMillis(state.autoLockSeconds * 1_000L)
    }
    LaunchedEffect(state.screenshotProtectionEnabled) {
        screenCaptureProtection(state.screenshotProtectionEnabled)
    }
    LaunchedEffect(state, shareInbox) {
        shareInbox?.inputs?.collect(state::receiveShareInput)
    }
    DisposableEffect(vaultService) {
        lifecycleLock.attach(state::lock)
        onDispose {
            lifecycleLock.detach()
            configuredClipboard.clearOwned()
            configuredClipboard.close()
            vaultService.close()
        }
    }

    CompositionLocalProvider(LocalSensitiveClipboard provides configuredClipboard) {
        MonicaResourceProvider(state.language) {
            MonicaTheme(state.themeMode, state.colorScheme, state.customColorSeeds) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    when {
                        privacyShieldVisible && state.isUnlocked -> Box(Modifier.fillMaxSize())
                        !state.isInitialized -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                        state.isUnlocked -> PasswordVaultScreen(state)
                        else -> VaultAccessScreen(
                            vaultExists = state.vaultExists,
                            isBusy = state.isBusy,
                            errorMessage = state.accessError,
                            onInputChanged = state::clearAccessError,
                            onUnlock = state::unlock,
                            biometricAvailable = state.biometricAvailable && state.biometricEnabled,
                            onBiometricUnlock = state::unlockWithBiometric,
                            onCreateVault = state::createVault,
                        )
                    }
                }
            }
        }
    }
}
