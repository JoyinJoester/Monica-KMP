package com.monicapass.kmp.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.monicapass.kmp.presentation.LocalNavigationPolicy
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.secondary.GeneratorVaultScreen
import com.monicapass.kmp.ui.secondary.NoteVaultScreen
import com.monicapass.kmp.ui.secondary.LocalSteamGuardScreen
import com.monicapass.kmp.ui.secondary.WalletVaultScreen
import com.monicapass.kmp.ui.settings.SettingsScreen

@Composable
internal fun LocalDestinationContent(state: VaultAppState, modifier: Modifier = Modifier) {
    when (state.navigationPolicy.resolveRoute(state.currentDestination)) {
        VaultDestination.AUTHENTICATOR -> com.monicapass.kmp.ui.secondary.AuthenticatorVaultScreen(state, modifier)
        VaultDestination.PASSKEY -> com.monicapass.kmp.ui.secondary.PasskeyVaultScreen(state, modifier)
        VaultDestination.NOTES -> NoteVaultScreen(state, modifier)
        VaultDestination.WALLET -> WalletVaultScreen(state, modifier)
        VaultDestination.GENERATOR -> GeneratorVaultScreen(state, modifier)
        VaultDestination.STEAM -> com.monicapass.kmp.ui.secondary.SteamDesktopDestination(state, modifier)
        VaultDestination.SETTINGS -> SettingsScreen(state, modifier)
        VaultDestination.SEND -> com.monicapass.kmp.ui.secondary.SendVaultScreen(state, modifier)
        VaultDestination.PASSWORDS, VaultDestination.VAULT_V2 -> Unit
    }
}
