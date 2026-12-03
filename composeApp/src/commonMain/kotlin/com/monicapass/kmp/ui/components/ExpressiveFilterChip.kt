package com.monicapass.kmp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Shared with the Android filter design: relaxed outline at rest, tighter tonal selection. */
@Composable
internal fun ExpressiveFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    animated: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    selectionRole: androidx.compose.ui.semantics.Role = androidx.compose.ui.semantics.Role.Checkbox,
) {
    val desktopCell = LocalFilterCellWidth.current
    if (desktopCell != androidx.compose.ui.unit.Dp.Unspecified) {
        DesktopFilterOption(desktopCell, selected, enabled, modifier, onClick, label, selectionRole)
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val radius by animateDpAsState(if (selected || pressed) 12.dp else 20.dp,
        if (animated) spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow) else snap())
    val colors = MaterialTheme.colorScheme
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val background by animateColorAsState(when {
        selected -> colors.secondaryContainer
        hovered || pressed -> colors.surfaceContainerHighest
        else -> colors.surfaceContainer
    },
        if (animated) tween(160) else snap())
    val borderColor = when {
        focused -> colors.primary
        selected -> Color.Transparent
        hovered -> colors.outlineVariant.copy(alpha = 0.65f)
        else -> colors.outlineVariant.copy(alpha = 0.36f)
    }
    FilterChip(selected = selected, onClick = onClick, label = label, modifier = modifier,
        enabled = enabled, interactionSource = interaction, shape = RoundedCornerShape(radius), leadingIcon = leadingIcon,
        border = FilterChipDefaults.filterChipBorder(enabled, selected,
            borderColor = borderColor,
            selectedBorderColor = borderColor,
            borderWidth = 1.dp, selectedBorderWidth = 1.dp),
        colors = FilterChipDefaults.filterChipColors(containerColor = background, selectedContainerColor = background,
            labelColor = colors.onSurfaceVariant, iconColor = colors.onSurfaceVariant,
            selectedLabelColor = colors.onSecondaryContainer, selectedLeadingIconColor = colors.onSecondaryContainer))
}
