package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.AutomaticBackupState
import com.monicapass.kmp.providers.backup.BackupStatus
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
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
    if (isDesktopUi) {
        DesktopAutomaticBackupPanel(
            state = state,
            account = account,
            status = status,
            canConfigure = canConfigure,
            onEdit = { editing = true },
        )
    } else {
        val colors = MaterialTheme.colorScheme
        NativeDetailSectionCard(
            title = stringResource(Res.string.providers_auto_title),
            icon = MonicaIcons.Action.sync,
            modifier = Modifier.testTag("auto-backup-panel"),
            headerTrailing = {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (config.enabled) colors.secondaryContainer else colors.surfaceContainerHigh,
                    contentColor = if (config.enabled) colors.onSecondaryContainer else colors.onSurfaceVariant,
                ) {
                    Text(
                        stringResource(status),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp).testTag("auto-backup-status"),
                    )
                }
            },
        ) {
            if (config.enabled) {
                Text(stringResource(Res.string.providers_auto_schedule, config.intervalHours, config.keepCount), style = MaterialTheme.typography.bodyMedium)
            }
            if (config.enabled || config.pending != null) {
                Text("/" + config.directory, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalButton(
                    onClick = { editing = true },
                    enabled = canConfigure && !state.busy && account != null && config.pending == null,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("auto-backup-settings"),
                ) { Text(stringResource(Res.string.providers_auto_settings)) }
                if (config.enabled || config.pending != null) {
                    OutlinedButton(
                        onClick = state::runNow,
                        enabled = !state.busy,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.testTag("auto-backup-now"),
                    ) { Text(stringResource(Res.string.providers_auto_now)) }
                }
                if (config.enabled) {
                    TextButton(
                        onClick = state::disable,
                        enabled = !state.busy,
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                        modifier = Modifier.testTag("auto-backup-disable"),
                    ) { Text(stringResource(Res.string.providers_auto_stop)) }
                }
            }
        }
    }
    if (editing) {
        AutomaticBackupEditorDialog(
            state = state,
            account = account,
            directory = directory,
            canConfigure = canConfigure,
            onDismiss = { editing = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DesktopAutomaticBackupPanel(
    state: AutomaticBackupState,
    account: WebDavAccount?,
    status: StringResource,
    canConfigure: Boolean,
    onEdit: () -> Unit,
) {
    val config = state.config
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val isErrorTone = state.failed || config.status in setOf(BackupStatus.CONFLICT, BackupStatus.AUTHENTICATION, BackupStatus.FAILED)
    val isWarningTone = !isErrorTone && config.status in setOf(BackupStatus.RETRY, BackupStatus.REVIEW, BackupStatus.RETENTION)
    val isActiveTone = !isErrorTone && !isWarningTone && (state.busy || config.enabled)

    val statusContainer: Color = when {
        isErrorTone -> colors.errorContainer
        isWarningTone -> colors.tertiaryContainer
        isActiveTone -> colors.secondaryContainer
        else -> colors.surfaceContainerHigh
    }
    val statusContent: Color = when {
        isErrorTone -> colors.onErrorContainer
        isWarningTone -> colors.onTertiaryContainer
        isActiveTone -> colors.onSecondaryContainer
        else -> colors.onSurfaceVariant
    }
    val iconContainer: Color = when {
        isErrorTone -> colors.errorContainer
        isWarningTone -> colors.tertiaryContainer
        config.enabled -> colors.primaryContainer
        else -> colors.surfaceContainerHigh
    }
    val iconContent: Color = when {
        isErrorTone -> colors.onErrorContainer
        isWarningTone -> colors.onTertiaryContainer
        config.enabled -> colors.onPrimaryContainer
        else -> colors.primary
    }

    val statusBadge: @Composable () -> Unit = {
        Surface(
            shape = CircleShape,
            color = statusContainer,
            contentColor = statusContent,
        ) {
            Text(
                text = stringResource(status),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp).testTag("auto-backup-status"),
            )
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth().testTag("auto-backup-panel"),
        shape = DesktopExpressive.pane,
        color = colors.surfaceContainerLow,
        border = desktopCardBorder(),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stackStatus = maxWidth < 380.dp || fontScale > 1.25f
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = if (stackStatus) Alignment.Top else Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(36.dp),
                        shape = RoundedCornerShape(11.dp),
                        color = iconContainer,
                        contentColor = iconContent,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(MonicaIcons.Action.sync, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.providers_auto_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        if (stackStatus) {
                            statusBadge()
                        }
                    }
                    if (!stackStatus) {
                        statusBadge()
                    }
                }

                if (config.enabled || config.pending != null) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceContainer,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (config.enabled) {
                                Text(
                                    text = stringResource(Res.string.providers_auto_schedule, config.intervalHours, config.keepCount),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.onSurface,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = MonicaIcons.Action.folder,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = colors.onSurfaceVariant,
                                )
                                Text(
                                    text = "/" + config.directory,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = FontFamily.Monospace,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onEdit,
                        enabled = canConfigure && !state.busy && account != null && config.pending == null,
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("auto-backup-settings"),
                    ) {
                        Icon(MonicaIcons.Settings.tune, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(Res.string.providers_auto_settings))
                    }
                    if (config.enabled || config.pending != null) {
                        OutlinedButton(
                            onClick = state::runNow,
                            enabled = !state.busy,
                            shapes = ButtonDefaults.shapes(),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("auto-backup-now"),
                        ) {
                            Icon(MonicaIcons.Action.sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.providers_auto_now))
                        }
                    }
                    if (config.enabled) {
                        TextButton(
                            onClick = state::disable,
                            enabled = !state.busy,
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                            modifier = Modifier.testTag("auto-backup-disable"),
                        ) { Text(stringResource(Res.string.providers_auto_stop)) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AutomaticBackupEditorDialog(
    state: AutomaticBackupState,
    account: WebDavAccount?,
    directory: WebDavPath,
    canConfigure: Boolean,
    onDismiss: () -> Unit,
) {
    val config = state.config
    val colors = MaterialTheme.colorScheme
    var hours by remember { mutableStateOf(config.intervalHours.toString()) }
    var keep by remember { mutableStateOf(config.keepCount.toString()) }
    val h = hours.toIntOrNull()
    val k = keep.toIntOrNull()
    val hoursValid = h in 1..168
    val keepValid = k in 1..30
    val canSave = hoursValid && keepValid && account != null && canConfigure && !state.busy && config.pending == null

    if (!isDesktopUi) {
        AlertDialog(
            onDismissRequest = onDismiss,
            shape = DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.providers_auto_title)) },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(Res.string.providers_auto_notice), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    Text("/" + directory.value, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                    OutlinedTextField(
                        hours, { if (it.length <= 3 && it.all(Char::isDigit)) hours = it },
                        singleLine = true, shape = RoundedCornerShape(16.dp),
                        label = { Text(stringResource(Res.string.providers_auto_hours)) },
                        modifier = Modifier.fillMaxWidth().testTag("auto-backup-hours"),
                    )
                    OutlinedTextField(
                        keep, { if (it.length <= 2 && it.all(Char::isDigit)) keep = it },
                        singleLine = true, shape = RoundedCornerShape(16.dp),
                        label = { Text(stringResource(Res.string.providers_auto_keep)) },
                        modifier = Modifier.fillMaxWidth().testTag("auto-backup-keep"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { account?.let { state.configure(it, directory, h!!, k!!) }; onDismiss() },
                    enabled = canSave,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("auto-backup-confirm"),
                ) { Text(stringResource(Res.string.providers_save)) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.providers_cancel)) } },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DesktopExpressive.dialog,
        containerColor = colors.surfaceContainerHigh,
        title = {
            Text(
                text = stringResource(Res.string.providers_auto_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceContainer,
                    border = desktopCardBorder(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = MonicaIcons.Action.folder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = colors.primary,
                        )
                        Text(
                            text = "/" + directory.value,
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                OutlinedTextField(
                    value = hours,
                    onValueChange = { if (it.length <= 3 && it.all(Char::isDigit)) hours = it },
                    singleLine = true,
                    isError = hours.isNotEmpty() && !hoursValid,
                    shape = RoundedCornerShape(14.dp),
                    label = { Text(stringResource(Res.string.providers_auto_hours)) },
                    modifier = Modifier.fillMaxWidth().testTag("auto-backup-hours"),
                )
                OutlinedTextField(
                    value = keep,
                    onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) keep = it },
                    singleLine = true,
                    isError = keep.isNotEmpty() && !keepValid,
                    shape = RoundedCornerShape(14.dp),
                    label = { Text(stringResource(Res.string.providers_auto_keep)) },
                    modifier = Modifier.fillMaxWidth().testTag("auto-backup-keep"),
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceContainerLow,
                    border = desktopCardBorder(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = MonicaIcons.Settings.info,
                            contentDescription = null,
                            modifier = Modifier.padding(top = 2.dp).size(16.dp),
                            tint = colors.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(Res.string.providers_auto_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { account?.let { state.configure(it, directory, h!!, k!!) }; onDismiss() },
                enabled = canSave,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("auto-backup-confirm"),
            ) {
                Icon(MonicaIcons.Action.save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(Res.string.providers_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.providers_cancel))
            }
        },
    )
}
