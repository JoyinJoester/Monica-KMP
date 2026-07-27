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
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private data class DestinationItem(
    val destination: VaultDestination,
    val fullLabel: StringResource,
    val shortLabel: StringResource,
    val icon: ImageVector,
)

private val destinationItems = listOf(
    DestinationItem(VaultDestination.VAULT_V2, Res.string.nav_v2_vault, Res.string.nav_v2_vault_short, MonicaIcons.Navigation.home),
    DestinationItem(VaultDestination.PASSWORDS, Res.string.nav_passwords, Res.string.nav_passwords_short, MonicaIcons.Navigation.passwords),
    DestinationItem(VaultDestination.AUTHENTICATOR, Res.string.nav_authenticator, Res.string.nav_authenticator_short, MonicaIcons.Navigation.authenticator),
    DestinationItem(VaultDestination.WALLET, Res.string.nav_card_wallet, Res.string.nav_card_wallet_short, MonicaIcons.Navigation.wallet),
    DestinationItem(VaultDestination.PASSKEY, Res.string.nav_passkey, Res.string.nav_passkey_short, MonicaIcons.Navigation.passkey),
    DestinationItem(VaultDestination.NOTES, Res.string.nav_notes, Res.string.nav_notes_short, MonicaIcons.Navigation.notes),
    DestinationItem(VaultDestination.SEND, Res.string.nav_v2_send, Res.string.nav_v2_send_short, MonicaIcons.Navigation.send),
    DestinationItem(VaultDestination.GENERATOR, Res.string.nav_generator, Res.string.nav_generator_short, MonicaIcons.Navigation.generator),
    DestinationItem(VaultDestination.STEAM, Res.string.nav_steam, Res.string.nav_steam_short, MonicaIcons.Navigation.steam),
    DestinationItem(VaultDestination.SETTINGS, Res.string.nav_settings, Res.string.nav_settings_short, MonicaIcons.Navigation.settings),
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
            val fullLabel = stringResource(item.fullLabel)
            NavigationBarItem(
                selected = current == item.destination,
                onClick = { onSelect(item.destination) },
                icon = { Icon(item.icon, contentDescription = fullLabel) },
                label = { Text(stringResource(item.shortLabel)) },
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
                val fullLabel = stringResource(item.fullLabel)
                NavigationRailItem(
                    selected = current == item.destination,
                    onClick = { onSelect(item.destination) },
                    icon = { Icon(item.icon, contentDescription = fullLabel) },
                    label = { Text(fullLabel) },
                    alwaysShowLabel = true,
                )
            }
        }
    }
}
