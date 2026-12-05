package com.monicapass.kmp.ui.components

import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.monicapass.kmp.ui.desktop.isDesktopUi

/** Official Material chip; a desktop filter panel supplies tonal chips and rows instead. */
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
    MaterialTheme(motionScheme = if (animated) MaterialTheme.motionScheme else com.monicapass.kmp.ui.ReducedMaterialMotion) {
        FilterChip(
            selected = selected,
            onClick = onClick,
            label = label,
            modifier = modifier,
            enabled = enabled,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            colors = if (desktop) FilterChipDefaults.filterChipColors(
                containerColor = colors.surfaceContainerHigh,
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
                borderColor = colors.outlineVariant.copy(alpha = 0.24f),
                selectedBorderColor = Color.Transparent,
            ) else FilterChipDefaults.filterChipBorder(enabled = enabled, selected = selected),
        )
    }
}
