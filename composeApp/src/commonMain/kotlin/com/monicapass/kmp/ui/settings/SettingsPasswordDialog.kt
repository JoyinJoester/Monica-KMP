package com.monicapass.kmp.ui.settings

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PasswordActionDialog(
    action: PasswordAction,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    biometricTitle: String? = null,
) {
    var password by remember(action) { mutableStateOf("") }
    val title = when (action) {
        PasswordAction.IMPORT_MONICA_MIGRATION -> stringResource(Res.string.local_settings_monica_import)
        PasswordAction.ENABLE_BIOMETRIC -> biometricTitle ?: stringResource(Res.string.local_settings_biometric_enable_title)
        PasswordAction.EXPORT_ANDROID_V2, PasswordAction.EXPORT_ANDROID_V1 -> stringResource(Res.string.android_backup_export)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                label = {
                    Text(
                        stringResource(if (action == PasswordAction.ENABLE_BIOMETRIC) Res.string.master_password
                            else Res.string.local_settings_migration_password),
                    )
                },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(password) },
                enabled = password.isNotBlank() || action == PasswordAction.IMPORT_MONICA_MIGRATION,
            ) {
                Text(stringResource(Res.string.continue_action))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
