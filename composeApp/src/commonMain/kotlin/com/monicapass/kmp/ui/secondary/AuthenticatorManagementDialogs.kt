package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.MonicaExpressiveLoader
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.presentation.VaultAppState
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AuthenticatorDeleteDialog(
    state: VaultAppState, items: List<VaultSecureItem>, onDismiss: () -> Unit, onDeleted: () -> Unit = {},
) {
    val bindings = items.mapNotNull { item -> item.authenticator?.boundPasswordId?.let { id ->
        state.entries.firstOrNull { it.id == id }?.title ?: id
    } }.distinct()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.delete_authenticator_title)) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.migration_auth_delete_message, items.size))
                items.forEach { Text(it.title, style = MaterialTheme.typography.bodyMedium) }
                if (bindings.isNotEmpty()) Text(stringResource(Res.string.migration_auth_bound_delete, bindings.joinToString(", ")))
            }
        },
        confirmButton = { TextButton(onClick = {
            // Identity verification and the generation-checked mutation live in the shared shell.
            state.requestSecureItemsDeletion(items.mapTo(mutableSetOf()) { it.id })
            onDismiss()
        }) { Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
internal fun AuthenticatorPasskeyDeleteDialog(
    state: VaultAppState, ids: Set<String>, onDismiss: () -> Unit, onDeleted: () -> Unit = {},
) {
    var password by remember { mutableStateOf("") }
    var wrongPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(Res.string.verify_identity_to_delete)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.migration_auth_passkey_delete, ids.size))
                OutlinedTextField(password, { password = it; wrongPassword = false }, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.master_password)) }, enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(), singleLine = true, isError = wrongPassword,
                    supportingText = { if (wrongPassword) Text(stringResource(Res.string.current_password_incorrect)) })
            }
        },
        confirmButton = { TextButton(enabled = password.isNotEmpty() && !busy, onClick = {
            busy = true
            scope.launch {
                try {
                    if (state.verifyOperationPassword(password)) {
                        // The command verifies again and checks the vault generation at mutation time.
                        state.deletePasskeysWithVerification(ids, password)
                        password = ""
                        onDeleted(); onDismiss()
                    } else wrongPassword = true
                } finally { busy = false }
            }
        }) { if (busy) MonicaExpressiveLoader(size = 18.dp) else Text(stringResource(Res.string.delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
