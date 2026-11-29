package com.monicapass.kmp.passkey

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** A choice starts one ceremony; no fallback from a physical key to a software credential. */
@Composable
internal fun PasskeyTargetPicker(site: PasskeySite, account: String, create: Boolean,
    softwareAllowed: Boolean, hardwareAllowed: Boolean,
    onSoftware: () -> Unit, onHardware: () -> Unit, onCancel: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(if (create) Res.string.hardware_key_save_location else Res.string.nav_passkey),
            style = MaterialTheme.typography.headlineSmall)
        Text(site.rpId, style = MaterialTheme.typography.titleLarge)
        Text(site.origin, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (account.isNotBlank()) Text(account)
        if (softwareAllowed) FilledTonalButton(onClick = onSoftware,
            modifier = Modifier.fillMaxWidth().testTag("passkey_target_software")) {
            Text(stringResource(Res.string.hardware_key_software_location))
        }
        if (hardwareAllowed) Button(onClick = onHardware,
            modifier = Modifier.fillMaxWidth().testTag("passkey_target_hardware")) {
            Text(stringResource(if (create) Res.string.hardware_key_create_on_key else Res.string.hardware_key_authenticate))
        }
        Text(stringResource(if (create) Res.string.hardware_key_create_note else Res.string.hardware_key_get_note))
        Text(stringResource(Res.string.hardware_key_no_import), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onCancel, modifier = Modifier.testTag("passkey_target_cancel")) {
            Text(stringResource(Res.string.cancel))
        }
    }
}
