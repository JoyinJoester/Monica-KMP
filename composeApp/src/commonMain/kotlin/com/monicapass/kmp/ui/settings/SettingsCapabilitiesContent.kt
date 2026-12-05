package com.monicapass.kmp.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.monicapass.kmp.domain.analyzePasskeys
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SettingsCapabilitiesContent(state: VaultAppState) {
    CapabilitySettingsRow(
        title = stringResource(Res.string.local_settings_qr_scanner),
        detail = stringResource(if (state.qrScanAvailable) Res.string.local_settings_qr_available else Res.string.local_settings_capability_unavailable),
        available = state.qrScanAvailable,
        actionLabel = stringResource(Res.string.authenticator),
        onAction = { state.selectDestination(VaultDestination.AUTHENTICATOR) },
    )
    CapabilitySettingsRow(
        title = stringResource(Res.string.local_settings_ssh_generation),
        detail = stringResource(if (state.sshKeyGenerationAvailable) Res.string.local_settings_ssh_available else Res.string.local_settings_capability_unavailable),
        available = state.sshKeyGenerationAvailable,
        actionLabel = stringResource(Res.string.generator),
        onAction = { state.selectDestination(VaultDestination.GENERATOR) },
    )
    CapabilitySettingsRow(
        title = stringResource(Res.string.local_settings_app_discovery),
        detail = stringResource(if (state.appDiscoveryAvailable) Res.string.local_settings_app_discovery_available else Res.string.local_settings_capability_unavailable),
        available = state.appDiscoveryAvailable,
    )
}

@Composable
internal fun PasskeyDiagnosticsContent(state: VaultAppState, showManageAction: Boolean = true) {
    val diagnostics = remember(state.passkeys, state.entries) { analyzePasskeys(state.passkeys, state.entries) }
    Text(stringResource(Res.string.local_settings_passkey_detail), style = MaterialTheme.typography.bodyMedium)
    CapabilitySettingsRow(
        title = stringResource(Res.string.settings_page_passkey),
        detail = stringResource(Res.string.local_settings_passkey_count, diagnostics.total, diagnostics.completeMetadata),
        available = diagnostics.total > 0 && diagnostics.completeMetadata == diagnostics.total,
        actionLabel = if (showManageAction) stringResource(Res.string.local_settings_manage) else null,
        onAction = if (showManageAction) ({ state.selectDestination(VaultDestination.PASSKEY) }) else null,
    )
    CapabilitySettingsRow(
        title = stringResource(Res.string.local_settings_key_references),
        detail = stringResource(Res.string.local_settings_key_reference_count, diagnostics.platformKeyReferences, diagnostics.total),
        available = diagnostics.total > 0 && diagnostics.platformKeyReferences == diagnostics.total,
    )
    CapabilitySettingsRow(
        title = stringResource(Res.string.local_settings_password_bindings),
        detail = stringResource(Res.string.local_settings_password_binding_count, diagnostics.boundPasswords, diagnostics.orphanedBindings),
        available = diagnostics.orphanedBindings == 0,
    )
}
