package com.monicapass.kmp.ui.settings

import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.compose.foundation.layout.Column
import com.monicapass.kmp.platform.DesktopGlobalFillController
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.platform.globalfill.GlobalFillMessage
import com.monicapass.kmp.platform.globalfill.globalFillMessageText
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal val LocalPointerMenuController = compositionLocalOf<DesktopGlobalFillController?> { null }
internal val LocalRegisteredFillShortcut = compositionLocalOf<String?> { null }

@Composable
internal actual fun PlatformAutofillSettings(browserBridgeAvailable: Boolean) {
    val shortcut = LocalRegisteredFillShortcut.current
    CapabilitySettingsRow(
        title = stringResource(Res.string.global_fill_title),
        detail = if (shortcut != null) stringResource(Res.string.qs_fill_shortcut, shortcut)
            else stringResource(Res.string.local_settings_capability_unavailable),
        available = shortcut != null,
    )
    if (com.sun.jna.Platform.isWindows()) LocalPointerMenuController.current?.let { controller ->
        SettingsControlRow(
            icon = MonicaIcons.Field.security,
            title = stringResource(Res.string.autofill_active_fill_channel_name),
            subtitle = stringResource(Res.string.desktop_password_hint),
            checked = controller.fillHintsEnabled,
            onCheckedChange = controller::changeFillHints,
        )
        PointerMenuSettings(controller)
    }
    CapabilitySettingsRow(
        title = stringResource(Res.string.kmp_ui_browser_bridge_2),
        detail = stringResource(if (browserBridgeAvailable) Res.string.local_settings_bridge_available
            else Res.string.local_settings_capability_unavailable),
        available = browserBridgeAvailable,
    )
}

@Composable
private fun PointerMenuSettings(controller: DesktopGlobalFillController) {
    val shortcut = controller.wheelShortcut
    var draft by remember { mutableStateOf<String?>(null) }
    var submitted by remember { mutableStateOf(false) }
    val status = controller.wheelStatus
    val title = stringResource(Res.string.pointer_menu)
    CapabilitySettingsRow(title,
        detail = shortcut?.let { stringResource(Res.string.pointer_menu_hint, it) }
            ?: stringResource(Res.string.global_fill_shortcut_unavailable),
        available = shortcut != null,
        actionLabel = stringResource(Res.string.global_fill_shortcut),
        onAction = { submitted = false; draft = shortcut ?: DesktopGlobalFillController.DEFAULT_WHEEL_SHORTCUT.canonicalLabel })
    draft?.let { value ->
        LaunchedEffect(submitted, controller.wheelBusy) {
            if (submitted && !controller.wheelBusy && status == GlobalFillMessage.NONE) draft = null
        }
        AlertDialog(onDismissRequest = { draft = null }, title = { Text(title) }, text = {
            Column {
                OutlinedTextField(value, onValueChange = { submitted = false; draft = it.take(80) },
                    enabled = !controller.wheelBusy, singleLine = true,
                    label = { Text(stringResource(Res.string.global_fill_shortcut)) },
                    supportingText = { Text(stringResource(Res.string.global_fill_shortcut_hint)) })
                if (status != GlobalFillMessage.NONE) Text(globalFillMessageText(status), color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = {
            Button(enabled = !controller.wheelBusy, onClick = {
                submitted = true
                controller.changeWheelShortcut(value)
            }) { Text(stringResource(Res.string.global_fill_apply)) }
        }, dismissButton = {
            TextButton(onClick = { draft = null }) { Text(stringResource(Res.string.cancel)) }
        })
    }
}
