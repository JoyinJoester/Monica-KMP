package com.monicapass.kmp.ui.settings

import androidx.compose.runtime.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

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
    CapabilitySettingsRow(
        title = stringResource(Res.string.kmp_ui_browser_bridge_2),
        detail = stringResource(if (browserBridgeAvailable) Res.string.local_settings_bridge_available
            else Res.string.local_settings_capability_unavailable),
        available = browserBridgeAvailable,
    )
}
