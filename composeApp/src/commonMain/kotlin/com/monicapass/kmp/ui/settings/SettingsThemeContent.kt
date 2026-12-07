package com.monicapass.kmp.ui.settings

import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SettingsThemeContent(state: VaultAppState) {
    Text(stringResource(Res.string.local_settings_theme_detail), style = MaterialTheme.typography.bodyMedium)
    SettingsControlGroup(*VaultThemeMode.entries.map { mode ->
        val option: @Composable () -> Unit = {
        SettingsDetailItem(
            icon = MonicaIcons.Navigation.settings,
            title = themeModeLabel(mode),
            subtitle = if (state.themeMode == mode) stringResource(Res.string.local_settings_selected) else "",
            onClick = { state.updateThemeMode(mode) },
            trailing = {
                if (state.themeMode == mode) {
                    Icon(MonicaIcons.Action.check, stringResource(Res.string.local_settings_selected), tint = MaterialTheme.colorScheme.primary)
                }
            },
        )
        }
        option
    }.toTypedArray())
    Spacer(androidx.compose.ui.Modifier.height(12.dp))
    SettingsControlGroup({
    SettingsDetailItem(icon = MonicaIcons.Field.security, title = stringResource(Res.string.oled_pure_black),
        subtitle = stringResource(Res.string.oled_pure_black_description), onClick = { state.updateOledPureBlackEnabled(!state.oledPureBlackEnabled) },
        checked = state.oledPureBlackEnabled, onCheckedChange = state::updateOledPureBlackEnabled)
    }, {
    SettingsDetailItem(icon = MonicaIcons.Action.sync, title = stringResource(Res.string.reduce_animations),
        subtitle = stringResource(if (com.monicapass.kmp.ui.desktop.isDesktopUi) Res.string.desktop_reduce_motion_description else Res.string.reduce_animations_description), onClick = { state.updateReduceAnimations(!state.reduceAnimations) },
        checked = state.reduceAnimations, onCheckedChange = state::updateReduceAnimations)
    })

}

@Composable
internal fun themeModeLabel(mode: VaultThemeMode): String = stringResource(when (mode) {
    VaultThemeMode.SYSTEM -> Res.string.theme_system
    VaultThemeMode.LIGHT -> Res.string.theme_light
    VaultThemeMode.DARK -> Res.string.theme_dark
})
