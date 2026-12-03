package com.monicapass.kmp.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import com.monicapass.kmp.ui.desktop.desktopPointerHand
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.monicaFastEffectsSpec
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
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.components.ConnectedFieldGroup
import com.monicapass.kmp.ui.components.connectedFieldShape
import com.monicapass.kmp.ui.icons.MonicaIcons

@Composable
internal fun SettingsControlGroup(vararg rows: @Composable () -> Unit) = ConnectedFieldGroup(*rows)

/** Android SettingsSubpageRow: the whole row owns one action and large-font controls stack. */
@Composable
internal fun SettingsControlRow(icon: ImageVector, title: String, subtitle: String,
    onClick: () -> Unit = {}, enabled: Boolean = true, checked: Boolean? = null,
    onCheckedChange: (Boolean) -> Unit = {}, selected: Boolean? = null, modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        when {
            selected == true -> colors.secondaryContainer
            isDesktopUi && hovered && enabled -> colors.surfaceContainerHigh
            else -> colors.surfaceContainer
        },
        monicaFastEffectsSpec(), label = "settings_control_bg",
    )
    val action = when {
        checked != null -> Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
        selected != null -> Modifier.selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
        else -> Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    }
    Surface(
        Modifier.fillMaxWidth().hoverable(interactions, enabled = enabled).desktopPointerHand(enabled),
        shape = connectedFieldShape(RoundedCornerShape(24.dp)),
        color = containerColor,
        border = if (isDesktopUi && hovered && enabled) BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f)) else null,
    ) {
        BoxWithConstraints(modifier.fillMaxWidth().then(action).padding(16.dp)) {
            val stack = checked != null && (LocalDensity.current.fontScale > 1.3f || maxWidth < 280.dp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(icon, null, Modifier.size(24.dp), tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.bodyLarge)
                    if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (stack) Switch(checked == true, onCheckedChange = null, enabled = enabled,
                        modifier = Modifier.align(Alignment.End).padding(top = 8.dp))
                }
                if (!stack) when {
                    checked != null -> Switch(checked, onCheckedChange = null, enabled = enabled)
                    selected != null -> RadioButton(selected, onClick = null, enabled = enabled)
                    trailing != null -> trailing()
                    else -> Icon(MonicaIcons.Navigation.forward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
