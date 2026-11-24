package com.monicapass.kmp.ui.navigation

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.monicapass.kmp.presentation.VaultAppState
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun VaultShellDialogs(state: VaultAppState) {
    com.monicapass.kmp.ui.secondary.AuthenticatorMigrationDialogs(state)
    (state.pendingPasswordEntryDeletion ?: state.pendingSecureItemDeletion)?.let { ids ->
        SecureItemDeletionVerificationDialog(state, ids)
    }
    state.operationError?.let { message ->
        AlertDialog(
            onDismissRequest = state::clearOperationError,
            title = { Text(stringResource(Res.string.save_failed)) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = state::clearOperationError) { Text(stringResource(Res.string.ok)) }
            },
        )
    }
    state.pendingShareInput?.let { input ->
        AlertDialog(
            onDismissRequest = state::dismissShareInput,
            title = { Text(stringResource(Res.string.import_data_title)) },
            text = { Text(input.fileName ?: input.mimeType) },
            confirmButton = {
                Button(onClick = state::importPendingShare) { Text(stringResource(Res.string.import_data_btn)) }
            },
            dismissButton = {
                TextButton(onClick = state::dismissShareInput) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
    state.pendingQrImport?.let { preview ->
        AlertDialog(
            onDismissRequest = state::dismissQrImport,
            title = { Text(stringResource(Res.string.import_data_title)) },
            text = { Text(preview.summary) },
            confirmButton = {
                Button(onClick = state::confirmQrImport) { Text(stringResource(Res.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = state::dismissQrImport) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
}
