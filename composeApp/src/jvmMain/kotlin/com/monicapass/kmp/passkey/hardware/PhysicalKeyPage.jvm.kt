package com.monicapass.kmp.passkey

import androidx.compose.runtime.*
import com.monicapass.kmp.passkey.hardware.*
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal actual fun PhysicalKeyPage(isCurrent: () -> Boolean, onBack: () -> Unit) {
    HardwareRequestPage(isCurrent, onBack)
}

@Composable
internal fun HardwareRequestPage(isCurrent: () -> Boolean, onBack: () -> Unit,
    request: HardwareWebAuthn? = null, onResponse: (String) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(isCurrent)
    val response by rememberUpdatedState(onResponse)
    val controller = remember(request) { HardwareKeyController(scope, { current() }, request, { response(it) }) }
    val ui by controller.state.collectAsState()
    val connect = rememberHardwareConnector(controller)
    DisposableEffect(controller) { onDispose { controller.close() } }
    LaunchedEffect(controller) { while (isActive) { controller.refresh(); delay(250) } }
    PlatformBackHandler { controller.close(); onBack() }
    HardwareKeyScreen(ui, { controller.close(); onBack() }, connect.usb, controller::disconnect,
        controller::pin, controller::pinDialog, controller::pinFields, controller::savePin,
        controller::readCredentials, controller::perform, controller::choose,
        onConnectNfc = connect.nfc, platformHelp = { HardwarePlatformHelp() })
}

internal data class HardwareConnectActions(val usb: () -> Unit, val nfc: (() -> Unit)? = null)
@Composable internal expect fun rememberHardwareConnector(controller: HardwareKeyController): HardwareConnectActions
@Composable internal expect fun HardwarePlatformHelp()
