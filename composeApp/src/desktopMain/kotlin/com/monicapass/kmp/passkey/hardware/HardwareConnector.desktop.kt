package com.monicapass.kmp.passkey

import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.monicapass.kmp.passkey.hardware.*
import com.sun.jna.Platform
import java.awt.Desktop
import java.net.URI
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal actual fun rememberHardwareConnector(controller: HardwareKeyController): HardwareConnectActions = remember(controller) {
    HardwareConnectActions(usb = { controller.connect { WindowsHidTransport.open() } },
        nfc = { controller.connect { PcscTransport.open() } })
}

@Composable
internal actual fun HardwarePlatformHelp() {
    if (Platform.isWindows()) {
        Text(stringResource(Res.string.kmp_hardware_windows_management))
        TextButton(onClick = { runCatching { Desktop.getDesktop().browse(URI("ms-settings:signinoptions-launchsecuritykeyenrollment")) } }) {
            Text("Windows · " + stringResource(Res.string.nav_settings))
        }
    }
}
