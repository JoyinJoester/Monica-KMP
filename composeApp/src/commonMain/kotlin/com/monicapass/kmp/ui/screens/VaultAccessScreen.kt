package com.monicapass.kmp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun VaultAccessScreen(
    vaultExists: Boolean,
    isBusy: Boolean,
    errorMessage: String?,
    onInputChanged: () -> Unit,
    onUnlock: (String) -> Unit,
    biometricAvailable: Boolean = false,
    onBiometricUnlock: () -> Unit = {},
    onCreateVault: (String, String) -> Unit,
) {
    var password by remember(vaultExists) { mutableStateOf("") }
    var confirmation by remember(vaultExists) { mutableStateOf("") }
    var passwordVisible by remember(vaultExists) { mutableStateOf(false) }
    var confirmationVisible by remember(vaultExists) { mutableStateOf(false) }

    val submit = {
        if (vaultExists) onUnlock(password) else onCreateVault(password, confirmation)
    }

    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                modifier = Modifier.size(64.dp),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        MonicaIcons.Field.security,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(Res.string.app_label),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(
                        if (vaultExists) Res.string.enter_master_password else Res.string.setup_master_password,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    onInputChanged()
                },
                modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
                    if (vaultExists && event.key == Key.Enter && event.type == KeyEventType.KeyUp) {
                        submit()
                        true
                    } else {
                        false
                    }
                },
                enabled = !isBusy,
                label = { Text(stringResource(Res.string.master_password)) },
                leadingIcon = { Icon(MonicaIcons.Field.key, contentDescription = null) },
                trailingIcon = {
                    PasswordVisibilityButton(
                        visible = passwordVisible,
                        onClick = { passwordVisible = !passwordVisible },
                    )
                },
                singleLine = true,
                isError = errorMessage != null,
                supportingText = errorMessage?.let { message -> ({ Text(message) }) },
                visualTransformation = if (passwordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(
                    imeAction = if (vaultExists) ImeAction.Done else ImeAction.Next,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { if (vaultExists) submit() },
                ),
            )
            if (!vaultExists) {
                OutlinedTextField(
                    value = confirmation,
                    onValueChange = {
                        confirmation = it
                        onInputChanged()
                    },
                    modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
                        if (event.key == Key.Enter && event.type == KeyEventType.KeyUp) {
                            submit()
                            true
                        } else {
                            false
                        }
                    },
                    enabled = !isBusy,
                    label = { Text(stringResource(Res.string.confirm_master_password)) },
                    leadingIcon = { Icon(MonicaIcons.Field.key, contentDescription = null) },
                    trailingIcon = {
                        PasswordVisibilityButton(
                            visible = confirmationVisible,
                            onClick = { confirmationVisible = !confirmationVisible },
                        )
                    },
                    singleLine = true,
                    isError = errorMessage != null,
                    visualTransformation = if (confirmationVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
            }
            Button(
                onClick = submit,
                enabled = !isBusy && password.isNotEmpty() && (vaultExists || confirmation.isNotEmpty()),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(
                        stringResource(
                            if (vaultExists) Res.string.unlock else Res.string.set_up_password,
                        ),
                    )
                }
            }
            if (vaultExists && biometricAvailable) {
                androidx.compose.material3.OutlinedButton(
                    onClick = onBiometricUnlock,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Icon(MonicaIcons.Field.biometric, contentDescription = null)
                    androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp))
                    Text(stringResource(Res.string.use_biometric))
                }
            }
        }
    }
}

@Composable
private fun PasswordVisibilityButton(visible: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = if (visible) {
                MonicaIcons.Action.visibilityOff
            } else {
                MonicaIcons.Action.visibility
            },
            contentDescription = stringResource(
                if (visible) Res.string.hide_password else Res.string.show_password,
            ),
        )
    }
}
