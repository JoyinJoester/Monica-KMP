package com.monicapass.kmp.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.isDesktopUi

/** Official Material chip with M3E corner morph; a desktop filter panel supplies tonal chips and rows instead. */
@Composable
internal fun ExpressiveFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    animated: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    selectionRole: androidx.compose.ui.semantics.Role = androidx.compose.ui.semantics.Role.Checkbox,
) {
    val desktopLayout = LocalFilterLayout.current
    if (desktopLayout != null) {
        DesktopFilterOption(
            layout = desktopLayout,
            selected = selected,
            enabled = enabled,
            modifier = modifier,
            onClick = onClick,
            label = label,
            role = selectionRole,
            leadingIcon = leadingIcon,
            trailingContent = trailingIcon,
        )
        return
    }
    val colors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    val motion = desktop && animated && desktopMotionEnabled()
    val targetRadius = if (selected) DesktopExpressive.chipRadiusSelected else DesktopExpressive.chipRadiusIdle
    val animatedRadius by animateDpAsState(
        targetValue = targetRadius,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "ExpressiveChipRadius",
    )
    val chipShape = if (desktop) RoundedCornerShape(if (motion) animatedRadius else targetRadius) else FilterChipDefaults.shape
    MaterialTheme(motionScheme = if (animated) MaterialTheme.motionScheme else com.monicapass.kmp.ui.ReducedMaterialMotion) {
        FilterChip(
            selected = selected,
            onClick = onClick,
            label = label,
            modifier = modifier,
            enabled = enabled,
            shape = chipShape,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            colors = if (desktop) FilterChipDefaults.filterChipColors(
                containerColor = colors.surfaceContainerLow,
                labelColor = colors.onSurfaceVariant,
                iconColor = colors.onSurfaceVariant,
                selectedContainerColor = colors.secondaryContainer,
                selectedLabelColor = colors.onSecondaryContainer,
                selectedLeadingIconColor = colors.primary,
                selectedTrailingIconColor = colors.onSecondaryContainer,
            ) else FilterChipDefaults.filterChipColors(),
            border = if (desktop) FilterChipDefaults.filterChipBorder(
                enabled = enabled,
                selected = selected,
                borderColor = colors.outlineVariant.copy(alpha = 0.28f),
                selectedBorderColor = Color.Transparent,
            ) else FilterChipDefaults.filterChipBorder(enabled = enabled, selected = selected),
        )
    }
}
