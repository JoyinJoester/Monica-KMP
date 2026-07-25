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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.icons.MonicaIcons

private data class DestinationItem(
    val destination: VaultDestination,
    val fullLabel: String,
    val shortLabel: String,
    val icon: ImageVector,
)

private val destinationItems = listOf(
    DestinationItem(VaultDestination.VAULT_V2, "密码库", "密码库", MonicaIcons.Navigation.home),
    DestinationItem(VaultDestination.PASSWORDS, "密码", "密码", MonicaIcons.Navigation.passwords),
    DestinationItem(VaultDestination.AUTHENTICATOR, "验证器", "验证", MonicaIcons.Navigation.authenticator),
    DestinationItem(VaultDestination.WALLET, "卡包", "卡包", MonicaIcons.Navigation.wallet),
    DestinationItem(VaultDestination.PASSKEY, "通行密钥", "通行", MonicaIcons.Navigation.passkey),
    DestinationItem(VaultDestination.NOTES, "笔记", "笔记", MonicaIcons.Navigation.notes),
    DestinationItem(VaultDestination.SEND, "发送", "发送", MonicaIcons.Navigation.send),
    DestinationItem(VaultDestination.GENERATOR, "生成器", "生成", MonicaIcons.Navigation.generator),
    DestinationItem(VaultDestination.STEAM, "Steam", "Steam", MonicaIcons.Navigation.steam),
    DestinationItem(VaultDestination.SETTINGS, "设置", "设置", MonicaIcons.Navigation.settings),
)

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
        destinations.mapNotNull { destination -> destinationItems.firstOrNull { it.destination == destination } }.forEach { item ->
            NavigationBarItem(
                selected = current == item.destination,
                onClick = { onSelect(item.destination) },
                icon = { Icon(item.icon, contentDescription = item.fullLabel) },
                label = { Text(item.shortLabel) },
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
            destinations.mapNotNull { destination -> destinationItems.firstOrNull { it.destination == destination } }.forEach { item ->
                NavigationRailItem(
                    selected = current == item.destination,
                    onClick = { onSelect(item.destination) },
                    icon = { Icon(item.icon, contentDescription = item.fullLabel) },
                    label = { Text(item.fullLabel) },
                    alwaysShowLabel = true,
                )
            }
        }
    }
}
