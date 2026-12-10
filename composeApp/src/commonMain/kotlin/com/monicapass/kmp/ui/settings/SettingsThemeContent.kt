package com.monicapass.kmp.ui.settings

import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsThemeContent(state: VaultAppState) {
    Text(stringResource(Res.string.local_settings_theme_detail), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (isDesktopUi) {
        val colors = MaterialTheme.colorScheme
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = DesktopExpressive.pane,
            color = colors.surfaceContainerLow,
            border = desktopCardBorder(),
        ) {
            val fontScale = LocalDensity.current.fontScale
            BoxWithConstraints(Modifier.fillMaxWidth().padding(14.dp)) {
                val modes = VaultThemeMode.entries
                val compact = fontScale > 1.3f || maxWidth < 380.dp
                if (compact) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        modes.forEach { mode ->
                            val selected = state.themeMode == mode
                            val modeIcon = when (mode) {
                                VaultThemeMode.SYSTEM -> MonicaIcons.Settings.brightnessAuto
                                VaultThemeMode.LIGHT -> MonicaIcons.Settings.lightMode
                                VaultThemeMode.DARK -> MonicaIcons.Settings.darkMode
                            }
                            ToggleButton(
                                checked = selected,
                                onCheckedChange = { if (it) state.updateThemeMode(mode) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                colors = ToggleButtonDefaults.colors(
                                    containerColor = colors.surfaceContainerHigh,
                                    contentColor = colors.onSurfaceVariant,
                                    checkedContainerColor = colors.secondaryContainer,
                                    checkedContentColor = colors.onSecondaryContainer,
                                ),
                            ) {
                                Icon(modeIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(themeModeLabel(mode), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    ) {
                        modes.forEachIndexed { index, mode ->
                            val selected = state.themeMode == mode
                            val modeIcon = when (mode) {
                                VaultThemeMode.SYSTEM -> MonicaIcons.Settings.brightnessAuto
                                VaultThemeMode.LIGHT -> MonicaIcons.Settings.lightMode
                                VaultThemeMode.DARK -> MonicaIcons.Settings.darkMode
                            }
                            ToggleButton(
                                checked = selected,
                                onCheckedChange = { if (it) state.updateThemeMode(mode) },
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                                shapes = when (index) {
                                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                },
                                colors = ToggleButtonDefaults.colors(
                                    containerColor = colors.surfaceContainerHigh,
                                    contentColor = colors.onSurfaceVariant,
                                    checkedContainerColor = colors.secondaryContainer,
                                    checkedContentColor = colors.onSecondaryContainer,
                                ),
                            ) {
                                Icon(modeIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(themeModeLabel(mode), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    } else {
        SettingsControlGroup(*VaultThemeMode.entries.map { mode ->
            val modeIcon = when (mode) {
                VaultThemeMode.SYSTEM -> MonicaIcons.Settings.brightnessAuto
                VaultThemeMode.LIGHT -> MonicaIcons.Settings.lightMode
                VaultThemeMode.DARK -> MonicaIcons.Settings.darkMode
            }
            val option: @Composable () -> Unit = {
                SettingsDetailItem(
                    icon = modeIcon,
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
    }
    Spacer(Modifier.height(12.dp))
    SettingsControlGroup({
    SettingsDetailItem(icon = MonicaIcons.Settings.contrast, title = stringResource(Res.string.oled_pure_black),
        subtitle = stringResource(Res.string.oled_pure_black_description), onClick = { state.updateOledPureBlackEnabled(!state.oledPureBlackEnabled) },
        checked = state.oledPureBlackEnabled, onCheckedChange = state::updateOledPureBlackEnabled)
    }, {
    SettingsDetailItem(icon = MonicaIcons.Settings.animation, title = stringResource(Res.string.reduce_animations),
        subtitle = stringResource(if (isDesktopUi) Res.string.desktop_reduce_motion_description else Res.string.reduce_animations_description), onClick = { state.updateReduceAnimations(!state.reduceAnimations) },
        checked = state.reduceAnimations, onCheckedChange = state::updateReduceAnimations)
    })

}

@Composable
internal fun themeModeLabel(mode: VaultThemeMode): String = stringResource(when (mode) {
    VaultThemeMode.SYSTEM -> Res.string.theme_system
    VaultThemeMode.LIGHT -> Res.string.theme_light
    VaultThemeMode.DARK -> Res.string.theme_dark
})
