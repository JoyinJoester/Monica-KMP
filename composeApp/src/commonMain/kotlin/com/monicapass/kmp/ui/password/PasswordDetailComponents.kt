package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultPasswordHistoryEntry
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Original DetailCardSurface: one quiet surface per information section. */
@Composable
internal fun PasswordDetailSurface(
    title: String? = null,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = if (desktop) 20.dp else 18.dp, vertical = if (desktop) 16.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (desktop) 10.dp else 14.dp),
        ) {
            if (title != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.primary)
                actions()
            }
            content()
        }
    }
}

@Composable
internal fun PasswordDetailField(
    label: String,
    value: String,
    protected: Boolean = false,
    copyable: Boolean = true,
    showLabel: Boolean = true,
    trailingAction: ActionStripItem? = null,
    valueAtCopy: (() -> String)? = null,
) {
    com.monicapass.kmp.ui.components.SensitiveDetailField(
        label = label,
        value = value,
        hidden = protected && value.isNotEmpty(),
        modifier = Modifier.testTag("password_detail_field_$label"),
        copyable = copyable && value.isNotEmpty(),
        showLabel = showLabel,
        trailingAction = trailingAction,
        valueAtCopy = valueAtCopy,
    )
}

@Composable
internal fun PasswordHistorySection(
    history: List<VaultPasswordHistoryEntry>,
    onDelete: (String) -> Unit,
    onClear: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    var clearConfirmation by remember { mutableStateOf(false) }
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    PasswordDetailSurface(
        title = stringResource(Res.string.password_history_title),
        actions = {
            Box {
                DesktopTooltip(stringResource(Res.string.more_options)) {
                    IconButton(onClick = { menuExpanded = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options)) }
                }
                MonicaDropdownMenu(menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    MonicaDropdownMenuItem(
                        text = { Text(stringResource(Res.string.clear_password_history)) },
                        onClick = { menuExpanded = false; clearConfirmation = true },
                        leadingIcon = { Icon(MonicaIcons.Action.delete, null, tint = colors.error) })
                }
            }
        },
    ) {
        Text(stringResource(Res.string.password_history_description), style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant)
        history.sortedByDescending(VaultPasswordHistoryEntry::lastUsedAtEpochMillis).forEachIndexed { index, item ->
            Surface(
                shape = if (desktop) RoundedCornerShape(14.dp) else RoundedCornerShape(
                    topStart = if (index == 0) 20.dp else 4.dp,
                    topEnd = if (index == 0) 20.dp else 4.dp,
                    bottomStart = if (index == history.lastIndex) 20.dp else 4.dp,
                    bottomEnd = if (index == history.lastIndex) 20.dp else 4.dp,
                ),
                color = if (desktop) colors.surfaceContainer else colors.surfaceContainerHighest,
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (index == 0) Surface(shape = CircleShape, color = colors.primaryContainer) {
                                Text(stringResource(Res.string.password_history_latest), Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = colors.onPrimaryContainer)
                            }
                            Text(stringResource(Res.string.password_history_last_used, passwordTimestampLabel(item.lastUsedAtEpochMillis)),
                                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        }
                        DesktopTooltip(stringResource(Res.string.delete)) {
                            IconButton(onClick = { deleteId = item.id }) {
                                Icon(MonicaIcons.Action.delete, stringResource(Res.string.delete), tint = colors.error)
                            }
                        }
                    }
                    if (item.password.isEmpty()) Text(stringResource(Res.string.password_history_unavailable),
                        color = colors.onSurfaceVariant)
                    else PasswordDetailField(stringResource(Res.string.password), item.password, protected = true)
                }
            }
        }
    }
    if (deleteId != null || clearConfirmation) {
        val clearing = clearConfirmation
        PasswordDestructiveDialog(
            title = stringResource(if (clearing) Res.string.clear_password_history_title else Res.string.delete_password_history_entry_title),
            message = stringResource(if (clearing) Res.string.clear_password_history_message else Res.string.delete_password_history_entry_message),
            confirm = stringResource(if (clearing) Res.string.clear_password_history else Res.string.delete),
            onDismiss = { deleteId = null; clearConfirmation = false },
            onConfirm = {
                if (clearing) onClear() else deleteId?.let(onDelete)
                deleteId = null; clearConfirmation = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PasswordDestructiveDialog(title: String, message: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = if (desktop) DesktopExpressive.dialog else RoundedCornerShape(32.dp),
        containerColor = colors.surfaceContainerHigh,
        icon = { Icon(MonicaIcons.Action.delete, null, tint = colors.error) },
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            if (desktop) {
                Button(
                    onClick = onConfirm,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                ) { Text(confirm) }
            } else {
                TextButton(onClick = onConfirm) { Text(confirm, color = colors.error) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

internal expect fun passwordTimestampLabel(epochMillis: Long, dateOnly: Boolean = false): String
