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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.SavedMdbxConnection
import com.monicapass.kmp.providers.mdbx.MdbxSyncStatus
import com.monicapass.kmp.providers.webdav.WebDavPath
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal val MdbxWorkspaceState.remoteLabel: String get() = when {
    connection?.remoteSync?.webDavId?.startsWith("onedrive:") == true -> "OneDrive"
    remoteAccounts.any { it.first.startsWith("onedrive:") } -> "WebDAV / OneDrive"
    else -> "WebDAV"
}

@Composable
internal fun mdbxRemoteMessage(state: MdbxWorkspaceState, includeCounts: Boolean = false): String {
    if (state.remoteSyncRunning) return stringResource(Res.string.sync_status_syncing_short)
    val report = state.remoteReport
    val counts = report?.let {
        stringResource(Res.string.mdbx_remote_report, it.sent, it.received, it.blobs, it.conflicts, it.blocked)
    }
    val status = when (state.remoteStatus) {
        MdbxSyncStatus.LOCAL_SAVED -> stringResource(Res.string.mdbx_sync_local_saved)
        MdbxSyncStatus.UNCONFIRMED -> stringResource(Res.string.mdbx_sync_unconfirmed)
        MdbxSyncStatus.CONFLICT -> stringResource(Res.string.sync_status_conflict_full)
        MdbxSyncStatus.MISSING_BLOB -> stringResource(Res.string.mdbx_sync_missing_blob)
        MdbxSyncStatus.BLOCKED -> stringResource(Res.string.mdbx_sync_blocked)
        MdbxSyncStatus.AUTH_REQUIRED -> stringResource(Res.string.webdav_error_auth_failed)
        MdbxSyncStatus.UNAVAILABLE -> stringResource(Res.string.sync_status_failed_short)
        MdbxSyncStatus.VERIFIED -> stringResource(Res.string.mdbx_sync_verified)
        MdbxSyncStatus.PENDING -> stringResource(Res.string.sync_status_pending_short)
        null -> return counts ?: stringResource(Res.string.sync_status_pending_short)
    }
    return if (includeCounts && counts != null) "$status\n$counts" else status
}

internal fun mdbxRemoteSyncActionEnabled(state: MdbxWorkspaceState): Boolean = state.remoteActionsEnabled

private fun MdbxWorkspaceState.disconnectableConnection(): SavedMdbxConnection? =
    connection?.takeIf { unlocked && !identityRecovery && !explicitlyReadOnly && it.remoteSync != null }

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
            label = state.remoteLabel + " · " + stringResource(if (state.unlocked) Res.string.mdbx_sync_status_label else Res.string.mdbx_remote_copy),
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
            if (state.remoteSyncRunning || state.remoteStatus != null || state.remoteReport != null || binding.automatic) {
                val warning = state.remoteSyncFailed && !state.remoteSyncRunning
                NativeBadgePill(
                    label = mdbxRemoteMessage(state),
                    containerColor = if (warning) colors.errorContainer else colors.surfaceContainerHigh,
                    contentColor = if (warning) colors.onErrorContainer else colors.onSurfaceVariant,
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
    val connection = state.connection
    val binding = connection?.remoteSync
    val boundConnection = state.disconnectableConnection()
    val enabled = mdbxRemoteSyncActionEnabled(state)
    val colors = MaterialTheme.colorScheme
    val accounts = state.remoteAccounts
    var accountId by remember(connection?.location, binding, accounts) {
        val selected = if (binding == null) accounts.singleOrNull()?.first
        else binding.webDavId.takeIf { id -> accounts.any { it.first == id } }
        mutableStateOf(selected)
    }
    var path by remember(connection?.location, binding) { mutableStateOf(binding?.path.orEmpty()) }
    var auto by remember(connection?.location, binding) { mutableStateOf(binding?.automatic ?: true) }
    var pendingDisconnect by remember(boundConnection) { mutableStateOf<SavedMdbxConnection?>(null) }
    val confirmTarget = pendingDisconnect?.takeIf { it === boundConnection }
    val valid = path.length <= 2048 && path == path.trim() && runCatching { WebDavPath(path).name.endsWith(".mdbx", true) }.getOrDefault(false)

    if (confirmTarget != null) {
        val confirmBinding = confirmTarget.remoteSync!!
        MdbxRemoteDisconnectConfirmDialog(
            vaultName = confirmTarget.name,
            boundAccountLabel = accounts.firstOrNull { it.first == confirmBinding.webDavId }?.second,
            boundPath = confirmBinding.path,
            enabled = enabled,
            onCancel = { pendingDisconnect = null },
            onConfirm = {
                val current = state.disconnectableConnection()
                pendingDisconnect = null
                if (mdbxRemoteSyncActionEnabled(state) && current === confirmTarget) {
                    state.disconnectRemote(confirmTarget)
                    onDismiss()
                }
            },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(state.remoteLabel + " · " + stringResource(Res.string.mdbx_sync_status_label)) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (accounts.isEmpty()) {
                    Text(stringResource(Res.string.keepass_webdav_not_configured), style = MaterialTheme.typography.bodyMedium)
                    FilledTonalButton(
                        onClick = { onDismiss(); state.hide() },
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.heightIn(min = 40.dp),
                    ) {
                        Text(stringResource(Res.string.providers_title))
                    }
                } else {
                    Text(
                        stringResource(if (state.unlocked) Res.string.mdbx_remote_publish_hint else Res.string.mdbx_remote_copy_hint)
                            .replace("WebDAV", if (accountId?.startsWith("onedrive:") == true) "OneDrive" else state.remoteLabel),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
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
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(stringResource(Res.string.mdbx_remote_auto), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Switch(auto, { auto = it })
                        }
                    }
                }
                if (boundConnection != null) {
                    val boundBinding = boundConnection.remoteSync!!
                    val boundAccountLabel = accounts.firstOrNull { it.first == boundBinding.webDavId }?.second
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.28f))
                    MdbxSyncReviewCard(
                        vaultName = boundConnection.name,
                        accountName = boundAccountLabel,
                        path = boundBinding.path,
                        status = mdbxRemoteMessage(state, includeCounts = true),
                        warning = state.remoteSyncFailed && !state.remoteSyncRunning,
                        enabled = enabled && boundAccountLabel != null,
                        onCheck = { state.recheckRemote(boundConnection) },
                    )
                    FilledTonalButton(
                        onClick = { pendingDisconnect = boundConnection },
                        enabled = enabled,
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.errorContainer,
                            contentColor = colors.onErrorContainer,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("mdbx-remote-disconnect"),
                    ) {
                        Icon(MonicaIcons.Action.linkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.mdbx_remote_disconnect))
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
                    if (state.connection !== connection || !state.remoteActionsEnabled) return@Button
                    onDismiss()
                    if (connection != null) state.configureRemote(id, path, auto, connection)
                    else state.importRemote(id, path, auto, importReady)
                },
                modifier = Modifier.testTag("mdbx-remote-confirm"),
            ) { Text(stringResource(Res.string.confirm)) }
        },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MdbxRemoteDisconnectConfirmDialog(
    vaultName: String,
    boundAccountLabel: String?,
    boundPath: String,
    enabled: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onCancel,
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(Res.string.mdbx_remote_disconnect)) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(Res.string.mdbx_remote_disconnect_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                MdbxRemoteBindingTargetCard(
                    vaultName = vaultName,
                    boundAccountLabel = boundAccountLabel,
                    boundPath = boundPath,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(Res.string.providers_cancel))
            }
        },
        confirmButton = {
            Button(
                enabled = enabled,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.error,
                    contentColor = colors.onError,
                ),
                onClick = onConfirm,
                modifier = Modifier.testTag("mdbx-remote-disconnect-confirm"),
            ) {
                Icon(MonicaIcons.Action.linkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(Res.string.confirm))
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MdbxRemoteBindingTargetCard(
    vaultName: String,
    boundAccountLabel: String?,
    boundPath: String,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = if (isDesktopUi) DesktopExpressive.banner else RoundedCornerShape(16.dp),
        color = colors.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (vaultName.isNotBlank() || !boundAccountLabel.isNullOrBlank()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (vaultName.isNotBlank()) {
                        Text(
                            text = vaultName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                    }
                    if (!boundAccountLabel.isNullOrBlank()) {
                        NativeBadgePill(
                            label = boundAccountLabel,
                            containerColor = colors.surfaceContainerHigh,
                            contentColor = colors.onSurfaceVariant,
                            icon = MonicaIcons.Action.sync,
                        )
                    }
                }
            }
            Text(
                text = stringResource(Res.string.keepass_remote_path),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = MonicaIcons.Action.folder,
                    contentDescription = null,
                    modifier = Modifier.padding(top = 2.dp).size(16.dp),
                    tint = colors.primary,
                )
                Text(
                    text = boundPath,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
