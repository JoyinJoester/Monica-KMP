package com.monicapass.kmp.ui.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.monicapass.kmp.presentation.LocalNavigationPolicy
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.desktop.LocalDesktopDetailOnly
import com.monicapass.kmp.ui.secondary.GeneratorVaultScreen
import com.monicapass.kmp.ui.secondary.NoteVaultScreen
import com.monicapass.kmp.ui.secondary.LocalSteamGuardScreen
import com.monicapass.kmp.ui.secondary.WalletVaultScreen
import com.monicapass.kmp.ui.settings.SettingsScreen
import com.monicapass.kmp.ui.settings.SettingsNavigationState

@Composable
internal fun LocalDestinationContent(state: VaultAppState, modifier: Modifier = Modifier, settingsNavigation: SettingsNavigationState) {
    val page = state.navigationPolicy.resolveRoute(state.currentDestination)
    val catalog = com.monicapass.kmp.providers.NativeItemPage.entries.firstOrNull { it.name == page.name && page != VaultDestination.VAULT_V2 }
    if (catalog != null && !isDesktopUi) Column(modifier.fillMaxSize()) {
        // A provider switch unmounts the destination. Offer it only from the list, never over a local draft.
        if (!state.isSecondaryEditorOpen && state.secondaryDetailItemId == null && state.passkeyDetailItemId == null &&
            !state.desktopWorkspace.hasUnsavedChanges && state.providers.sourceTiles().isNotEmpty()) NativeCatalogPane(state.providers, catalog)
        LocalPageBody(state, page, Modifier.fillMaxWidth().weight(1f), settingsNavigation)
    } else if (catalog != null && isDesktopUi) {
        val pageContent = remember(state, page, settingsNavigation) {
            movableContentOf<Modifier> { paneModifier -> LocalPageBody(state, page, paneModifier, settingsNavigation) }
        }
        val record = state.currentNativeRecord
        if (record == null) pageContent(modifier)
        else com.monicapass.kmp.ui.desktop.DesktopMasterDetail(
            modifier = modifier,
            list = { paneModifier ->
                CompositionLocalProvider(LocalDesktopDetailOnly provides true) { pageContent(paneModifier) }
            },
            detail = { paneModifier -> com.monicapass.kmp.ui.providers.MonicaNativeRecordPane(state, record, paneModifier) },
        )
    } else LocalPageBody(state, page, modifier, settingsNavigation)
}

@Composable
private fun LocalPageBody(state: VaultAppState, page: VaultDestination, modifier: Modifier, settingsNavigation: SettingsNavigationState) {
    when (page) {
        VaultDestination.AUTHENTICATOR -> com.monicapass.kmp.ui.secondary.AuthenticatorVaultScreen(state, modifier)
        VaultDestination.PASSKEY -> com.monicapass.kmp.ui.secondary.PasskeyVaultScreen(state, modifier)
        VaultDestination.NOTES -> NoteVaultScreen(state, modifier)
        VaultDestination.WALLET -> WalletVaultScreen(state, modifier)
        VaultDestination.GENERATOR -> GeneratorVaultScreen(state, modifier)
        VaultDestination.STEAM -> com.monicapass.kmp.ui.secondary.SteamDesktopDestination(state, modifier)
        VaultDestination.SETTINGS -> SettingsScreen(state, modifier, settingsNavigation)
        VaultDestination.SEND -> com.monicapass.kmp.ui.secondary.SendVaultScreen(state, modifier)
        VaultDestination.VAULT_V2 -> com.monicapass.kmp.ui.secondary.VaultV2Screen(state, modifier)
        VaultDestination.PASSWORDS -> Unit
    }
}
