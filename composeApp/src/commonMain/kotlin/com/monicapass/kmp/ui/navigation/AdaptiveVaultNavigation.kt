package com.monicapass.kmp.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.monicapass.kmp.presentation.LocalNavigationPolicy
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultDestination
import org.jetbrains.compose.resources.stringResource

@Composable
fun CompactVaultNavigation(
    current: VaultDestination,
    destinations: List<VaultDestination>,
    onSelect: (VaultDestination) -> Unit,
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        localDestinationItems(destinations).forEachIndexed { index, item ->
            val fullLabel = stringResource(item.fullLabel)
            NavigationBarItem(
                selected = LocalNavigationPolicy.dockDestination(current) == item.destination,
                onClick = { onSelect(item.destination) },
                icon = { com.monicapass.kmp.ui.desktop.DesktopTooltip(if (com.monicapass.kmp.ui.desktop.isDesktopUi) "$fullLabel · Ctrl+${index + 1}" else fullLabel) {
                    Icon(item.icon, contentDescription = fullLabel)
                } },
                label = { Text(stringResource(item.shortLabel), maxLines = 2, overflow = TextOverflow.Clip) },
            )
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
            localDestinationItems(destinations).forEachIndexed { index, item ->
                val fullLabel = stringResource(item.fullLabel)
                NavigationRailItem(
                    selected = LocalNavigationPolicy.dockDestination(current) == item.destination,
                    onClick = { onSelect(item.destination) },
                    icon = { com.monicapass.kmp.ui.desktop.DesktopTooltip(if (com.monicapass.kmp.ui.desktop.isDesktopUi) "$fullLabel · Ctrl+${index + 1}" else fullLabel) {
                        Icon(item.icon, contentDescription = fullLabel)
                    } },
                    label = { Text(fullLabel, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    alwaysShowLabel = true,
                )
            }
        }
    }
}
