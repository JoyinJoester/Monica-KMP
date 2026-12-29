package com.monicapass.kmp.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.LocalNavigationPolicy
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.all_navigation_items
import monica_kmp.composeapp.generated.resources.plugin_toolbox
import org.jetbrains.compose.resources.stringResource

@Composable
fun CompactVaultNavigation(
    current: VaultDestination,
    destinations: List<VaultDestination>,
    onToolbox: (() -> Unit)? = null,
    onSelect: (VaultDestination) -> Unit,
) {
    if (isDesktopUi) {
        CompactDesktopDock(
            current = LocalNavigationPolicy.dockDestination(current),
            items = localDestinationItems(destinations),
            onToolbox = onToolbox,
            onSelect = onSelect,
        )
        return
    }
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        localDestinationItems(destinations).forEach { item ->
            val fullLabel = stringResource(item.fullLabel)
            NavigationBarItem(
                selected = LocalNavigationPolicy.dockDestination(current) == item.destination,
                onClick = { onSelect(item.destination) },
                icon = { Icon(item.icon, contentDescription = fullLabel) },
                label = { Text(stringResource(item.shortLabel), maxLines = 2, overflow = TextOverflow.Clip) },
            )
        }
    }
}

@Composable
private fun CompactDesktopDock(
    current: VaultDestination,
    items: List<DestinationItem>,
    onToolbox: (() -> Unit)?,
    onSelect: (VaultDestination) -> Unit,
) {
    if (items.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainer) {
        Column {
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DesktopDestinationStrip(current, items, onSelect, Modifier.weight(1f))
                // Keep every configured destination within mouse and keyboard reach.
                DesktopDestinationMenu(current, items, onToolbox, onSelect)
            }
        }
    }
}

@Composable
private fun DesktopDestinationStrip(
    current: VaultDestination,
    items: List<DestinationItem>,
    onSelect: (VaultDestination) -> Unit,
    modifier: Modifier,
) {
    val measurer = rememberTextMeasurer(cacheSize = 16)
    val labelStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    BoxWithConstraints(modifier) {
        val gap = 4.dp
        val density = LocalDensity.current
        val minimum = 64.dp * density.fontScale.coerceIn(1f, 1.5f)
        val capacity = ((maxWidth + gap) / (minimum + gap)).toInt().coerceIn(1, items.size)
        val selected = items.firstOrNull { it.destination == current }
        val visible = if (selected != null && items.indexOf(selected) >= capacity) {
            items.take(capacity - 1) + selected
        } else items.take(capacity)
        val slot = with(density) {
            val available = constraints.maxWidth - gap.roundToPx() * (capacity - 1)
            (available / capacity).toDp().coerceIn(0.dp, 120.dp)
        }
        val labelWidth = with(density) { slot.roundToPx() - 2 * 6.dp.roundToPx() }
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            visible.forEach { item ->
                key(item.destination) {
                    val fullLabel = stringResource(item.fullLabel)
                    val label = if (measurer.measure(fullLabel, labelStyle).size.width <= labelWidth) {
                        fullLabel
                    } else {
                        stringResource(item.shortLabel)
                    }
                    val selected = item.destination == current
                    DesktopDestinationTab(
                        item = item,
                        fullLabel = fullLabel,
                        label = label,
                        labelStyle = labelStyle,
                        selected = selected,
                        onClick = { onSelect(item.destination) },
                        modifier = Modifier.width(slot),
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopDestinationTab(
    item: DestinationItem,
    fullLabel: String,
    label: String,
    labelStyle: TextStyle,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    DesktopTooltip(fullLabel) {
        Column(
            modifier = modifier
                .heightIn(min = 56.dp)
                .clip(MaterialTheme.shapes.medium)
                .selectable(selected, role = Role.Tab, onClick = onClick)
                .semantics { contentDescription = fullLabel }
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        ) {
            Box(
                modifier = Modifier.size(48.dp, 28.dp).background(
                    if (selected) colors.secondaryContainer else Color.Transparent,
                    CircleShape,
                ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    item.icon, contentDescription = null, modifier = Modifier.size(22.dp),
                    tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                )
            }
            Text(
                text = label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clearAndSetSemantics {},
                style = labelStyle,
                color = if (selected) colors.onSurface else colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DesktopDestinationMenu(
    current: VaultDestination,
    items: List<DestinationItem>,
    onToolbox: (() -> Unit)?,
    onSelect: (VaultDestination) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val label = stringResource(Res.string.all_navigation_items)
    Box {
        DesktopTooltip(label) {
            FilledTonalIconButton(onClick = { expanded = true }, modifier = Modifier.size(48.dp).testTag("compact-navigation-all")) {
                Icon(MonicaIcons.Action.grid, contentDescription = label)
            }
        }
        MonicaDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            style = MonicaMenuStyle.CHOICE,
            modifier = Modifier.selectableGroup(),
        ) {
            if (onToolbox != null) {
                MonicaDropdownMenuItem(
                    modifier = Modifier.testTag("dock_toolbox"),
                    text = { Text(stringResource(Res.string.plugin_toolbox)) },
                    leadingIcon = { Icon(Icons.Default.Extension, null) },
                    onClick = {
                        expanded = false
                        onToolbox()
                    },
                )
                HorizontalDivider()
            }
            items.forEach { item ->
                MonicaDropdownMenuItem(
                    modifier = Modifier.testTag("compact-navigation-${item.destination}"),
                    text = { Text(stringResource(item.fullLabel)) },
                    leadingIcon = { Icon(item.icon, contentDescription = null) },
                    selected = item.destination == current,
                    onClick = {
                        expanded = false
                        onSelect(item.destination)
                    },
                )
            }
        }
    }
}

@Composable
fun ExpandedVaultNavigation(
    current: VaultDestination,
    destinations: List<VaultDestination>,
    onSelect: (VaultDestination) -> Unit,
) {
    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
        ) {
            localDestinationItems(destinations).forEach { item ->
                val fullLabel = stringResource(item.fullLabel)
                NavigationRailItem(
                    selected = LocalNavigationPolicy.dockDestination(current) == item.destination,
                    onClick = { onSelect(item.destination) },
                    icon = { Icon(item.icon, contentDescription = fullLabel) },
                    label = { Text(fullLabel, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    alwaysShowLabel = true,
                )
            }
        }
    }
}
