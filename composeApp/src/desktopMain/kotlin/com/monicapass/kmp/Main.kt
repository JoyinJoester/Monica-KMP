package com.monicapass.kmp

import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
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
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.sync.JvmRemoteTransportFactory
import com.monicapass.kmp.platform.DesktopAppLifecycleLock
import com.monicapass.kmp.platform.DesktopSensitiveClipboard
import com.monicapass.kmp.platform.DesktopBrowserBridge
import com.monicapass.kmp.platform.WindowsDpapiSecretStore
import com.monicapass.kmp.platform.WindowsHelloAuthenticator
import com.monicapass.kmp.platform.JvmSshKeyGenerator
import com.monicapass.kmp.platform.DesktopNativeMessagingHost
import com.monicapass.kmp.platform.NativeMessagingOrigins
import com.monicapass.kmp.platform.BrowserBridgeCapability
import com.monicapass.kmp.platform.setPlatformScreenCaptureProtection
import com.monicapass.kmp.platform.DesktopLaunchRequest
import com.monicapass.kmp.platform.encodeDesktopWindowsDiagnostics
import com.monicapass.kmp.platform.runDesktopWindowsDiagnostics
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.steam.JvmSteamCommunityService
import com.monicapass.kmp.steam.JvmSteamAuthenticationService
import com.monicapass.kmp.send.JvmBitwardenSendService
import com.monicapass.kmp.platform.JvmUpdateDelivery

fun main(args: Array<String>) {
    if ("--diagnose-windows" in args) {
        println(encodeDesktopWindowsDiagnostics(runDesktopWindowsDiagnostics()))
        return
    }
    val nativeOrigin = args.firstOrNull(NativeMessagingOrigins.ALLOWED::contains)
    if ("--native-messaging" in args || nativeOrigin != null) {
        DesktopNativeMessagingHost().run(System.`in`, System.out, nativeOrigin.orEmpty())
        return
    }
    runDesktopApplication(DesktopLaunchRequest.parse(args))
}

private fun runDesktopApplication(launchRequest: DesktopLaunchRequest) = application {
    val initialDestination = when (launchRequest) {
        is DesktopLaunchRequest.OpenProtocol -> if (launchRequest.uri.startsWith("monica-kmp://settings", ignoreCase = true)) {
            VaultDestination.SETTINGS
        } else {
            VaultDestination.VAULT_V2
        }
        DesktopLaunchRequest.Normal, DesktopLaunchRequest.Startup -> VaultDestination.VAULT_V2
    }
    val vaultService = remember {
        SecureVaultService(
            storage = JvmFileVaultStorage(defaultVaultFile()),
            crypto = JvmVaultCrypto(),
            attachmentStorage = JvmFileAttachmentBlobStorage(defaultAttachmentDirectory()),
        )
    }
    val fileGateway = remember { DesktopExchangeFileGateway() }
    val remoteTransportFactory = remember { JvmRemoteTransportFactory() }
    val browserBridge = remember(vaultService) {
        DesktopBrowserBridge(vaultService).also { it.start() }
    }
    val windowState = rememberWindowState(
        position = WindowPosition(Alignment.Center),
        width = 1180.dp,
        height = 760.dp,
    )
    Window(
        onCloseRequest = {
            browserBridge.close()
            exitApplication()
        },
        title = "Monica KMP",
        state = windowState,
    ) {
        val lifecycleLock = remember(window) { DesktopAppLifecycleLock(window) }
        val sensitiveClipboard = remember(window) { DesktopSensitiveClipboard() }
        var privacyShieldVisible by remember(window) { mutableStateOf(!window.isFocused) }
        DisposableEffect(window) {
            val listener = object : WindowAdapter() {
                override fun windowLostFocus(event: WindowEvent) {
                    privacyShieldVisible = true
                }

                override fun windowGainedFocus(event: WindowEvent) {
                    privacyShieldVisible = false
                }
            }
            window.addWindowFocusListener(listener)
            onDispose { window.removeWindowFocusListener(listener) }
        }
        App(
            vaultService,
            fileGateway,
            remoteTransportFactory,
            nowEpochMillis = System::currentTimeMillis,
            lifecycleLock = lifecycleLock,
            biometricAuthenticator = remember { WindowsHelloAuthenticator() },
            secureSecretStore = remember { WindowsDpapiSecretStore() },
            sensitiveClipboard = sensitiveClipboard,
            privacyShieldVisible = privacyShieldVisible,
            sshKeyGenerator = remember { JvmSshKeyGenerator() },
            browserBridgeCapability = BrowserBridgeCapability(
                available = browserBridge.port in 1..65535,
                loopbackEndpoint = "127.0.0.1:${browserBridge.port}",
                allowedOriginCount = NativeMessagingOrigins.ALLOWED.size,
            ),
            initialDestination = initialDestination,
            screenCaptureProtection = { enabled ->
                setPlatformScreenCaptureProtection(window, enabled)
            },
            steamCommunityService = remember { JvmSteamCommunityService() },
            steamAuthenticationService = remember { JvmSteamAuthenticationService() },
            bitwardenSendService = remember { JvmBitwardenSendService() },
            updateDelivery = remember { JvmUpdateDelivery() },
        )
    }
}

private fun defaultVaultFile(): File {
    return File(defaultAppDirectory(), "vault.mkv")
}

private fun defaultAttachmentDirectory(): File = File(defaultAppDirectory(), "attachments")

private fun defaultAppDirectory(): File {
    val baseDirectory = System.getenv("APPDATA")
        ?.takeIf(String::isNotBlank)
        ?.let(::File)
        ?: File(System.getProperty("user.home"), ".monica-kmp")
    return File(baseDirectory, "Monica Pass")
}
