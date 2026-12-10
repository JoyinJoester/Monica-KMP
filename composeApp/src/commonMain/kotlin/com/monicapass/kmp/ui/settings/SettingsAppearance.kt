package com.monicapass.kmp.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ColorSchemeOptionCard(
    scheme: VaultColorScheme,
    selected: Boolean,
    customColorSeeds: CustomColorSeeds,
    customPreview: androidx.compose.material3.ColorScheme?,
    onClick: () -> Unit,
) {
    val colors = colorSchemePreview(scheme)
    val schemeColors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val motion = desktopMotionEnabled()
    val targetBg = when {
        selected -> schemeColors.secondaryContainer
        desktop && hovered -> schemeColors.surfaceContainerHigh
        else -> schemeColors.surfaceContainerLow
    }
    val animatedBg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "color_scheme_card_bg",
    )
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().hoverable(interactionSource),
        shape = RoundedCornerShape(18.dp),
        border = when {
            selected -> BorderStroke(1.5.dp, schemeColors.primary.copy(alpha = 0.65f))
            desktop -> desktopCardBorder()
            else -> null
        },
        colors = CardDefaults.cardColors(
            containerColor = if (motion) animatedBg else targetBg,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (customPreview == null) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        colorSchemeLabel(scheme),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium,
                        color = if (selected) schemeColors.onSecondaryContainer else schemeColors.onSurface,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        colors.forEach { color ->
                            Surface(
                                modifier = Modifier.size(16.dp),
                                shape = CircleShape,
                                color = color,
                                border = androidx.compose.foundation.BorderStroke(0.5.dp, schemeColors.outlineVariant.copy(alpha = 0.45f)),
                            ) {}
                        }
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.size(60.dp),
                    shape = MaterialTheme.shapes.large,
                    color = customPreview.surfaceContainerLow,
                    border = androidx.compose.foundation.BorderStroke(1.dp, customPreview.outlineVariant.copy(alpha = 0.4f)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(6.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            listOf(customPreview.primary, customPreview.secondary, customPreview.tertiary).forEach { color ->
                                Surface(modifier = Modifier.size(8.dp), shape = CircleShape, color = color) {}
                            }
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            shape = CircleShape,
                            color = customPreview.primaryContainer,
                        ) {}
                        Surface(
                            modifier = Modifier.fillMaxWidth().height(1.dp),
                            color = customPreview.outlineVariant,
                        ) {}
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        colorSchemeLabel(scheme),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium,
                        color = if (selected) schemeColors.onSecondaryContainer else schemeColors.onSurface,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf(
                            customColorSeeds.primary,
                            customColorSeeds.secondary,
                            customColorSeeds.tertiary,
                            customColorSeeds.neutral,
                            customColorSeeds.neutralVariant,
                        ).forEach { argb ->
                            Surface(
                                modifier = Modifier.size(16.dp),
                                shape = CircleShape,
                                color = Color(argb),
                                border = androidx.compose.foundation.BorderStroke(0.5.dp, schemeColors.outlineVariant.copy(alpha = 0.45f)),
                            ) {}
                        }
                    }
                }
            }
            if (selected) Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.local_settings_selected), tint = schemeColors.primary)
        }
    }
}

internal fun colorSchemePreview(scheme: VaultColorScheme): List<Color> {
    val primary = when (scheme) {
        VaultColorScheme.DEFAULT -> Color(0xFF6650A4)
        VaultColorScheme.OCEAN_BLUE -> Color(0xFF00639A)
        VaultColorScheme.SUNSET_ORANGE -> Color(0xFF984900)
        VaultColorScheme.FOREST_GREEN -> Color(0xFF286C3A)
        VaultColorScheme.TECH_PURPLE -> Color(0xFF6750A4)
        VaultColorScheme.BLACK_MAMBA -> Color(0xFF303034)
        VaultColorScheme.GREY_STYLE -> Color(0xFF5E5A68)
        VaultColorScheme.WATER_LILIES -> Color(0xFF386675)
        VaultColorScheme.IMPRESSION_SUNRISE -> Color(0xFF914E48)
        VaultColorScheme.JAPANESE_BRIDGE -> Color(0xFF24675D)
        VaultColorScheme.HAYSTACKS -> Color(0xFF735B16)
        VaultColorScheme.ROUEN_CATHEDRAL -> Color(0xFF5D5D7D)
        VaultColorScheme.PARLIAMENT_FOG -> Color(0xFF4E6172)
        VaultColorScheme.CATPPUCCIN_LATTE -> Color(0xFF4C4F69)
        VaultColorScheme.CATPPUCCIN_FRAPPE -> Color(0xFF8CAAEE)
        VaultColorScheme.CATPPUCCIN_MACCHIATO -> Color(0xFF8AADF4)
        VaultColorScheme.CATPPUCCIN_MOCHA -> Color(0xFF89B4FA)
        VaultColorScheme.CUSTOM -> Color(0xFF9A3E72)
    }
    return listOf(
        primary,
        primary.copy(alpha = 0.72f),
        primary.copy(alpha = 0.52f),
        Color(0xFF77727C),
        Color(0xFF928F99),
    )
}

@Composable
internal fun autoLockLabel(seconds: Int): String = when (seconds) {
    60 -> stringResource(Res.string.auto_lock_1_minute)
    300 -> stringResource(Res.string.auto_lock_5_minutes)
    900 -> stringResource(Res.string.auto_lock_15_minutes)
    else -> stringResource(Res.string.settings_security_duration_seconds, seconds)
}

@Composable
internal fun clipboardClearLabel(seconds: Int): String = when (seconds) {
    0 -> stringResource(Res.string.clipboard_auto_clear_never)
    else -> stringResource(Res.string.clipboard_auto_clear_seconds, seconds)
}

@Composable
internal fun NavigationPreferenceRow(
    destination: VaultDestination,
    label: String,
    enabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        shape = RoundedCornerShape(18.dp),
        border = if (isDesktopUi) desktopCardBorder() else null,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(36.dp),
                shape = RoundedCornerShape(11.dp),
                color = if (enabled) colors.primaryContainer else colors.surfaceContainerHigh,
                contentColor = if (enabled) colors.onPrimaryContainer else colors.onSurfaceVariant,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        settingsDestinationIcon(destination),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(destination.name, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            Switch(
                checked = enabled,
                onCheckedChange = onCheckedChange,
                enabled = enabled || destination != VaultDestination.SETTINGS,
            )
            DesktopTooltip(stringResource(Res.string.move_up)) {
                IconButton(onClick = onMoveUp, enabled = enabled && canMoveUp) {
                    Icon(MonicaIcons.Action.expandLess, contentDescription = stringResource(Res.string.move_up))
                }
            }
            DesktopTooltip(stringResource(Res.string.move_down)) {
                IconButton(onClick = onMoveDown, enabled = enabled && canMoveDown) {
                    Icon(MonicaIcons.Action.expandMore, contentDescription = stringResource(Res.string.move_down))
                }
            }
        }
    }
}

internal fun settingsDestinationIcon(destination: VaultDestination): ImageVector = when (destination) {
    VaultDestination.VAULT_V2 -> MonicaIcons.Navigation.home
    VaultDestination.PASSWORDS -> MonicaIcons.Navigation.passwords
    VaultDestination.AUTHENTICATOR -> MonicaIcons.Navigation.authenticator
    VaultDestination.WALLET -> MonicaIcons.Navigation.wallet
    VaultDestination.PASSKEY -> MonicaIcons.Navigation.passkey
    VaultDestination.NOTES -> MonicaIcons.Navigation.notes
    VaultDestination.SEND -> MonicaIcons.Navigation.send
    VaultDestination.GENERATOR -> MonicaIcons.Navigation.generator
    VaultDestination.STEAM -> MonicaIcons.Navigation.steam
    VaultDestination.SETTINGS -> MonicaIcons.Navigation.settings
}

@Composable
internal fun destinationLabel(destination: VaultDestination): String = when (destination) {
    VaultDestination.VAULT_V2 -> stringResource(Res.string.nav_v2_vault_short)
    VaultDestination.PASSWORDS -> stringResource(Res.string.nav_passwords)
    VaultDestination.AUTHENTICATOR -> stringResource(Res.string.nav_authenticator)
    VaultDestination.PASSKEY -> stringResource(Res.string.nav_passkey)
    VaultDestination.NOTES -> stringResource(Res.string.nav_notes)
    VaultDestination.SEND -> stringResource(Res.string.nav_v2_send)
    VaultDestination.WALLET -> stringResource(Res.string.nav_card_wallet)
    VaultDestination.GENERATOR -> stringResource(Res.string.nav_generator)
    VaultDestination.STEAM -> stringResource(Res.string.nav_steam)
    VaultDestination.SETTINGS -> stringResource(Res.string.nav_settings)
}

@Composable
internal fun colorSchemeLabel(scheme: VaultColorScheme): String = when (scheme) {
    VaultColorScheme.DEFAULT -> stringResource(Res.string.color_scheme_default)
    VaultColorScheme.OCEAN_BLUE -> stringResource(Res.string.ocean_blue_scheme)
    VaultColorScheme.SUNSET_ORANGE -> stringResource(Res.string.sunset_orange_scheme)
    VaultColorScheme.FOREST_GREEN -> stringResource(Res.string.forest_green_scheme)
    VaultColorScheme.TECH_PURPLE -> stringResource(Res.string.tech_purple_scheme)
    VaultColorScheme.BLACK_MAMBA -> stringResource(Res.string.black_mamba_scheme)
    VaultColorScheme.GREY_STYLE -> stringResource(Res.string.grey_style_scheme)
    VaultColorScheme.WATER_LILIES -> stringResource(Res.string.water_lilies_scheme)
    VaultColorScheme.IMPRESSION_SUNRISE -> stringResource(Res.string.impression_sunrise_scheme)
    VaultColorScheme.JAPANESE_BRIDGE -> stringResource(Res.string.japanese_bridge_scheme)
    VaultColorScheme.HAYSTACKS -> stringResource(Res.string.haystacks_scheme)
    VaultColorScheme.ROUEN_CATHEDRAL -> stringResource(Res.string.rouen_cathedral_scheme)
    VaultColorScheme.PARLIAMENT_FOG -> stringResource(Res.string.parliament_fog_scheme)
    VaultColorScheme.CATPPUCCIN_LATTE -> stringResource(Res.string.catppuccin_latte_scheme)
    VaultColorScheme.CATPPUCCIN_FRAPPE -> stringResource(Res.string.catppuccin_frappe_scheme)
    VaultColorScheme.CATPPUCCIN_MACCHIATO -> stringResource(Res.string.catppuccin_macchiato_scheme)
    VaultColorScheme.CATPPUCCIN_MOCHA -> stringResource(Res.string.catppuccin_mocha_scheme)
    VaultColorScheme.CUSTOM -> stringResource(Res.string.color_scheme_custom)
}
