package com.monicapass.kmp.ui.navigation

import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun StandaloneSettingsMenu(state: VaultAppState) {
    if (!state.shouldAutoHideBottomNavigation) return
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options)) }
        MonicaDropdownMenu(expanded, { expanded = false }) {
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.nav_settings)) },
                leadingIcon = { Icon(MonicaIcons.Navigation.settings, null) },
                onClick = { expanded = false; state.selectDestination(VaultDestination.SETTINGS) })
        }
    }
}
