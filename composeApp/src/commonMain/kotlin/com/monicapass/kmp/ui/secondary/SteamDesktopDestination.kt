package com.monicapass.kmp.ui.secondary

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.platform.rememberDesktopEditorValue

@Composable
internal fun SteamDesktopDestination(state: VaultAppState, modifier: Modifier = Modifier) {
    var online by rememberDesktopEditorValue("shell.steam.online", state.desktopSessionVersion) { mutableStateOf(false) }
    if ((online || state.steamNativeSource != null) && state.steamOnlineAvailable) SteamVaultScreen(state, modifier,
        onLocal = { state.leaveSteamSources(); online = false; state.searchQuery = "" })
    else LocalSteamGuardScreen(state, modifier, onOnline = { online = true; state.searchQuery = "" })
}
