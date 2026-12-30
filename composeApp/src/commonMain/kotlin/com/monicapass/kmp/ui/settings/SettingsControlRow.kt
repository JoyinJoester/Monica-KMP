package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.interaction.collectIsFocusedAsState
import com.monicapass.kmp.ui.components.selectionBadgeShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.components.ConnectedFieldGroup
import com.monicapass.kmp.ui.components.connectedFieldShape
import com.monicapass.kmp.ui.components.rowMarker
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.icons.MonicaIcons

@Composable
internal fun SettingsControlGroup(vararg rows: @Composable () -> Unit) = ConnectedFieldGroup(*rows)

/** Android SettingsSubpageRow: the whole row owns one action and large-font controls stack. */
@Composable
internal fun SettingsControlRow(icon: ImageVector, title: String, subtitle: String,
    onClick: () -> Unit = {}, enabled: Boolean = true, checked: Boolean? = null,
    onCheckedChange: (Boolean) -> Unit = {}, selected: Boolean? = null, modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val isSelected = selected == true
    val motion = desktopMotionEnabled()
    val targetContainer = when {
            isSelected -> colors.secondaryContainer
            isDesktopUi && (hovered || focused) && enabled -> colors.surfaceContainerHigh
            else -> colors.surfaceContainerLow
        }
    val animatedContainer by animateColorAsState(
        targetContainer,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "settings_control_row_bg",
    )
    val container = if (motion) animatedContainer else targetContainer
    val badgeBg = when {
        isSelected -> colors.primary
        checked == true && isDesktopUi -> colors.primaryContainer
        else -> colors.surfaceContainerHigh
    }
    val badgeTint = when {
        isSelected -> colors.onPrimary
        checked == true && isDesktopUi -> colors.onPrimaryContainer
        enabled -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val titleColor = if (isSelected) colors.onSecondaryContainer else colors.onSurface
    val subtitleColor = if (isSelected) colors.onSecondaryContainer.copy(alpha = 0.78f) else colors.onSurfaceVariant
    val action = when {
        checked != null -> Modifier.toggleable(interactionSource = source, indication = null, value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
        selected != null -> Modifier.selectable(interactionSource = source, indication = null, selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
        else -> Modifier.clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
    }
    Surface(
        Modifier.fillMaxWidth().hoverable(source, enabled = enabled),
        shape = connectedFieldShape(RoundedCornerShape(if (isDesktopUi) 20.dp else 24.dp)),
        color = container,
    ) {
        val rowModifier = modifier.fillMaxWidth().rowMarker(source, enabled).then(action)
            .padding(horizontal = 14.dp, vertical = if (isDesktopUi) 10.dp else 16.dp)
        if (checked == null) {
            Box(rowModifier) {
                SettingsControlRowContent(
                    icon = icon,
                    title = title,
                    subtitle = subtitle,
                    enabled = enabled,
                    checked = null,
                    selected = selected,
                    isSelected = isSelected,
                    stack = false,
                    badgeBg = badgeBg,
                    badgeTint = badgeTint,
                    titleColor = titleColor,
                    subtitleColor = subtitleColor,
                    trailing = trailing,
                )
            }
        } else {
            val fontScale = LocalDensity.current.fontScale
            BoxWithConstraints(rowModifier) {
                val stack = if (isDesktopUi) maxWidth < 280.dp * fontScale.coerceAtLeast(1f)
                    else fontScale > 1.3f || maxWidth < 280.dp
                SettingsControlRowContent(
                    icon = icon,
                    title = title,
                    subtitle = subtitle,
                    enabled = enabled,
                    checked = checked,
                    selected = selected,
                    isSelected = isSelected,
                    stack = stack,
                    badgeBg = badgeBg,
                    badgeTint = badgeTint,
                    titleColor = titleColor,
                    subtitleColor = subtitleColor,
                    trailing = trailing,
                )
            }
        }
    }
}

@Composable
private fun SettingsControlRowContent(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    checked: Boolean?,
    selected: Boolean?,
    isSelected: Boolean,
    stack: Boolean,
    badgeBg: androidx.compose.ui.graphics.Color,
    badgeTint: androidx.compose.ui.graphics.Color,
    titleColor: androidx.compose.ui.graphics.Color,
    subtitleColor: androidx.compose.ui.graphics.Color,
    trailing: (@Composable () -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(
            modifier = Modifier.size(if (isDesktopUi) 34.dp else 38.dp),
            shape = if (isDesktopUi) selectionBadgeShape(isSelected || checked == true) else RoundedCornerShape(12.dp),
            color = badgeBg,
            contentColor = badgeTint,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(20.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = titleColor,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            )
            if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor)
            if (stack) Switch(checked == true, onCheckedChange = null, enabled = enabled,
                modifier = Modifier.align(Alignment.End).padding(top = 8.dp))
        }
        if (!stack) when {
            checked != null -> Switch(checked, onCheckedChange = null, enabled = enabled)
            selected != null -> RadioButton(selected, onClick = null, enabled = enabled)
            trailing != null -> trailing()
            else -> Icon(MonicaIcons.Navigation.forward, null, tint = if (isSelected) colors.onSecondaryContainer else colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}
