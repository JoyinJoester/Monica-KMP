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
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.SavedMdbxConnection
import com.monicapass.kmp.providers.webdav.WebDavPath
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun mdbxRemoteSyncActionEnabled(state: MdbxWorkspaceState): Boolean =
    !state.busy && !state.recoveryBlocked && state.pendingOperations.isEmpty() &&
        state.treeIntent == null && state.passkeyIntent == null

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxRemoteSyncPanel(state: MdbxWorkspaceState, importReady: (SavedMdbxConnection) -> Unit) {
    if (!state.remoteSyncAvailable) return
    val binding = state.connection?.remoteSync
    var config by remember(state.connection?.location) { mutableStateOf(false) }
    val enabled = mdbxRemoteSyncActionEnabled(state)
    val colors = MaterialTheme.colorScheme
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        NativeToolChip(
            label = "WebDAV · " + stringResource(if (state.unlocked) Res.string.mdbx_sync_status_label else Res.string.mdbx_remote_copy),
            onClick = { config = true },
            icon = MonicaIcons.Action.sync,
            enabled = enabled,
            modifier = Modifier.testTag("mdbx-remote-config"),
        )
        if (binding != null) {
            NativeToolChip(
                label = stringResource(Res.string.sync_now),
                onClick = state::flushRemote,
                icon = MonicaIcons.Action.refresh,
                enabled = enabled,
                emphasized = true,
                modifier = Modifier.testTag("mdbx-remote-now"),
            )
            when {
                state.remoteSyncRunning -> NativeBadgePill(
                    label = stringResource(Res.string.sync_status_syncing_short),
                    containerColor = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                )
                state.remoteSyncFailed -> NativeBadgePill(
                    label = stringResource(Res.string.sync_status_failed_short),
                    containerColor = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                )
                state.remoteReport != null -> state.remoteReport?.let {
                    NativeBadgePill(
                        label = stringResource(Res.string.mdbx_remote_report, it.sent, it.received, it.blobs, it.conflicts, it.blocked),
                        containerColor = colors.surfaceContainerHigh,
                        contentColor = colors.onSurfaceVariant,
                    )
                }
                binding.automatic -> NativeBadgePill(
                    label = stringResource(Res.string.sync_status_pending_short),
                    containerColor = colors.surfaceContainerHigh,
                    contentColor = colors.onSurfaceVariant,
                )
            }
        }
    }
    if (!config) return
    MdbxRemoteSyncDialog(
        state = state,
        onDismiss = { config = false },
        importReady = importReady,
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxRemoteSyncDialog(
    state: MdbxWorkspaceState,
    onDismiss: () -> Unit,
    importReady: (SavedMdbxConnection) -> Unit,
) {
    val binding = state.connection?.remoteSync
    val enabled = mdbxRemoteSyncActionEnabled(state)
    val colors = MaterialTheme.colorScheme
    val accounts = state.remoteAccounts
    var accountId by remember(binding, accounts) { mutableStateOf(binding?.webDavId?.takeIf { id -> accounts.any { it.first == id } } ?: accounts.singleOrNull()?.first) }
    var path by remember(binding) { mutableStateOf(binding?.path.orEmpty()) }
    var auto by remember(binding) { mutableStateOf(binding?.automatic ?: true) }
    val valid = path.length <= 2048 && path == path.trim() && runCatching { WebDavPath(path).name.endsWith(".mdbx", true) }.getOrDefault(false)
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text("WebDAV · " + stringResource(Res.string.mdbx_sync_status_label)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (accounts.isEmpty()) {
                    Text(stringResource(Res.string.keepass_webdav_not_configured), style = MaterialTheme.typography.bodyMedium)
                    FilledTonalButton(onClick = { onDismiss(); state.hide() }, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(Res.string.providers_title))
                    }
                } else {
                    Text(stringResource(if (state.unlocked) Res.string.mdbx_remote_publish_hint else Res.string.mdbx_remote_copy_hint),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    Text(stringResource(Res.string.providers_saved), style = MaterialTheme.typography.labelLarge, color = colors.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        accounts.forEach { (id, label) ->
                            ExpressiveFilterChip(
                                selected = id == accountId,
                                onClick = { accountId = id },
                                label = { Text(label) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = path,
                        onValueChange = { path = it.take(2048) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        label = { Text(stringResource(Res.string.keepass_remote_path)) },
                        placeholder = { Text("vault/main.mdbx") },
                        modifier = Modifier.fillMaxWidth().testTag("mdbx-remote-path"),
                    )
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceContainerLow,
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(Res.string.mdbx_remote_auto), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Switch(auto, { auto = it })
                        }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.providers_cancel)) } },
        confirmButton = {
            if (accounts.isNotEmpty()) Button(
                enabled = enabled && valid && accountId != null,
                shapes = ButtonDefaults.shapes(),
                onClick = {
                    val id = accountId ?: return@Button
                    onDismiss()
                    if (state.unlocked) state.configureRemote(id, path, auto) else state.importRemote(id, path, auto, importReady)
                },
                modifier = Modifier.testTag("mdbx-remote-confirm"),
            ) { Text(stringResource(Res.string.confirm)) }
        },
    )
}
