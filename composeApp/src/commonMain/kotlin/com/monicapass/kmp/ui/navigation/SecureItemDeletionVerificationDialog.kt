package com.monicapass.kmp.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.monicapass.kmp.presentation.VaultAppState
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SecureItemDeletionVerificationDialog(state: VaultAppState, ids: Set<String>) {
    var password by remember(ids) { mutableStateOf("") }
    val biometricReason = stringResource(Res.string.biometric_login_subtitle)
    AlertDialog(
        onDismissRequest = state::dismissSecureItemsDeletion,
        title = { Text(stringResource(Res.string.biometric_login_subtitle)) },
        text = {
            Column {
                OutlinedTextField(password, { password = it },
                    label = { Text(stringResource(Res.string.master_password)) },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    enabled = !state.deletionVerificationBusy)
                if (state.biometricEnabled && state.biometricAvailable) TextButton(
                    onClick = { state.confirmSecureItemsDeletion("", true, biometricReason) },
                    enabled = !state.deletionVerificationBusy,
                ) { Text(stringResource(Res.string.biometric_title)) }
            }
        },
        confirmButton = { TextButton(
            onClick = { state.confirmSecureItemsDeletion(password) },
            enabled = password.isNotEmpty() && !state.deletionVerificationBusy,
        ) { Text(stringResource(Res.string.delete)) } },
        dismissButton = { TextButton(onClick = state::dismissSecureItemsDeletion) { Text(stringResource(Res.string.cancel)) } },
    )
}
