package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.BorderStroke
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
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(if (com.monicapass.kmp.ui.desktop.isDesktopUi) 22.dp else 24.dp),
        border = if (com.monicapass.kmp.ui.desktop.isDesktopUi) BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.24f)) else null,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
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
    label: String, value: String, protected: Boolean = false, copyable: Boolean = true,
) {
    com.monicapass.kmp.ui.components.SensitiveDetailField(label, value, hidden = protected && value.isNotEmpty(),
        modifier = Modifier.testTag("password_detail_field_$label"), copyable = copyable && value.isNotEmpty())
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
    PasswordDetailSurface(
        title = stringResource(Res.string.password_history_title),
        actions = {
            Box {
                IconButton(onClick = { menuExpanded = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options)) }
                MonicaDropdownMenu(menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    MonicaDropdownMenuItem(
                        text = { Text(stringResource(Res.string.clear_password_history)) },
                        onClick = { menuExpanded = false; clearConfirmation = true },
                        leadingIcon = { Icon(MonicaIcons.Action.delete, null, tint = MaterialTheme.colorScheme.error) })
                }
            }
        },
    ) {
        Text(stringResource(Res.string.password_history_description), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        history.sortedByDescending(VaultPasswordHistoryEntry::lastUsedAtEpochMillis).forEachIndexed { index, item ->
            Surface(
                shape = RoundedCornerShape(topStart = if (index == 0) 20.dp else 4.dp,
                    topEnd = if (index == 0) 20.dp else 4.dp,
                    bottomStart = if (index == history.lastIndex) 20.dp else 4.dp,
                    bottomEnd = if (index == history.lastIndex) 20.dp else 4.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (index == 0) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                                Text(stringResource(Res.string.password_history_latest), Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelMedium)
                            }
                            Text(stringResource(Res.string.password_history_last_used, passwordTimestampLabel(item.lastUsedAtEpochMillis)),
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { deleteId = item.id }) {
                            Icon(MonicaIcons.Action.delete, stringResource(Res.string.delete), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (item.password.isEmpty()) Text(stringResource(Res.string.password_history_unavailable),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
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

@Composable
internal fun PasswordDestructiveDialog(title: String, message: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, shape = RoundedCornerShape(32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = { Icon(MonicaIcons.Action.delete, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(title) }, text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

internal expect fun passwordTimestampLabel(epochMillis: Long, dateOnly: Boolean = false): String
