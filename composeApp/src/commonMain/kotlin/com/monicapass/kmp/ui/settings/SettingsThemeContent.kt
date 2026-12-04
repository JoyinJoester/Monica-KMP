package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.desktop.desktopPointerHand
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsThemeContent(state: VaultAppState) {
    Text(stringResource(Res.string.local_settings_theme_detail), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val modes = VaultThemeMode.entries
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        modes.forEachIndexed { index, mode ->
            SegmentedButton(
                selected = state.themeMode == mode,
                onClick = { state.updateThemeMode(mode) },
                shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                modifier = Modifier.desktopPointerHand(),
            ) {
                Text(themeModeLabel(mode), maxLines = 1)
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    SettingsControlGroup({
        SettingsDetailItem(icon = MonicaIcons.Field.security, title = stringResource(Res.string.oled_pure_black),
            subtitle = stringResource(Res.string.oled_pure_black_description), onClick = { state.updateOledPureBlackEnabled(!state.oledPureBlackEnabled) },
            checked = state.oledPureBlackEnabled, onCheckedChange = state::updateOledPureBlackEnabled)
    }, {
        SettingsDetailItem(icon = MonicaIcons.Action.sync, title = stringResource(Res.string.reduce_animations),
            subtitle = stringResource(Res.string.reduce_animations_description), onClick = { state.updateReduceAnimations(!state.reduceAnimations) },
            checked = state.reduceAnimations, onCheckedChange = state::updateReduceAnimations)
    })
}

@Composable
internal fun themeModeLabel(mode: VaultThemeMode): String = stringResource(when (mode) {
    VaultThemeMode.SYSTEM -> Res.string.theme_system
    VaultThemeMode.LIGHT -> Res.string.theme_light
    VaultThemeMode.DARK -> Res.string.theme_dark
})
