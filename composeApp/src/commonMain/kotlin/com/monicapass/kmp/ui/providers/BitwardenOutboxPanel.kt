package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.providers.SavedBitwardenConnection
import com.monicapass.kmp.providers.providerIdentity
import com.monicapass.kmp.providers.bitwarden.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun BitwardenClosedLoginDialog(state: ProviderWorkspaceState, saved: SavedBitwardenConnection, close: () -> Unit) {
    val identity = saved.account.providerIdentity()
    key(identity) {
        var title by remember { mutableStateOf("") }
        var username by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { if (!state.busy) close() }, title = { Text(stringResource(Res.string.bw_outbox_login)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(saved.account.email + " · " + saved.account.vaultUrl)
                Text(stringResource(Res.string.bw_outbox_auth_note))
                OutlinedTextField(title, { title = it }, Modifier.testTag("bw-outbox-title"), label = { Text(stringResource(Res.string.providers_name)) }, singleLine = true)
                OutlinedTextField(username, { username = it }, label = { Text(stringResource(Res.string.username)) }, singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text(stringResource(Res.string.providers_password)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(url, { url = it }, label = { Text(stringResource(Res.string.providers_url)) }, singleLine = true)
            } },
            confirmButton = { TextButton(onClick = {
                state.queueBitwardenCipher(identity, BitwardenVaultCipherDraft(name = title, values = mapOf("username" to username, "password" to password),
                    uris = url.takeIf { it.isNotBlank() }?.let { listOf(BitwardenVaultUri(it)) }), closed = true, onSaved = close)
            }, enabled = title.isNotBlank() && !state.busy, modifier = Modifier.testTag("bw-outbox-save")) { Text(stringResource(Res.string.providers_save)) } },
            dismissButton = { TextButton(onClick = close, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } })
    }
}

@Composable
internal fun BitwardenOutboxPanel(state: ProviderWorkspaceState) {
    if (!state.bitwardenQueueAvailable) return
    val account = state.bitwardenView?.account ?: return
    val id = account.providerIdentity()
    val pending = state.connections.bitwardenOutbox.filter { it.accountIdentity == id }
    val label = stringResource(Res.string.bw_outbox_count, pending.size)
    var review by remember(id) { mutableStateOf(false) }
    var discard by remember(id) { mutableStateOf<BitwardenQueuedCipher?>(null) }
    TextButton(onClick = { review = true }, modifier = Modifier.testTag("bw-outbox-review")) { Text(label) }
    if (review) AlertDialog(onDismissRequest = { review = false }, title = { Text(label) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(account.email + " · " + account.vaultUrl)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.bw_outbox_auto), Modifier.weight(1f))
                Switch(checked = id !in state.connections.bitwardenManualUpload, onCheckedChange = state::autoUploadBitwarden, enabled = !state.busy)
            }
            if (pending.any { it.requiresPasswordLogin } || account.requiresReauthentication) Text(stringResource(Res.string.bw_outbox_auth_note))
            pending.forEach { item -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.draft.name, Modifier.weight(1f))
                if (item.wirePatch == null) TextButton(onClick = { discard = item }, enabled = !state.busy) { Text(stringResource(Res.string.delete)) }
                else Text(stringResource(Res.string.providers_error_uncertain), Modifier.weight(1f))
            } }
        }
    }, confirmButton = { TextButton(onClick = { state.flushBitwardenQueue(); review = false }, enabled = !state.busy && pending.isNotEmpty()) {
        Text(stringResource(Res.string.providers_reload))
    } }, dismissButton = { TextButton(onClick = { review = false }) { Text(stringResource(Res.string.providers_cancel)) } })
    discard?.let { item -> AlertDialog(onDismissRequest = { discard = null }, title = { Text(stringResource(Res.string.delete)) },
        text = { Text(item.draft.name) }, confirmButton = { TextButton(onClick = { state.discardUnsentBitwarden(item.operationId); discard = null },
            enabled = !state.busy) { Text(stringResource(Res.string.confirm)) } },
        dismissButton = { TextButton(onClick = { discard = null }) { Text(stringResource(Res.string.providers_cancel)) } }) }
}
