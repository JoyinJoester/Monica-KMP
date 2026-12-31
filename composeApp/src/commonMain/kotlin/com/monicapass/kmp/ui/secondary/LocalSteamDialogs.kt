package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.decodeSteamSharedSecret
import com.monicapass.kmp.domain.localSteamAccountLabel
import com.monicapass.kmp.domain.localSteamRemark
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.ExpressiveFormField
import com.monicapass.kmp.ui.components.MonicaVerificationDialogShell
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LocalSteamExchangeResult(state: VaultAppState) {
    if (state.importFeedback) return
    val result = state.exchangeError ?: state.exchangeMessage ?: return
    val title = if (state.localSteamExchangeIsExport) {
        if (state.exchangeError == null) Res.string.export_data_success else Res.string.export_data_error
    } else if (state.exchangeError == null) Res.string.import_data_success else Res.string.steam_import_failed
    AlertDialog(
        onDismissRequest = state::clearExchangeResult,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        modifier = Modifier.testTag("steam_exchange_result"),
        title = { Text(stringResource(title)) },
        text = { SteamDialogBody { Text(result) } },
        confirmButton = { TextButton(onClick = state::clearExchangeResult, modifier = Modifier.testTag("steam_exchange_dismiss")) { Text(stringResource(Res.string.ok)) } },
    )
}

@Composable
internal fun LocalSteamRemarkDialog(state: VaultAppState, item: VaultSecureItem, onDismiss: () -> Unit) {
    // These values exist only during this showing of the dialog. Cancel drops the entire draft.
    val expectedItem = remember { item }
    val generation = remember { state.localSteamEditGeneration }
    var remark by remember { mutableStateOf(localSteamRemark(item)) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    MonicaVerificationDialogShell(
        title = stringResource(Res.string.steam_edit_remark_title), icon = MonicaIcons.Action.edit,
        confirmLabel = stringResource(Res.string.save), cancelLabel = stringResource(Res.string.cancel),
        confirmIcon = MonicaIcons.Action.save, destructive = false, hasError = failed, busy = busy,
        canConfirm = !busy, dialogTestTag = "steam_remark_dialog", actionTagPrefix = "steam_remark",
        reduceAnimations = state.reduceAnimations, onDismiss = { if (!busy) onDismiss() },
        onConfirm = {
            if (!busy) {
                busy = true
                failed = false
                scope.launch {
                    try { if (state.saveLocalSteamRemark(expectedItem, remark, generation)) onDismiss() else failed = true }
                    finally { busy = false }
                }
            }
        },
    ) { _, _, _ ->
        Text(localSteamAccountLabel(item), Modifier.padding(vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        ExpressiveFormField(remark, { remark = it; failed = false }, enabled = !busy, singleLine = true,
            leadingIcon = { Icon(MonicaIcons.Field.notes, null) },
            label = { Text(stringResource(Res.string.steam_remark_optional_label)) },
            modifier = Modifier.fillMaxWidth().testTag("steam_remark_input"))
        if (failed) Text(stringResource(Res.string.save_failed), color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 8.dp).testTag("steam_remark_error"))
    }
}

@Composable
internal fun LocalSteamKeyOnlyDialog(state: VaultAppState, onDismiss: () -> Unit) {
    val expectedItems = remember { state.secureItems.toList() }
    val generation = remember { state.localSteamEditGeneration }
    var remark by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val validSecret = remember(secret) { runCatching { decodeSteamSharedSecret(secret).fill(0) }.isSuccess }
    val fieldShape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        modifier = Modifier.testTag("steam_key_only_dialog"),
        title = { Text(stringResource(Res.string.steam_key_only_title)) },
        text = {
            SteamDialogBody(Modifier, maxHeight = 420.dp, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.steam_key_only_desc), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().testTag("steam_key_only_description"))
                OutlinedTextField(remark, { remark = it; failed = false }, enabled = !busy, shape = fieldShape,
                    label = { Text(stringResource(Res.string.steam_remark_optional_label)) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("steam_key_only_remark"))
                OutlinedTextField(account, { account = it; failed = false }, enabled = !busy, shape = fieldShape,
                    label = { Text(stringResource(Res.string.steam_login_account_label)) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("steam_key_only_account"))
                OutlinedTextField(secret, { secret = it; failed = false }, enabled = !busy, shape = fieldShape,
                    label = { Text(stringResource(Res.string.steam_key_only_secret_label)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), isError = secret.isNotBlank() && !validSecret,
                    modifier = Modifier.fillMaxWidth().testTag("steam_key_only_secret"))
                if (failed) Text(stringResource(Res.string.save_failed), color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth().testTag("steam_key_only_error"))
            }
        },
        confirmButton = {
            Button(
                enabled = account.isNotBlank() && validSecret && !busy,
                shape = androidx.compose.foundation.shape.CircleShape,
                modifier = Modifier.testTag("steam_key_only_save"),
                onClick = {
                    busy = true; failed = false
                    scope.launch {
                        try {
                            if (state.saveLocalSteamKeyOnly(account, secret, remark, expectedItems, generation)) { secret = ""; onDismiss() }
                            else failed = true
                        } finally { busy = false }
                    }
                },
            ) { Text(stringResource(Res.string.steam_key_only_import_button)) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = { secret = ""; onDismiss() }, modifier = Modifier.testTag("steam_key_only_cancel")) { Text(stringResource(Res.string.cancel)) }
        },
    )
}
