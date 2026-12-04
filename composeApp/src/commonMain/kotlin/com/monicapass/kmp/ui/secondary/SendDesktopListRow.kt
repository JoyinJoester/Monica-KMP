package com.monicapass.kmp.ui.secondary

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.send.BitwardenSendItem
import com.monicapass.kmp.ui.components.ExpressiveEmblem
import com.monicapass.kmp.ui.components.ExpressiveShapeTokens
import com.monicapass.kmp.ui.desktop.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.monicaFastEffectsSpec
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SendDesktopListRow(send: BitwardenSendItem, selected: Boolean, editable: Boolean,
    onOpen: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        when {
            selected -> colors.primaryContainer
            isDesktopUi && hovered -> colors.surfaceContainerHighest
            else -> colors.surfaceContainerHigh
        },
        monicaFastEffectsSpec(), label = "send_row_bg",
    )
    val borderColor by animateColorAsState(
        when {
            selected -> colors.primary.copy(alpha = 0.45f)
            isDesktopUi && hovered -> colors.outlineVariant.copy(alpha = 0.7f)
            else -> colors.outlineVariant.copy(alpha = 0.25f)
        },
        monicaFastEffectsSpec(), label = "send_row_border",
    )
    DesktopItemContextMenu(listOf(
        DesktopMenuAction(stringResource(Res.string.desktop_open_details), shortcut = DesktopMenuShortcut.OPEN, action = onOpen),
        DesktopMenuAction(stringResource(Res.string.pc_send_edit), shortcut = DesktopMenuShortcut.EDIT, enabled = editable, action = onEdit),
        DesktopMenuAction(stringResource(Res.string.delete), destructive = true, enabled = editable, action = onDelete),
    )) {
        Card(
            modifier = Modifier.fillMaxWidth().testTag("send-row-${send.id}")
                .desktopItemClickable(onClick = onOpen, onDoubleClick = if (editable) onEdit else null, interactionSource = interactions),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = containerColor),
            border = BorderStroke(1.dp, borderColor),
        ) {
            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ExpressiveEmblem(
                    polygon = ExpressiveShapeTokens.Squircle,
                    activePolygon = ExpressiveShapeTokens.Cookie6,
                    active = selected || (isDesktopUi && hovered),
                    size = 40.dp,
                    containerColor = if (selected) colors.primary else colors.secondaryContainer.copy(alpha = 0.75f),
                    contentColor = if (selected) colors.onPrimary else colors.onSecondaryContainer,
                ) { Icon(MonicaIcons.Navigation.send, null, Modifier.size(20.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(send.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(if (send.isTextType) Res.string.send_type_text else Res.string.send_type_file),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (send.disabled) Text(stringResource(Res.string.send_tag_disabled), style = MaterialTheme.typography.labelSmall)
                }
                Icon(MonicaIcons.Action.expandMore, null, tint = colors.onSurfaceVariant)
            }
        }
    }
}
