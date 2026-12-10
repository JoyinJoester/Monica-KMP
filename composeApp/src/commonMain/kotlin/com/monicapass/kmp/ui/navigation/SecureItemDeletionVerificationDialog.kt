package com.monicapass.kmp.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SecureItemDeletionVerificationDialog(state: VaultAppState, ids: Set<String>) {
    var password by remember(ids) { mutableStateOf("") }
    val biometricReason = stringResource(Res.string.biometric_login_subtitle)
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = state::dismissSecureItemsDeletion,
        shape = DesktopExpressive.dialog,
        icon = { Icon(MonicaIcons.Field.security, contentDescription = null, tint = colors.error) },
        title = { Text(stringResource(Res.string.biometric_login_subtitle)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    password,
                    { password = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = DesktopExpressive.field,
                    label = { Text(stringResource(Res.string.master_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    enabled = !state.deletionVerificationBusy,
                )
                if (state.biometricEnabled && state.biometricAvailable) {
                    FilledTonalButton(
                        onClick = { state.confirmSecureItemsDeletion("", true, biometricReason) },
                        enabled = !state.deletionVerificationBusy,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(MonicaIcons.Field.security, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.biometric_title))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { state.confirmSecureItemsDeletion(password) },
                enabled = password.isNotEmpty() && !state.deletionVerificationBusy,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
            ) { Text(stringResource(Res.string.delete)) }
        },
        dismissButton = { TextButton(onClick = state::dismissSecureItemsDeletion) { Text(stringResource(Res.string.cancel)) } },
    )
}
