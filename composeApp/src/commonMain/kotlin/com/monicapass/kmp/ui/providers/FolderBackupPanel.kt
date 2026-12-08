package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.FolderBackupState
import com.monicapass.kmp.providers.backup.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun FolderBackupPanel(state: FolderBackupState) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag("folder-backup-open")) { Text(stringResource(Res.string.kmp_folder_backups)) }
    if (open) FolderBackupDialog(state) { open = false }
}

@Composable
internal fun FolderBackupDialog(state: FolderBackupState, onDismiss: () -> Unit) {
    val cfg = state.config
    var editing by remember { mutableStateOf(false) }
    var abandon by remember { mutableStateOf(false) }
    var version by remember { mutableStateOf<FolderBackupVersion?>(null) }
    var password by remember(version, editing) { mutableStateOf("") }
    var confirmation by remember(editing) { mutableStateOf("") }
    var hours by remember(editing) { mutableStateOf(cfg.hours.toString()) }
    var keep by remember(editing) { mutableStateOf(cfg.keep.toString()) }
    var onChange by remember(editing) { mutableStateOf(cfg.onChange) }
    fun close() { if (!state.busy) { state.clearSelection(); onDismiss() } }
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = ::close,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.kmp_folder_backups)) },
        text = { Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val status = when {
                state.failed -> Res.string.providers_auto_failed
                state.busy -> Res.string.providers_auto_running
                cfg.status == BackupStatus.RETENTION -> Res.string.providers_auto_retention
                cfg.pending != null -> Res.string.providers_auto_review
                !cfg.enabled -> Res.string.providers_auto_disabled
                cfg.status == BackupStatus.COMPLETE -> Res.string.providers_auto_complete
                cfg.status == BackupStatus.RETRY -> Res.string.providers_auto_failed
                else -> Res.string.providers_auto_waiting
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                color = colors.surfaceContainerLow,
                border = com.monicapass.kmp.ui.desktop.desktopCardBorder(),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(status), style = MaterialTheme.typography.titleSmall, color = colors.primary)
                    (state.destination ?: cfg.target)?.let {
                        Text(it.label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    if (cfg.enabled) {
                        Text(stringResource(Res.string.providers_auto_schedule, cfg.hours, cfg.keep), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
            when {
                abandon -> Text(stringResource(Res.string.kmp_folder_leave))
                version != null -> {
                    Text(version!!.name, style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(Res.string.providers_restore_warning), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    state.review?.let { Text(stringResource(Res.string.kmp_folder_preview, it.records)) }
                    OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                        label = { Text(stringResource(Res.string.zip_backup_password_label)) },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(), enabled = state.review == null)
                }
                editing -> {
                    Text(stringResource(Res.string.zip_backup_password_desc), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    FilledTonalButton(onClick = state::choose, enabled = !state.busy) { Text(stringResource(Res.string.folder_select_folder)) }
                    OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                        label = { Text(stringResource(Res.string.zip_backup_password_label)) },
                        singleLine = true, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(confirmation, { confirmation = it }, Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                        label = { Text(stringResource(Res.string.zip_backup_password_confirm_label)) },
                        singleLine = true, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(hours, { hours = it.take(3) }, Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                        label = { Text(stringResource(Res.string.providers_auto_hours)) }, singleLine = true)
                    OutlinedTextField(keep, { keep = it.take(2) }, Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                        label = { Text(stringResource(Res.string.providers_auto_keep)) }, singleLine = true)
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Checkbox(onChange, { onChange = it }); Text(stringResource(Res.string.kmp_folder_after_change)) }
                }
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { editing = true }, enabled = !state.busy && cfg.pending == null) { Text(stringResource(Res.string.providers_auto_settings)) }
                        if (cfg.enabled || cfg.pending != null) OutlinedButton(onClick = { state.tick(true) }, enabled = !state.busy) { Text(stringResource(Res.string.providers_auto_now)) }
                    }
                    if (cfg.enabled) TextButton(onClick = state::disable, enabled = !state.busy) { Text(stringResource(Res.string.providers_auto_stop), color = colors.error) }
                    if (cfg.status == BackupStatus.REVIEW && cfg.pending != null) TextButton(onClick = { abandon = true }) { Text(stringResource(Res.string.providers_auto_review)) }
                    cfg.versions.asReversed().forEach { item ->
                        Surface(
                            onClick = { state.clearSelection(); version = item },
                            enabled = !state.busy && cfg.pending == null,
                            modifier = Modifier.fillMaxWidth(),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                            color = colors.surfaceContainerLow,
                            border = com.monicapass.kmp.ui.desktop.desktopCardBorder(),
                        ) {
                            Text(item.name, Modifier.padding(horizontal = 14.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        } }, confirmButton = {
            when {
                abandon -> TextButton(onClick = { state.leaveUnverified(); abandon = false }, enabled = !state.busy) { Text(stringResource(Res.string.confirm)) }
                version != null -> TextButton(onClick = {
                    state.review?.let { state.restore(it, password) } ?: state.preview(version!!, password)
                }, enabled = password.isNotBlank() && !state.busy) { Text(stringResource(if (state.review == null) Res.string.details else Res.string.providers_restore)) }
                editing -> TextButton(onClick = { state.configure(password, hours.toInt(), keep.toInt(), onChange); editing = false },
                    enabled = !state.busy && (state.destination ?: cfg.target) != null && password.length >= 8 && password == confirmation &&
                        hours.toIntOrNull() in 1..168 && keep.toIntOrNull() in 1..30) { Text(stringResource(Res.string.providers_save)) }
                else -> TextButton(onClick = ::close) { Text(stringResource(Res.string.close)) }
            }
        }, dismissButton = { if (version != null || editing || abandon) TextButton(onClick = {
            state.clearSelection(); version = null; editing = false; abandon = false
        }, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } })
}
