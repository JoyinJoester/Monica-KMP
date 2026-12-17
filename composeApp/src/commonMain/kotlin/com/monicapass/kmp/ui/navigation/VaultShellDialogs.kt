package com.monicapass.kmp.ui.navigation

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun VaultShellDialogs(state: VaultAppState) {
    com.monicapass.kmp.ui.secondary.AuthenticatorMigrationDialogs(state)
    (state.pendingPasswordEntryDeletion ?: state.pendingSecureItemDeletion)?.let { ids ->
        SecureItemDeletionVerificationDialog(state, ids)
    }
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val deletionVerificationOpen = state.pendingPasswordEntryDeletion != null || state.pendingSecureItemDeletion != null
    if (!deletionVerificationOpen) state.operationError?.let { message ->
        AlertDialog(
            onDismissRequest = state::clearOperationError,
            shape = DesktopExpressive.dialog,
            icon = if (desktop) ({ Icon(MonicaIcons.Field.warning, contentDescription = null, tint = colors.error) }) else null,
            title = { Text(stringResource(Res.string.save_failed)) },
            text = { Text(message) },
            confirmButton = {
                if (desktop) {
                    Button(onClick = state::clearOperationError, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.ok)) }
                } else {
                    TextButton(onClick = state::clearOperationError) { Text(stringResource(Res.string.ok)) }
                }
            },
        )
    }
    state.pendingShareInput?.let { input ->
        AlertDialog(
            onDismissRequest = state::dismissShareInput,
            shape = DesktopExpressive.dialog,
            icon = if (desktop) ({ Icon(MonicaIcons.Field.document, contentDescription = null, tint = colors.primary) }) else null,
            title = { Text(stringResource(Res.string.import_data_title)) },
            text = { Text(input.fileName ?: input.mimeType) },
            confirmButton = {
                Button(onClick = state::importPendingShare, enabled = !state.exchangeBusy, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(Res.string.settings_page_preview))
                }
            },
            dismissButton = {
                TextButton(onClick = state::dismissShareInput) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
    state.pendingQrImport?.let { preview ->
        AlertDialog(
            onDismissRequest = state::dismissQrImport,
            shape = DesktopExpressive.dialog,
            icon = if (desktop) ({ Icon(MonicaIcons.Action.scan, contentDescription = null, tint = colors.primary) }) else null,
            title = { Text(stringResource(Res.string.import_data_title)) },
            text = { Text(preview.summary) },
            confirmButton = {
                Button(onClick = state::confirmQrImport, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(Res.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = state::dismissQrImport) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
}
