package com.monicapass.kmp.ui.components

import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Official Material chip; a desktop filter panel supplies tonal toggle tiles instead. */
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
    val desktopCell = LocalFilterCellWidth.current
    if (desktopCell != androidx.compose.ui.unit.Dp.Unspecified) {
        DesktopFilterOption(desktopCell, selected, enabled, modifier, onClick, label, selectionRole, leadingIcon)
        return
    }
    MaterialTheme(motionScheme = if (animated) MaterialTheme.motionScheme else com.monicapass.kmp.ui.ReducedMaterialMotion) {
        FilterChip(selected = selected, onClick = onClick, label = label, modifier = modifier,
            enabled = enabled, leadingIcon = leadingIcon, trailingIcon = trailingIcon)
    }
}
