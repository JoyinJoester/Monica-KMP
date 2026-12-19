package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.vaultRowFeedback
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.send.BitwardenSendItem
import com.monicapass.kmp.ui.components.vaultRowColor
import com.monicapass.kmp.ui.components.vaultRowShape
import com.monicapass.kmp.ui.components.vaultSelectionMark
import com.monicapass.kmp.ui.desktop.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SendDesktopListRow(send: BitwardenSendItem, selected: Boolean, editable: Boolean,
    onOpen: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    DesktopItemContextMenu(listOf(
        DesktopMenuAction(stringResource(Res.string.desktop_open_details), shortcut = DesktopMenuShortcut.OPEN, action = onOpen),
        DesktopMenuAction(stringResource(Res.string.pc_send_edit), shortcut = DesktopMenuShortcut.EDIT, enabled = editable, action = onEdit),
        DesktopMenuAction(stringResource(Res.string.delete), destructive = true, enabled = editable, action = onDelete),
    )) {
        Card(
            modifier = Modifier.fillMaxWidth().vaultRowFeedback(interactions).testTag("send-row-${send.id}")
                .desktopItemClickable(desktopInteractionSource = interactions, onClick = onOpen, onDoubleClick = if (editable) onEdit else null),
            shape = vaultRowShape(selected),
            colors = CardDefaults.cardColors(containerColor = vaultRowColor(selected, hovered)),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().vaultSelectionMark(selected).padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
                    contentColor = if (selected) colors.onPrimaryContainer else colors.primary,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(MonicaIcons.Navigation.send, null, Modifier.size(19.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        send.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) colors.onSecondaryContainer else colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        itemVerticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            stringResource(if (send.isTextType) Res.string.send_type_text else Res.string.send_type_file),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (selected) colors.onSecondaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
                        )
                        if (send.disabled) Surface(shape = CircleShape, color = colors.errorContainer, contentColor = colors.onErrorContainer) {
                            Text(stringResource(Res.string.send_tag_disabled), Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Icon(MonicaIcons.Navigation.forward, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            }
        }
    }
}
