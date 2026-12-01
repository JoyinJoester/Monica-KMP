package com.monicapass.kmp.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Note
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wallet
import androidx.compose.ui.graphics.vector.ImageVector
import com.monicapass.kmp.presentation.LocalNavigationPolicy
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource

internal data class DestinationItem(
    val destination: VaultDestination,
    val fullLabel: StringResource,
    val shortLabel: StringResource,
    val icon: ImageVector,
)

private val destinationItems = listOf(
    DestinationItem(VaultDestination.VAULT_V2, Res.string.nav_v2_vault_short, Res.string.nav_v2_vault_short, MonicaIcons.Navigation.home),
    DestinationItem(VaultDestination.PASSWORDS, Res.string.nav_passwords, Res.string.nav_passwords_short, Icons.Default.Lock),
    DestinationItem(VaultDestination.AUTHENTICATOR, Res.string.nav_authenticator, Res.string.nav_authenticator_short, Icons.Default.Security),
    DestinationItem(VaultDestination.PASSKEY, Res.string.nav_passkey, Res.string.nav_passkey_short, MonicaIcons.Navigation.passkey),
    DestinationItem(VaultDestination.WALLET, Res.string.nav_card_wallet, Res.string.nav_card_wallet_short, Icons.Default.Wallet),
    DestinationItem(VaultDestination.NOTES, Res.string.nav_notes, Res.string.nav_notes_short, Icons.Default.Note),
    DestinationItem(VaultDestination.GENERATOR, Res.string.nav_generator, Res.string.nav_generator_short, Icons.Default.AutoAwesome),
    DestinationItem(VaultDestination.STEAM, Res.string.nav_steam, Res.string.nav_steam_short, SteamDockIcon),
    DestinationItem(VaultDestination.SEND, Res.string.nav_v2_send, Res.string.nav_v2_send, MonicaIcons.Navigation.send),
    DestinationItem(VaultDestination.SETTINGS, Res.string.nav_settings, Res.string.nav_settings_short, Icons.Default.Settings),
).associateBy(DestinationItem::destination)

internal fun localDestinationItems(destinations: List<VaultDestination>): List<DestinationItem> =
    destinations.map(LocalNavigationPolicy::dockDestination).distinct().mapNotNull(destinationItems::get)
