package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.AutomaticBackupState
import com.monicapass.kmp.providers.backup.BackupStatus
import com.monicapass.kmp.providers.webdav.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun AutomaticBackupPanel(state: AutomaticBackupState, account: WebDavAccount?, directory: WebDavPath, canConfigure: Boolean) {
    var editing by remember { mutableStateOf(false) }
    val config = state.config
    val status = when {
        state.failed -> Res.string.providers_auto_failed
        state.busy -> Res.string.providers_auto_running
        !config.enabled && config.pending == null -> Res.string.providers_auto_disabled
        config.status == BackupStatus.COMPLETE -> Res.string.providers_auto_complete
        config.status == BackupStatus.RETRY -> Res.string.providers_auto_retry
        config.status == BackupStatus.CONFLICT -> Res.string.providers_auto_conflict
        config.status == BackupStatus.AUTHENTICATION -> Res.string.providers_auto_auth
        config.status == BackupStatus.RETENTION -> Res.string.providers_auto_retention
        config.status in setOf(BackupStatus.REVIEW, BackupStatus.FAILED) -> Res.string.providers_auto_review
        config.enabled -> Res.string.providers_auto_waiting
        else -> Res.string.providers_auto_disabled
    }
    Column(Modifier.fillMaxWidth().testTag("auto-backup-panel"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(Res.string.providers_auto_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(status), Modifier.testTag("auto-backup-status"))
        if (config.enabled) Text(stringResource(Res.string.providers_auto_schedule, config.intervalHours, config.keepCount))
        if (config.enabled || config.pending != null) Text("/" + config.directory, style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { editing = true }, enabled = canConfigure && !state.busy && account != null && config.pending == null,
                modifier = Modifier.testTag("auto-backup-settings")) { Text(stringResource(Res.string.providers_auto_settings)) }
            if (config.enabled || config.pending != null) {
                TextButton(onClick = state::runNow, enabled = !state.busy, modifier = Modifier.testTag("auto-backup-now")) { Text(stringResource(Res.string.providers_auto_now)) }
            }
            if (config.enabled) TextButton(onClick = state::disable, enabled = !state.busy, modifier = Modifier.testTag("auto-backup-disable")) {
                Text(stringResource(Res.string.providers_auto_stop))
            }
        }
    }
    if (editing) {
        var hours by remember { mutableStateOf(config.intervalHours.toString()) }
        var keep by remember { mutableStateOf(config.keepCount.toString()) }
        val h = hours.toIntOrNull()
        val k = keep.toIntOrNull()
        AlertDialog(onDismissRequest = { editing = false }, title = { Text(stringResource(Res.string.providers_auto_title)) },
            text = { Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.providers_auto_notice))
                Text("/" + directory.value)
                OutlinedTextField(hours, { if (it.length <= 3 && it.all(Char::isDigit)) hours = it }, singleLine = true,
                    label = { Text(stringResource(Res.string.providers_auto_hours)) }, modifier = Modifier.testTag("auto-backup-hours"))
                OutlinedTextField(keep, { if (it.length <= 2 && it.all(Char::isDigit)) keep = it }, singleLine = true,
                    label = { Text(stringResource(Res.string.providers_auto_keep)) }, modifier = Modifier.testTag("auto-backup-keep"))
            } }, confirmButton = { TextButton(onClick = { account?.let { state.configure(it, directory, h!!, k!!) }; editing = false },
                enabled = h in 1..168 && k in 1..30 && account != null && canConfigure && !state.busy && config.pending == null,
                modifier = Modifier.testTag("auto-backup-confirm")) { Text(stringResource(Res.string.providers_save)) } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(Res.string.providers_cancel)) } })
    }
}
