package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.providers.SavedBitwardenConnection
import com.monicapass.kmp.providers.providerIdentity
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BitwardenClosedLoginDialog(state: ProviderWorkspaceState, saved: SavedBitwardenConnection, close: () -> Unit) {
    val identity = saved.account.providerIdentity()
    key(identity) {
        var title by remember { mutableStateOf("") }
        var username by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!state.busy) close() },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.bw_outbox_login)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(saved.account.email + " · " + saved.account.vaultUrl, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                    Text(stringResource(Res.string.bw_outbox_auth_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth().testTag("bw-outbox-title"), label = { Text(stringResource(Res.string.providers_name)) }, singleLine = true, shape = RoundedCornerShape(16.dp))
                    OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.username)) }, singleLine = true, shape = RoundedCornerShape(16.dp))
                    OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.providers_password)) }, singleLine = true, shape = RoundedCornerShape(16.dp),
                        visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.providers_url)) }, singleLine = true, shape = RoundedCornerShape(16.dp))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        state.queueBitwardenCipher(identity, BitwardenVaultCipherDraft(name = title, values = mapOf("username" to username, "password" to password),
                            uris = url.takeIf { it.isNotBlank() }?.let { listOf(BitwardenVaultUri(it)) }), closed = true, onSaved = close)
                    },
                    enabled = title.isNotBlank() && !state.busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("bw-outbox-save"),
                ) { Text(stringResource(Res.string.providers_save)) }
            },
            dismissButton = { TextButton(onClick = close, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BitwardenOutboxPanel(state: ProviderWorkspaceState, initiallyOpen: Boolean = false, onConsumed: () -> Unit = {}) {
    if (!state.bitwardenQueueAvailable) return
    val account = state.bitwardenView?.account ?: return
    val id = account.providerIdentity()
    val pending = state.connections.bitwardenOutbox.filter { it.accountIdentity == id }
    val label = stringResource(Res.string.bw_outbox_count, pending.size)
    var review by remember(id) { mutableStateOf(initiallyOpen) }
    androidx.compose.runtime.LaunchedEffect(id, initiallyOpen) {
        if (initiallyOpen) { review = true; onConsumed() }
    }
    var discard by remember(id) { mutableStateOf<BitwardenQueuedCipher?>(null) }
    if (isDesktopUi) {
        com.monicapass.kmp.ui.desktop.DesktopTooltip(label) {
            IconButton(onClick = { review = true }, modifier = Modifier.testTag("bw-outbox-review")) {
                BadgedBox(badge = { if (pending.isNotEmpty()) Badge { Text(pending.size.toString()) } }) {
                    Icon(MonicaIcons.Action.history, label, Modifier.size(20.dp))
                }
            }
        }
    } else NativeToolChip(
        label = label,
        onClick = { review = true },
        icon = MonicaIcons.Action.sync,
        emphasized = pending.isNotEmpty(),
        modifier = Modifier.testTag("bw-outbox-review"),
    )
    val colors = MaterialTheme.colorScheme
    if (review) AlertDialog(
        onDismissRequest = { review = false },
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(account.email + " · " + account.vaultUrl, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.bw_outbox_auto), Modifier.weight(1f))
                    Switch(checked = id !in state.connections.bitwardenManualUpload, onCheckedChange = state::autoUploadBitwarden, enabled = !state.busy)
                }
                if (pending.any { it.requiresPasswordLogin } || account.requiresReauthentication) {
                    Text(stringResource(Res.string.bw_outbox_auth_note), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                pending.forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceContainerLow,
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(item.draft.name, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                            if (item.wirePatch == null) TextButton(onClick = { discard = item }, enabled = !state.busy, colors = ButtonDefaults.textButtonColors(contentColor = colors.error)) { Text(stringResource(Res.string.delete)) }
                            else Text(stringResource(Res.string.providers_error_uncertain), Modifier.weight(1f), color = colors.error)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { state.flushBitwardenQueue(); review = false },
                enabled = !state.busy && pending.isNotEmpty(),
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(Res.string.providers_reload)) }
        },
        dismissButton = { TextButton(onClick = { review = false }) { Text(stringResource(Res.string.providers_cancel)) } },
    )
    discard?.let { item ->
        AlertDialog(
            onDismissRequest = { discard = null },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.delete)) },
            text = { Text(item.draft.name) },
            confirmButton = {
                Button(
                    onClick = { state.discardUnsentBitwarden(item.operationId); discard = null },
                    enabled = !state.busy,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                ) { Text(stringResource(Res.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { discard = null }) { Text(stringResource(Res.string.providers_cancel)) } },
        )
    }
}
