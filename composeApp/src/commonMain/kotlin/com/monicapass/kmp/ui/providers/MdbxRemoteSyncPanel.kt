package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.SavedMdbxConnection
import com.monicapass.kmp.providers.webdav.WebDavPath
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MdbxRemoteSyncPanel(state: MdbxWorkspaceState, importReady: (SavedMdbxConnection) -> Unit) {
    if (!state.remoteSyncAvailable) return
    val binding = state.connection?.remoteSync
    var config by remember(state.connection?.location) { mutableStateOf(false) }
    val enabled = !state.busy && !state.recoveryBlocked && state.pendingOperations.isEmpty() &&
        state.treeIntent == null && state.passkeyIntent == null
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
        TextButton(onClick = { config = true }, enabled = enabled, modifier = Modifier.testTag("mdbx-remote-config")) {
            Text("WebDAV · " + stringResource(if (state.unlocked) Res.string.mdbx_sync_status_label else Res.string.mdbx_remote_copy))
        }
        if (binding != null) {
            TextButton(state::flushRemote, enabled = enabled, modifier = Modifier.testTag("mdbx-remote-now")) { Text(stringResource(Res.string.sync_now)) }
            when {
                state.remoteSyncRunning -> Text(stringResource(Res.string.sync_status_syncing_short))
                state.remoteSyncFailed -> Text(stringResource(Res.string.sync_status_failed_short), color = MaterialTheme.colorScheme.error)
                state.remoteReport != null -> state.remoteReport?.let {
                    Text(stringResource(Res.string.mdbx_remote_report, it.sent, it.received, it.blobs, it.conflicts, it.blocked),
                        style = MaterialTheme.typography.bodySmall)
                }
                binding.automatic -> Text(stringResource(Res.string.sync_status_pending_short), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (!config) return
    val accounts = state.remoteAccounts
    var accountId by remember(binding, accounts) { mutableStateOf(binding?.webDavId?.takeIf { id -> accounts.any { it.first == id } } ?: accounts.singleOrNull()?.first) }
    var path by remember(binding) { mutableStateOf(binding?.path.orEmpty()) }
    var auto by remember(binding) { mutableStateOf(binding?.automatic ?: true) }
    val valid = path.length <= 2048 && path == path.trim() && runCatching { WebDavPath(path).name.endsWith(".mdbx", true) }.getOrDefault(false)
    AlertDialog(onDismissRequest = { config = false }, title = { Text("WebDAV · " + stringResource(Res.string.mdbx_sync_status_label)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (accounts.isEmpty()) {
                Text(stringResource(Res.string.keepass_webdav_not_configured))
                TextButton(onClick = { config = false; state.hide() }) { Text(stringResource(Res.string.providers_title)) }
            } else {
                Text(stringResource(if (state.unlocked) Res.string.mdbx_remote_publish_hint else Res.string.mdbx_remote_copy_hint))
                Text(stringResource(Res.string.providers_saved))
                accounts.forEach { (id, label) ->
                    FilterChip(selected = id == accountId, onClick = { accountId = id }, label = { Text(label) })
                }
                OutlinedTextField(path, { path = it.take(2048) }, singleLine = true,
                    label = { Text(stringResource(Res.string.keepass_remote_path)) }, placeholder = { Text("vault/main.mdbx") },
                    modifier = Modifier.fillMaxWidth().testTag("mdbx-remote-path"))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.mdbx_remote_auto), Modifier.weight(1f))
                    Switch(auto, { auto = it })
                }
            }
        } }, dismissButton = { TextButton(onClick = { config = false }) { Text(stringResource(Res.string.providers_cancel)) } },
        confirmButton = { if (accounts.isNotEmpty()) TextButton(enabled = enabled && valid && accountId != null,
            onClick = {
                val id = accountId ?: return@TextButton
                config = false
                if (state.unlocked) state.configureRemote(id, path, auto) else state.importRemote(id, path, auto, importReady)
            }, modifier = Modifier.testTag("mdbx-remote-confirm")) { Text(stringResource(Res.string.confirm)) } })
}
