package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.send.BitwardenSendItem
import com.monicapass.kmp.ui.desktop.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SendDesktopListRow(send: BitwardenSendItem, selected: Boolean, editable: Boolean,
    onOpen: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    DesktopItemContextMenu(listOf(
        DesktopMenuAction(stringResource(Res.string.desktop_open_details), shortcut = DesktopMenuShortcut.OPEN, action = onOpen),
        DesktopMenuAction(stringResource(Res.string.pc_send_edit), shortcut = DesktopMenuShortcut.EDIT, enabled = editable, action = onEdit),
        DesktopMenuAction(stringResource(Res.string.delete), destructive = true, enabled = editable, action = onDelete),
    )) {
        Card(modifier = Modifier.fillMaxWidth().testTag("send-row-${send.id}")
            .desktopItemClickable(onClick = onOpen, onDoubleClick = if (editable) onEdit else null),
            colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(MonicaIcons.Navigation.send, null, Modifier.size(24.dp))
                Column(Modifier.weight(1f)) {
                    Text(send.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(if (send.isTextType) Res.string.send_type_text else Res.string.send_type_file),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (send.disabled) Text(stringResource(Res.string.send_tag_disabled), style = MaterialTheme.typography.labelSmall)
                }
                Icon(MonicaIcons.Action.expandMore, null)
            }
        }
    }
}
